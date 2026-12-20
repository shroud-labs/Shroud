package com.shroudlabs.shroud.feature.publish

import android.content.ContextWrapper
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.domain.CloneResult
import com.shroudlabs.shroud.core.domain.CommitId
import com.shroudlabs.shroud.core.domain.CommitResult
import com.shroudlabs.shroud.core.domain.FetchResult
import com.shroudlabs.shroud.core.domain.GitRepository
import com.shroudlabs.shroud.core.domain.HistoryEntry
import com.shroudlabs.shroud.core.domain.MergeResolution
import com.shroudlabs.shroud.core.domain.MergeResult
import com.shroudlabs.shroud.core.domain.MergeState
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.ProjectOrigin
import com.shroudlabs.shroud.core.domain.PushResult
import com.shroudlabs.shroud.core.domain.RemoteStatus
import com.shroudlabs.shroud.core.domain.RepoRef
import com.shroudlabs.shroud.core.domain.RevertResult
import com.shroudlabs.shroud.engine.github.GitHubActions
import com.shroudlabs.shroud.engine.github.GitHubApi
import com.shroudlabs.shroud.engine.github.GitHubPullRequests
import com.shroudlabs.shroud.engine.github.GitHubRepos
import com.shroudlabs.shroud.engine.workspace.TemplateSpec
import com.shroudlabs.shroud.engine.workspace.Workspace
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class PublisherTest {
    private val projectId = ProjectId("p1")
    private val repo = RepoRef("koubicl", "Nivali")
    private val tmp: File = Files.createTempDirectory("publish").toFile()
    private val storage = ProjectStorage(
        object : ContextWrapper(null) {
            override fun getFilesDir(): File = tmp
        },
        Dispatchers.IO,
    )
    private val projects = ProjectRepository(MemoryDataStore(), storage)
    private val git = FakeGit()
    private val github = ScriptedGitHub()
    private val queue = FakeQueue()

    @AfterTest
    fun tearDown() {
        scope.cancel()
        tmp.deleteRecursively()
    }

    private suspend fun Publisher.finished(): PublishRun = withTimeout(10.seconds) {
        run(projectId).first { it is PublishRun.Published || it is PublishRun.Failed }
    }

    // Ktor's mock engine answers on real threads, so these tests run in real time with short intervals.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun publisher(): Publisher {
        val api = github.api()
        val repos = GitHubRepos(api)
        return Publisher(
            projects = projects,
            git = git,
            workspace = Workspace(storage, TemplateSpec.HelloWorld, Dispatchers.IO),
            access = RepoAccess(repos) { "bot-token" },
            repos = repos,
            pulls = GitHubPullRequests(api),
            actions = GitHubActions(api),
            queue = queue,
            signedInLogin = { "jane" },
            clock = Clock.System,
            scope = scope,
            timings = PublishTimings(pollInterval = 10.milliseconds, checksStartTimeout = 300.milliseconds, mergeRetryDelay = 10.milliseconds),
        )
    }

    private suspend fun saveProject(connected: RepoRef? = repo) = projects.save(
        Project(projectId, "Nivali", connected, ProjectOrigin.Imported, "develop", Instant.fromEpochMilliseconds(0), CommitId("c0")),
    ).also { storage.checkoutDir(projectId).mkdirs() }

    @Test
    fun publishAddsChecksPushesOpensARequestAndMergesWhenGreen() = runBlocking<Unit> {
        saveProject()
        github.unregisteredPolls = 2
        github.runs = ArrayDeque(listOf(run("queued", null), run("completed", "success")))
        val publisher = publisher()

        publisher.publish(projectId)

        assertEquals(PublishRun.Published("https://github.com/koubicl/Nivali/pull/5"), publisher.finished())
        assertTrue(storage.checkoutDir(projectId).resolve(".github/workflows/ci.yml").isFile)
        assertEquals(listOf(Publisher.ADD_CHECKS_MESSAGE), git.commits)
        assertEquals(listOf("shroud/20261219-changes"), git.pushes)
        val create = github.requests.single { it.method == HttpMethod.Post && it.url.encodedPath.endsWith("/pulls") }
        assertTrue("Requested by @jane with Shroud." in create.text)
        assertTrue("\"base\":\"develop\"" in create.text)
        val merge = github.requests.single { it.url.encodedPath.endsWith("/merge") }
        assertTrue("\"sha\":\"h1\"" in merge.text)
        assertEquals("session", git.calls.last())
    }

    @Test
    fun redChecksStopBeforeMerging() = runBlocking<Unit> {
        saveProject()
        github.runs = ArrayDeque(listOf(run("completed", "failure")))
        val publisher = publisher()

        publisher.publish(projectId)

        assertEquals(PublishRun.Failed(PublishProblem.ChecksFailed, "https://github.com/run/1"), publisher.finished())
        assertTrue(github.requests.none { it.url.encodedPath.endsWith("/merge") })
    }

    @Test
    fun noCheckRunEndsWithNoChecks() = runBlocking<Unit> {
        saveProject()
        github.runs = ArrayDeque()
        val publisher = publisher()

        publisher.publish(projectId)

        assertEquals(PublishRun.Failed(PublishProblem.NoChecks), publisher.finished())
    }

    @Test
    fun nothingNewIsNotPushed() = runBlocking<Unit> {
        saveProject()
        git.status = RemoteStatus.UpToDate
        storage.checkoutDir(projectId).resolve(".github/workflows").mkdirs()
        storage.checkoutDir(projectId).resolve(".github/workflows/ci.yml").writeText("existing")
        val publisher = publisher()

        publisher.publish(projectId)

        assertEquals(PublishRun.Failed(PublishProblem.NothingToPublish), publisher.finished())
        assertTrue(git.pushes.isEmpty())
        assertTrue(git.commits.isEmpty())
    }

    @Test
    fun prMergedOnGitHubMeanwhileCountsAsPublished() = runBlocking<Unit> {
        saveProject()
        github.mergedElsewhere = true
        github.runs = ArrayDeque(listOf(run("completed", "success")))
        val publisher = publisher()

        publisher.publish(projectId)

        assertEquals(PublishRun.Published("https://github.com/koubicl/Nivali/pull/5"), publisher.finished())
        assertEquals("session", git.calls.last())
    }

    @Test
    fun unsavedEditsBlockPublishing() = runBlocking<Unit> {
        saveProject()
        git.uncommitted = "diff --git a/App.kt"
        val publisher = publisher()

        publisher.publish(projectId)

        assertEquals(PublishRun.Failed(PublishProblem.ChangeInProgress), publisher.finished())
        assertTrue(git.commits.isEmpty() && git.pushes.isEmpty())
    }

    @Test
    fun emptyRepoGetsTheDefaultBranchFirst() = runBlocking<Unit> {
        saveProject()
        github.hasCommits = false
        github.runs = ArrayDeque(listOf(run("completed", "success")))
        val publisher = publisher()

        publisher.publish(projectId)

        assertIs<PublishRun.Published>(publisher.finished())
        assertEquals(listOf("develop", "shroud/20261219-changes"), git.pushes)
    }

    @Test
    fun connectAcceptsTheInvitationAndRefusesRepoWithFiles() = runBlocking<Unit> {
        saveProject(connected = null)
        github.visible = false
        val api = github.api()
        val repos = GitHubRepos(api)
        val connector = RepoConnector(projects, git, repos, RepoAccess(repos) { "bot-token" })

        val withFiles = connector.connect(projects.get(projectId)!!, "https://github.com/koubicl/Nivali")
        assertEquals(RepoConnector.Result.Failed(PublishProblem.RepoNotEmpty), withFiles)
        assertTrue(github.requests.any { it.method == HttpMethod.Patch && it.url.encodedPath == "/user/repository_invitations/9" })

        github.hasCommits = false
        val connected = assertIs<RepoConnector.Result.Connected>(connector.connect(projects.get(projectId)!!, "koubicl/Nivali"))
        assertEquals(repo, connected.project.repo)
        assertEquals(repo, projects.get(projectId)?.repo)
        assertEquals("connect:koubicl/Nivali:develop", git.calls.last())
    }

    @Test
    fun connectExplainsAMissingInvitation() = runBlocking<Unit> {
        saveProject(connected = null)
        github.visible = false
        github.invitations = "[]"
        val repos = GitHubRepos(github.api())
        val connector = RepoConnector(projects, git, repos, RepoAccess(repos) { "bot-token" })

        assertEquals(
            RepoConnector.Result.Failed(PublishProblem.RepoNotFound),
            connector.connect(projects.get(projectId)!!, "github.com/koubicl/Nivali"),
        )
        assertEquals(RepoConnector.Result.Failed(PublishProblem.InvalidLink), connector.connect(projects.get(projectId)!!, "nivali"))
    }

    @Test
    fun offlinePublishWaitsInTheQueue() = runBlocking<Unit> {
        saveProject()
        github.offline = true
        val publisher = publisher()

        publisher.publish(projectId)

        assertEquals(PublishRun.Queued, withTimeout(10.seconds) { publisher.run(projectId).first { it == PublishRun.Queued } })
        assertEquals(setOf(projectId), queue.queued.value)
        assertTrue(git.pushes.isEmpty())
    }

    @Test
    fun queuedPublishRetriesWhileOfflineAndPublishesOnceOnline() = runBlocking<Unit> {
        saveProject()
        github.offline = true
        github.runs = ArrayDeque(listOf(run("completed", "success")))
        val publisher = publisher()
        publisher.publish(projectId)
        withTimeout(10.seconds) { publisher.run(projectId).first { it == PublishRun.Queued } }

        // The worker runs because the network looked connected, but GitHub is still unreachable.
        assertEquals(Publisher.QueuedOutcome.TryLater, publisher.publishQueued(projectId))
        assertEquals(PublishRun.Queued, publisher.run(projectId).first())

        github.offline = false
        assertEquals(Publisher.QueuedOutcome.Done, publisher.publishQueued(projectId))
        queue.finish(projectId)
        assertEquals(PublishRun.Published("https://github.com/koubicl/Nivali/pull/5"), publisher.run(projectId).first())
        assertEquals(listOf("shroud/20261219-changes"), git.pushes)
    }

    @Test
    fun queuedPublishWaitsForAChangeUnderReview() = runBlocking<Unit> {
        saveProject()
        git.uncommitted = "diff --git a/App.kt"
        queue.enqueue(projectId)
        val publisher = publisher()

        assertEquals(Publisher.QueuedOutcome.TryLater, publisher.publishQueued(projectId))
        assertEquals(PublishRun.Queued, publisher.run(projectId).first())
    }

    @Test
    fun cancellingTheQueueForgetsTheWaitingPublish() = runBlocking<Unit> {
        saveProject()
        github.offline = true
        val publisher = publisher()
        publisher.publish(projectId)
        withTimeout(10.seconds) { publisher.run(projectId).first { it == PublishRun.Queued } }

        publisher.cancelQueued(projectId)

        assertEquals(PublishRun.Idle, publisher.run(projectId).first())
        assertTrue(queue.queued.value.isEmpty())
    }

    @Test
    fun failuresThatNeedTheUserAreNotQueued() = runBlocking<Unit> {
        saveProject()
        github.runs = ArrayDeque(listOf(run("completed", "failure")))
        val publisher = publisher()

        publisher.publish(projectId)

        assertEquals(PublishRun.Failed(PublishProblem.ChecksFailed, "https://github.com/run/1"), publisher.finished())
        assertTrue(queue.queued.value.isEmpty())
    }

    private fun run(status: String, conclusion: String?) =
        """{"id":1,"head_sha":"h1","status":"$status","conclusion":${conclusion?.let { "\"$it\"" } ?: "null"},"html_url":"https://github.com/run/1"}"""
}

