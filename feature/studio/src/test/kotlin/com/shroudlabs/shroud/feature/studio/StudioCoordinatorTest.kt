package com.shroudlabs.shroud.feature.studio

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
import com.shroudlabs.shroud.core.domain.CommitId
import com.shroudlabs.shroud.core.domain.CommitResult
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.core.domain.FileChange
import com.shroudlabs.shroud.core.domain.FileChangeKind
import com.shroudlabs.shroud.core.domain.GitRepository
import com.shroudlabs.shroud.core.domain.InputMode
import com.shroudlabs.shroud.core.domain.PipelineState
import com.shroudlabs.shroud.core.domain.PreviewEngine
import com.shroudlabs.shroud.core.domain.PreviewLoadResult
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.ProjectOrigin
import com.shroudlabs.shroud.core.domain.RepoRef
import com.shroudlabs.shroud.core.domain.SecretFinding
import com.shroudlabs.shroud.engine.voice.VoiceEvent
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

class StudioCoordinatorTest {
    private val projectId = ProjectId("p1")
    private val tmp: File = Files.createTempDirectory("studio").toFile()
    private val agent = FakeAgent()
    private val preview = FakePreview()
    private val git = FakeGit()
    private val projects = ProjectRepository(MemoryDataStore(), storage())
    private lateinit var coordinator: StudioCoordinator

    @AfterTest
    fun tearDown() {
        coordinator.close()
        tmp.deleteRecursively()
    }

    private fun TestScope.start(): StudioCoordinator {
        coordinator = StudioCoordinator(projectId, agent, preview, git, projects, FixedClock, StandardTestDispatcher(testScheduler))
        return coordinator
    }

    private suspend fun saveProject() = projects.save(
        Project(
            id = projectId,
            name = "Recipe Box",
            repo = RepoRef("someone", "recipe-box"),
            origin = ProjectOrigin.Template,
            defaultBranch = "main",
            createdAt = Instant.fromEpochMilliseconds(0),
            lastGoodCommit = CommitId("c0"),
        ),
    )

    @Test
    fun openStartsASessionBranchAndRunsTheApp() = runTest {
        saveProject()
        start().open()
        advanceUntilIdle()

        assertEquals(listOf("discard", "session:changes"), git.calls)
        assertEquals(1, preview.loads)
        assertEquals(PipelineState.Idle, coordinator.state.value)
    }

    @Test
    fun acceptedChangeIsCommittedOnTheSessionBranch() = runTest {
        saveProject()
        git.branch = "shroud/20261219-changes"
        start().open()
        advanceUntilIdle()

        coordinator.submit("add a button", InputMode.Typed, selection = null)
        advanceUntilIdle()
        val review = assertIs<PipelineState.AwaitingApproval>(coordinator.state.value)
        assertEquals("Added a button.", review.changeSet.summary)
        assertEquals(2, preview.loads)
        assertEquals(listOf(1, 2), coordinator.review.value?.let { listOf(it.before!![0].toInt(), it.after!![0].toInt()) })

        coordinator.accept()
        advanceUntilIdle()
        val synced = assertIs<PipelineState.Synced>(coordinator.state.value)
        assertEquals(CommitId("c1"), synced.commit)
        assertEquals("Add a button", git.commitMessages.single())
        assertEquals(CommitId("c1"), projects.projects.first().single().lastGoodCommit)
        assertNull(coordinator.review.value)
    }

    @Test
    fun undoDropsTheChangeAndRunsTheSavedVersion() = runTest {
        saveProject()
        git.branch = "shroud/x"
        start().open()
        advanceUntilIdle()
        coordinator.submit("add a button", InputMode.Typed, selection = null)
        advanceUntilIdle()
        git.calls.clear()

        coordinator.undo()
        advanceUntilIdle()

        assertEquals(listOf("discard"), git.calls)
        assertEquals(3, preview.loads)
        assertEquals(PipelineState.Idle, coordinator.state.value)
    }

    @Test
    fun agentFailureCanBeFixedWithTheSameRequest() = runTest {
        saveProject()
        git.branch = "shroud/x"
        start().open()
        advanceUntilIdle()
        agent.next = AgentEvent.Failed(FailureReason.AgentFailed("network"))
        coordinator.submit("add a button", InputMode.Voice, selection = null)
        advanceUntilIdle()
        val failed = assertIs<PipelineState.Failed>(coordinator.state.value)
        assertEquals(CommitId("c0"), failed.lastGoodCommit)

        agent.next = null
        coordinator.fix()
        advanceUntilIdle()

        assertEquals("add a button", agent.requests.last().instruction)
        assertEquals(FailureReason.AgentFailed("network"), agent.failures.last())
        assertIs<PipelineState.AwaitingApproval>(coordinator.state.value)
    }

