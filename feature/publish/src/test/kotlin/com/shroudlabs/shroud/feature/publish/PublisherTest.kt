package com.shroudlabs.shroud.feature.publish

import android.content.ContextWrapper
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.domain.AgentEvent
import com.shroudlabs.shroud.core.domain.ChangeRequest
import com.shroudlabs.shroud.core.domain.ChangeSet
import com.shroudlabs.shroud.core.domain.CodeAgent
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.core.domain.FileChange
import com.shroudlabs.shroud.core.domain.FileChangeKind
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
import com.shroudlabs.shroud.engine.github.RepoAuthorizer
import com.shroudlabs.shroud.engine.github.RepoTokenResult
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
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    private val agent = FakeAgent(git)

    @AfterTest
    fun tearDown() {
        scope.cancel()
        tmp.deleteRecursively()
    }

    private suspend fun Publisher.finished(): PublishRun = withTimeout(10.seconds) {
        run(projectId).first { it is PublishRun.Published || it is PublishRun.Failed }
    }

    private val granted = RepoAuthorizer { RepoTokenResult.Granted("bot-token", Instant.DISTANT_FUTURE) }

    // Ktor's mock engine answers on real threads, so these tests run in real time with short intervals.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun publisher(): Publisher {
        val api = github.api()
        val repos = GitHubRepos(api)
        return Publisher(
            projects = projects,
            git = git,
            workspace = Workspace(storage, TemplateSpec.HelloWorld, Dispatchers.IO),
            access = RepoAccess(repos, granted),
            repos = repos,
            pulls = GitHubPullRequests(api),
            actions = GitHubActions(api),
            fixer = CiFixer(GitHubActions(api), agent, git, Clock.System),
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
    fun redChecksAreFixedByTheAgentAndPublished() = runBlocking<Unit> {
        saveProject()
        github.runs = ArrayDeque(listOf(run("completed", "failure"), run("queued", null), run("completed", "success")))
        agent.fixes = true
        val publisher = publisher()
        val steps = mutableListOf<PublishStep>()
        val watcher = scope.launch { publisher.run(projectId).collect { if (it is PublishRun.Working) steps += it.step } }

        publisher.publish(projectId)

        assertEquals(PublishRun.Published("https://github.com/koubicl/Nivali/pull/5"), publisher.finished())
        watcher.cancel()
        assertEquals(listOf(Publisher.ADD_CHECKS_MESSAGE, "Fix the iOS build"), git.commits)
        assertEquals(2, git.pushes.size)
        assertTrue(PublishStep.FixingChecks in steps)
        val failure = assertIs<FailureReason.BuildFailed>(agent.failures.single())
        val log = failure.log.orEmpty()
        assertTrue("Job \"iOS\" failed at step \"Link the shared framework\"." in log, log)
        assertTrue("e: composeApp/src/iosMain/kotlin/MainViewController.kt:6:40 No parameter with name 'title' found." in log, log)
        assertTrue("CI passed" !in log, log)
        assertTrue("runner/work" !in log, log)
        assertTrue(github.requests.single { it.url.host == "logs.test" }.url.toString().startsWith("https://logs.test/"))
    }

    @Test
    fun theFixLoopGivesUpAfterTwoAttempts() = runBlocking<Unit> {
        saveProject()
        github.runs = ArrayDeque(listOf(run("completed", "failure")))
        agent.fixes = true
        val publisher = publisher()

        publisher.publish(projectId)

        assertEquals(PublishRun.Failed(PublishProblem.ChecksFailed, "https://github.com/run/1"), publisher.finished())
        assertEquals(2, agent.failures.size)
        assertEquals(3, git.pushes.size)
        assertTrue(github.requests.none { it.url.encodedPath.endsWith("/merge") })
    }

    @Test
    fun anAgentThatChangesNothingEndsTheFixLoop() = runBlocking<Unit> {
        saveProject()
        github.runs = ArrayDeque(listOf(run("completed", "failure")))
        agent.fixes = false
        val publisher = publisher()

        publisher.publish(projectId)

        assertEquals(PublishRun.Failed(PublishProblem.ChecksFailed, "https://github.com/run/1"), publisher.finished())
        assertEquals(1, agent.failures.size)
        assertEquals(1, git.pushes.size)
        assertTrue("discard" in git.calls)
    }

    @Test
    fun cancelledChecksAreNotFixed() = runBlocking<Unit> {
        saveProject()
        github.runs = ArrayDeque(listOf(run("completed", "cancelled")))
        agent.fixes = true
        val publisher = publisher()

        publisher.publish(projectId)

        assertEquals(PublishRun.Failed(PublishProblem.ChecksFailed, "https://github.com/run/1"), publisher.finished())
        assertTrue(agent.failures.isEmpty())
    }

    @Test
    fun aChangeUnderReviewInStudioIsNotMixedIntoAFix() = runBlocking<Unit> {
        saveProject()
        github.runs = ArrayDeque(listOf(run("completed", "failure")))
        agent.fixes = true
        agent.onRun = null
        val publisher = publisher()
        // Studio starts a change while GitHub checks the published one.
        github.onRunsPolled = { git.uncommitted = "diff --git a/App.kt" }

        publisher.publish(projectId)

        assertEquals(PublishRun.Failed(PublishProblem.ChecksFailed, "https://github.com/run/1"), publisher.finished())
        assertTrue(agent.failures.isEmpty())
        assertTrue("discard" !in git.calls)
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
    fun connectRefusesRepoWithFiles() = runBlocking<Unit> {
        saveProject(connected = null)
        val repos = GitHubRepos(github.api())
        val connector = RepoConnector(projects, git, repos, RepoAccess(repos, granted))

        val withFiles = connector.connect(projects.get(projectId)!!, "https://github.com/koubicl/Nivali")
        assertEquals(RepoConnector.Result.Failed(PublishProblem.RepoNotEmpty), withFiles)

        github.hasCommits = false
        val connected = assertIs<RepoConnector.Result.Connected>(connector.connect(projects.get(projectId)!!, "koubicl/Nivali"))
        assertEquals(repo, connected.project.repo)
        assertEquals(repo, projects.get(projectId)?.repo)
        assertEquals("connect:koubicl/Nivali:develop", git.calls.last())
    }

    @Test
    fun connectExplainsWhyTheBackendRefused() = runBlocking<Unit> {
        saveProject(connected = null)
        val repos = GitHubRepos(github.api())
        val refusals = mapOf(
            RepoTokenResult.NotInstalled to PublishProblem.AppNotInstalled,
            RepoTokenResult.NoWriteAccess to PublishProblem.NoWriteAccess,
            RepoTokenResult.SignedOut to PublishProblem.NotSignedIn,
            RepoTokenResult.Offline to PublishProblem.Offline,
            RepoTokenResult.Unavailable to PublishProblem.GitHubBusy,
        )
        refusals.forEach { (refusal, problem) ->
            val connector = RepoConnector(projects, git, repos, RepoAccess(repos) { refusal })
            assertEquals(RepoConnector.Result.Failed(problem), connector.connect(projects.get(projectId)!!, "github.com/koubicl/Nivali"))
        }
        assertTrue(github.requests.isEmpty())
        val connector = RepoConnector(projects, git, repos, RepoAccess(repos, granted))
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
    var onRunsPolled: (() -> Unit)? = null

    data class Recorded(val method: HttpMethod, val url: io.ktor.http.Url, val text: String)

    fun api() = GitHubApi(
        engine = MockEngine { request ->
            if (offline) throw java.net.UnknownHostException("api.test")
            requests += Recorded(request.method, request.url, request.text())
            val path = request.url.encodedPath
            if (request.url.host == "logs.test") return@MockEngine respond(IOS_LOG)
            if (path.endsWith("/logs")) {
                return@MockEngine respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://logs.test/signed?job=${path.split('/')[6]}"))
            }
            val (status, body) = when {
                path == "/repos/koubicl/Nivali" -> if (visible) HttpStatusCode.OK to REPO else HttpStatusCode.NotFound to "{}"
                path.endsWith("/branches") -> HttpStatusCode.OK to if (hasCommits) """[{"name":"develop"}]""" else "[]"
                path.endsWith("/pulls") && request.method == HttpMethod.Get -> HttpStatusCode.OK to "[]"
                path.endsWith("/pulls") -> HttpStatusCode.Created to PULL
                path.endsWith("/merge") -> if (mergedElsewhere) HttpStatusCode.MethodNotAllowed to "{}" else HttpStatusCode.OK to """{"sha":"m1"}"""
                path.endsWith("/pulls/5") -> HttpStatusCode.OK to PULL.replace("\"state\":\"open\"", "\"state\":\"closed\",\"merged\":$mergedElsewhere")
                path.endsWith("/runs") && unregisteredPolls > 0 -> {
                    unregisteredPolls--
                    HttpStatusCode.NotFound to "{}"
                }
                path.endsWith("/runs/1/jobs") -> HttpStatusCode.OK to JOBS
                path.endsWith("/runs") -> {
                    onRunsPolled?.invoke()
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
        const val JOBS = """{"jobs":[
            {"id":11,"name":"Android","status":"completed","conclusion":"success","steps":[]},
            {"id":12,"name":"iOS","status":"completed","conclusion":"failure","steps":[
                {"name":"Set up job","conclusion":"success"},{"name":"Link the shared framework","conclusion":"failure"}]},
            {"id":13,"name":"CI passed","status":"completed","conclusion":"failure","steps":[{"name":"Check all jobs succeeded","conclusion":"failure"}]}]}"""
        val IOS_LOG = """
            2026-12-20T10:00:00.0000000Z ##[group]Run ./gradlew :composeApp:linkDebugFrameworkIosSimulatorArm64
            2026-12-20T10:00:01.0000000Z > Task :composeApp:compileKotlinIosSimulatorArm64 FAILED
            2026-12-20T10:00:01.1000000Z e: file:///Users/runner/work/shroud-p1-demo/shroud-p1-demo/composeApp/src/iosMain/kotlin/MainViewController.kt:6:40 No parameter with name 'title' found.
            2026-12-20T10:00:02.0000000Z FAILURE: Build failed with an exception.
            2026-12-20T10:00:02.1000000Z * What went wrong:
            2026-12-20T10:00:02.2000000Z Execution failed for task ':composeApp:compileKotlinIosSimulatorArm64'.
            2026-12-20T10:00:03.0000000Z ##[error]Process completed with exit code 1.
        """.trimIndent()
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
        uncommitted = ""
        return CommitResult.Committed(CommitId("h1"))
    }

    override suspend fun discardChanges(projectId: ProjectId) {
        calls += "discard"
        uncommitted = ""
    }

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

/** Edits nothing on disk; [fixes] says whether its run ends with changed files. */
private class FakeAgent(private val git: FakeGit) : CodeAgent {
    val failures = mutableListOf<FailureReason?>()
    var fixes = false
    var onRun: (() -> Unit)? = { git.uncommitted = "diff --git a/composeApp/src/iosMain/kotlin/MainViewController.kt" }

    override fun run(request: ChangeRequest, previousFailure: FailureReason?): Flow<AgentEvent> = flow {
        failures += previousFailure
        onRun?.invoke()
        delay(50) // long enough for the Publish screen's flow to see the fixing step
        val files = if (fixes) listOf(FileChange("composeApp/src/iosMain/kotlin/MainViewController.kt", FileChangeKind.Modified)) else emptyList()
        emit(AgentEvent.Completed(ChangeSet(request.id, "Fixed the iOS build.", "Fix the iOS build", files, null)))
    }
}

private class MemoryDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        transform(state.value).also { state.value = it }
}