/** Stands in for WorkManager: holds the queued ids until a test finishes the work. */
private class FakeQueue : PublishQueue {
    override val queued = MutableStateFlow<Set<ProjectId>>(emptySet())

    override fun enqueue(id: ProjectId) {
        queued.value += id
    }

    override fun cancel(id: ProjectId) {
        queued.value -= id
    }

    fun finish(id: ProjectId) = cancel(id)
}

private class ScriptedGitHub {
    val requests = mutableListOf<Recorded>()
    @Volatile var offline = false
    var runs = ArrayDeque<String>()
    var hasCommits = true
    var visible = true
    var unregisteredPolls = 0
    var mergedElsewhere = false
    var invitations = """[{"id":9,"repository":{"full_name":"koubicl/Nivali"}}]"""

    data class Recorded(val method: HttpMethod, val url: io.ktor.http.Url, val text: String)

    fun api() = GitHubApi(
        engine = MockEngine { request ->
            if (offline) throw java.net.UnknownHostException("api.test")
            requests += Recorded(request.method, request.url, request.text())
            val path = request.url.encodedPath
            val (status, body) = when {
                path == "/repos/koubicl/Nivali" -> if (visible) HttpStatusCode.OK to REPO else HttpStatusCode.NotFound to "{}"
                path == "/user/repository_invitations" -> HttpStatusCode.OK to invitations
                path.startsWith("/user/repository_invitations/") -> {
                    visible = true
                    HttpStatusCode.NoContent to ""
                }
                path.endsWith("/branches") -> HttpStatusCode.OK to if (hasCommits) """[{"name":"develop"}]""" else "[]"
                path.endsWith("/pulls") && request.method == HttpMethod.Get -> HttpStatusCode.OK to "[]"
                path.endsWith("/pulls") -> HttpStatusCode.Created to PULL
                path.endsWith("/merge") -> if (mergedElsewhere) HttpStatusCode.MethodNotAllowed to "{}" else HttpStatusCode.OK to """{"sha":"m1"}"""
                path.endsWith("/pulls/5") -> HttpStatusCode.OK to PULL.replace("\"state\":\"open\"", "\"state\":\"closed\",\"merged\":$mergedElsewhere")
                path.endsWith("/runs") && unregisteredPolls > 0 -> {
                    unregisteredPolls--
                    HttpStatusCode.NotFound to "{}"
                }
                path.endsWith("/runs") -> {
                    val next = if (runs.size > 1) runs.removeFirst() else runs.firstOrNull()
                    HttpStatusCode.OK to """{"workflow_runs":[${next.orEmpty()}]}"""
                }
                else -> HttpStatusCode.NotFound to "{}"
            }
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        },
        tokens = { "bot-token" },
        apiUrl = "https://api.test",
        webUrl = "https://github.com",
    )