    @Test
    fun crashOfTheSavedAppOffersAFix() = runTest {
        saveProject()
        git.branch = "shroud/x"
        start().open()
        advanceUntilIdle()

        preview.failures.emit(FailureReason.PreviewCrashed("boom"))
        advanceUntilIdle()
        assertEquals(FailureReason.PreviewCrashed("boom"), assertIs<PipelineState.Failed>(coordinator.state.value).reason)

        coordinator.fix()
        advanceUntilIdle()
        assertEquals(StudioCoordinator.FIX_INSTRUCTION, agent.requests.last().instruction)
        assertEquals(FailureReason.PreviewCrashed("boom"), agent.failures.last())
    }

    @Test
    fun blockedCommitBecomesASecretsFailure() = runTest {
        saveProject()
        git.branch = "shroud/x"
        start().open()
        advanceUntilIdle()
        coordinator.submit("add my key", InputMode.Typed, selection = null)
        advanceUntilIdle()
        git.commitResult = CommitResult.BlockedBySecrets(listOf(SecretFinding("App.kt", 3, "anthropic")))

        coordinator.accept()
        advanceUntilIdle()

        assertEquals(FailureReason.SecretsDetected(listOf("App.kt")), assertIs<PipelineState.Failed>(coordinator.state.value).reason)
    }

    @Test
    fun listeningShowsPartialsAndReturnsTheFinalText() = runTest {
        saveProject()
        git.branch = "shroud/x"
        start().open()
        advanceUntilIdle()
        val seen = mutableListOf<PipelineState>()
        val events = flow {
            emit(VoiceEvent.Ready)
            emit(VoiceEvent.Partial("make it"))
            seen += coordinator.state.value
            emit(VoiceEvent.Final("make it red"))
            emit(VoiceEvent.Partial("ignored"))
        }

        val result = coordinator.listen(events)

        assertEquals(listOf<PipelineState>(PipelineState.Listening("make it")), seen)
        assertEquals(VoiceEvent.Final("make it red"), result)
        assertEquals(PipelineState.Idle, coordinator.state.value)
    }

    private fun storage() = ProjectStorage(
        object : ContextWrapper(null) {
            override fun getFilesDir(): File = tmp
        },
        StandardTestDispatcher(),
    )
}

private object FixedClock : Clock {
    override fun now(): Instant = Instant.fromEpochMilliseconds(1_000)
}

private class FakeAgent : CodeAgent {
    val requests = mutableListOf<ChangeRequest>()
    val failures = mutableListOf<FailureReason?>()
    var next: AgentEvent? = null

    override fun run(request: ChangeRequest, previousFailure: FailureReason?): Flow<AgentEvent> {
        requests += request
        failures += previousFailure
        val change = FileChange("composeApp/src/commonMain/kotlin/HomeContent.kt", FileChangeKind.Modified)
        val outcome = next ?: AgentEvent.Completed(ChangeSet(request.id, "Added a button.", "Add a button", listOf(change), null))
        return flowOf(AgentEvent.Progress("Working on HomeContent.kt"), AgentEvent.FileChanged(change), outcome)
    }
}

private class FakePreview : PreviewEngine {
    var loads = 0
    private var snapshots = 0
    val failures = MutableSharedFlow<FailureReason>()

    override suspend fun load(projectId: ProjectId): PreviewLoadResult {
        loads++
        return PreviewLoadResult.Ready
    }

    override suspend fun restart(): PreviewLoadResult = PreviewLoadResult.Ready

    override suspend fun snapshot(): ByteArray = byteArrayOf((++snapshots).toByte())

    override val runtimeFailures: Flow<FailureReason> = failures
}

private class FakeGit : GitRepository {
    val calls = mutableListOf<String>()
    val commitMessages = mutableListOf<String>()
    var branch: String? = "main"
    var commitResult: CommitResult = CommitResult.Committed(CommitId("c1"))

    override suspend fun startSession(projectId: ProjectId, slug: String): String {
        calls += "session:$slug"
        return "shroud/20261219-$slug".also { branch = it }
    }

    override suspend fun currentBranch(projectId: ProjectId): String? = branch

    override suspend fun head(projectId: ProjectId): CommitId = CommitId("c0")

    override suspend fun commit(projectId: ProjectId, message: String): CommitResult {
        commitMessages += message
        return commitResult
    }

    override suspend fun discardChanges(projectId: ProjectId) {
        calls += "discard"
    }

    override suspend fun clone(project: Project) = error("not used")

    override suspend fun initialize(project: Project, message: String) = error("not used")

    override suspend fun fetch(projectId: ProjectId) = error("not used")

    override suspend fun push(projectId: ProjectId) = error("not used")

    override suspend fun revert(projectId: ProjectId, commit: CommitId) = error("not used")

    override suspend fun mergeState(projectId: ProjectId, branch: String) = error("not used")
}

private class MemoryDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        transform(state.value).also { state.value = it }
}