    private fun HttpRequestData.text(): String = (body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()

    companion object {
        const val REPO = """{"name":"Nivali","owner":{"login":"koubicl"},"default_branch":"develop","private":true,"permissions":{"push":true}}"""
        const val PULL = """{"number":5,"html_url":"https://github.com/koubicl/Nivali/pull/5","title":"t","state":"open",
            "head":{"ref":"shroud/20261219-changes","sha":"h1"},"base":{"ref":"develop","sha":"b1"}}"""
    }
}

private class FakeGit : GitRepository {
    val calls = mutableListOf<String>()
    val commits = mutableListOf<String>()
    val pushes = mutableListOf<String>()
    var status: RemoteStatus = RemoteStatus.Ahead(1)

    override suspend fun clone(project: Project): CloneResult = error("not used")
    override suspend fun initialize(project: Project, message: String): CommitResult = error("not used")

    override suspend fun connect(projectId: ProjectId, repo: RepoRef, defaultBranch: String) {
        calls += "connect:${repo.fullName}:$defaultBranch"
    }

    override suspend fun startSession(projectId: ProjectId, slug: String): String {
        calls += "session"
        return "shroud/20261219-$slug-2"
    }

    override suspend fun currentBranch(projectId: ProjectId) = "shroud/20261219-changes"
    override suspend fun head(projectId: ProjectId) = CommitId("h1")

    override suspend fun commit(projectId: ProjectId, message: String): CommitResult {
        commits += message
        return CommitResult.Committed(CommitId("h1"))
    }

    override suspend fun discardChanges(projectId: ProjectId) = Unit
    override suspend fun fetch(projectId: ProjectId): FetchResult = FetchResult.Fetched(status)

    override suspend fun push(projectId: ProjectId, branch: String?): PushResult {
        pushes += branch.orEmpty()
        return PushResult.Pushed(CommitId("h1"))
    }

    override suspend fun revert(projectId: ProjectId, commit: CommitId): RevertResult = error("not used")
    override suspend fun mergeState(projectId: ProjectId, branch: String) = MergeState.Open
    override suspend fun defaultBranchStatus(projectId: ProjectId): RemoteStatus = status
    override suspend fun mergeDefaultBranch(projectId: ProjectId, resolution: MergeResolution): MergeResult = error("not used")
    override suspend fun resetTo(projectId: ProjectId, commit: CommitId) = Unit

    override suspend fun divergence(projectId: ProjectId, limit: Int) = error("not used")

    override suspend fun history(projectId: ProjectId, limit: Int) = listOf(
        HistoryEntry(CommitId("h1"), "Make the title blue", Instant.fromEpochMilliseconds(0), false, null, false, false),
    )

    var uncommitted = ""

    override suspend fun diff(projectId: ProjectId, maxChars: Int) = uncommitted
}

private class MemoryDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        transform(state.value).also { state.value = it }
}
