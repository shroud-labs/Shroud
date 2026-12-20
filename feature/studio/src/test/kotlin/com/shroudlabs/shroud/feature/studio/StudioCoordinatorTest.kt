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
import com.shroudlabs.shroud.core.domain.FetchResult
import com.shroudlabs.shroud.core.domain.HistoryEntry
import com.shroudlabs.shroud.core.domain.MergeResolution
import com.shroudlabs.shroud.core.domain.MergeResult
import com.shroudlabs.shroud.core.domain.MergeState
import com.shroudlabs.shroud.core.domain.FileChange
import com.shroudlabs.shroud.core.domain.FileChangeKind
import com.shroudlabs.shroud.core.domain.Divergence
import com.shroudlabs.shroud.core.domain.GitRepository
import com.shroudlabs.shroud.core.domain.InputMode
import com.shroudlabs.shroud.core.domain.PipelineState
import com.shroudlabs.shroud.core.domain.PreviewEngine
import com.shroudlabs.shroud.core.domain.PreviewLoadResult
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.ProjectOrigin
import com.shroudlabs.shroud.core.domain.RemoteStatus
import com.shroudlabs.shroud.core.domain.RepoRef
import com.shroudlabs.shroud.core.domain.RevertResult
import com.shroudlabs.shroud.core.domain.SecretFinding
import com.shroudlabs.shroud.engine.voice.VoiceEvent
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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

    private fun TestScope.start(devMode: Boolean = false): StudioCoordinator {
        coordinator = StudioCoordinator(
            projectId, agent, preview, git, projects, FixedClock, StandardTestDispatcher(testScheduler),
            devDetails = { devMode },
        )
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
    fun retryAfterAMissingKeyResendsTheRequestWithoutAFailure() = runTest {
        saveProject()
        git.branch = "shroud/x"
        start().open()
        advanceUntilIdle()
        agent.next = AgentEvent.Failed(FailureReason.ApiKeyNeeded(rejected = false))
        coordinator.submit("add a button", InputMode.Typed, selection = null)
        advanceUntilIdle()
        assertEquals(FailureReason.ApiKeyNeeded(rejected = false), assertIs<PipelineState.Failed>(coordinator.state.value).reason)

        agent.next = null
        coordinator.fix()
        advanceUntilIdle()

        assertEquals("add a button", agent.requests.last().instruction)
        assertEquals(null, agent.failures.last())
        assertIs<PipelineState.AwaitingApproval>(coordinator.state.value)
    }

    @Test
    fun reviewCarriesTheDiffOnlyInDeveloperMode() = runTest {
        saveProject()
        git.branch = "shroud/x"
        start(devMode = true).open()
        advanceUntilIdle()
        coordinator.submit("add a button", InputMode.Typed, selection = null)
        advanceUntilIdle()
        assertEquals("diff --git a/App.kt b/App.kt", coordinator.review.value?.details?.diff)
        coordinator.close()

        start(devMode = false).open()
        advanceUntilIdle()
        coordinator.submit("add a button", InputMode.Typed, selection = null)
        advanceUntilIdle()
        assertIs<PipelineState.AwaitingApproval>(coordinator.state.value)
        assertEquals(null, coordinator.review.value?.details)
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

    @Test
    fun theirChangesFastForwardWhenNothingIsMine() = runTest {
        saveProject()
        git.branch = "shroud/x"
        git.defaultStatus = RemoteStatus.Behind(CommitId("r1"))
        git.mergeResult = MergeResult.FastForwarded(CommitId("r1"))
        val messages = mutableListOf<StudioMessage>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { start().messages.toList(messages) }
        coordinator.open()
        advanceUntilIdle()

        assertEquals(listOf("discard", "merge:Combine"), git.calls)
        assertEquals(listOf(StudioMessage.GotLatest), messages)
        assertEquals(PipelineState.Idle, coordinator.state.value)
    }

    @Test
    fun divergedBranchesShowTheConflictInsteadOfTheApp() = runTest {
        saveProject()
        git.branch = "shroud/x"
        git.defaultStatus = RemoteStatus.Diverged(CommitId("l1"), CommitId("r1"))
        start().open()
        advanceUntilIdle()

        assertEquals(PipelineState.Conflict(CommitId("l1"), CommitId("r1")), coordinator.state.value)
        // The user's version runs once, for the "before" picture of the review.
        assertEquals(1, preview.loads)
    }

    @Test
    fun publishedSessionStartsANewOneInsteadOfAConflict() = runTest {
        saveProject()
        git.branch = "shroud/old"
        git.defaultStatus = RemoteStatus.Diverged(CommitId("l1"), CommitId("r1"))
        git.mergeStateValue = MergeState.Merged
        start().open()
        advanceUntilIdle()

        assertEquals(listOf("discard", "session:changes"), git.calls)
        assertEquals(PipelineState.Idle, coordinator.state.value)
    }

    @Test
    fun keepTheirsIsReviewedThenCommittedAsAMerge() = runTest {
        openWithConflict()
        git.mergeResult = MergeResult.Merged(emptyList())

        coordinator.resolveConflict(MergeResolution.KeepTheirs)
        advanceUntilIdle()
        assertIs<PipelineState.AwaitingApproval>(coordinator.state.value)
        assertEquals(MergeResolution.KeepTheirs, coordinator.resolution.value)
        assertEquals(2, preview.loads)
        assertEquals(listOf<Byte>(1), coordinator.review.value?.before?.toList())
        assertEquals(emptyList(), agent.requests)

        coordinator.accept()
        advanceUntilIdle()
        assertIs<PipelineState.Synced>(coordinator.state.value)
        assertEquals("Use the published version", git.commitMessages.single())
        assertNull(coordinator.resolution.value)
    }

    @Test
    fun combineAsksTheAgentToResolveTheMarkersWithBothSides() = runTest {
        openWithConflict()
        git.mergeResult = MergeResult.Merged(listOf("Title.kt"))
        git.divergenceValue = Divergence(mine = listOf("Make the title pink"), theirs = listOf("Make the title blue"))

        coordinator.resolveConflict(MergeResolution.Combine)
        advanceUntilIdle()

        val instruction = agent.requests.single().instruction
        assertTrue(instruction.startsWith(PublishedChanges.COMBINE_INSTRUCTION))
        assertTrue("Changes made on this phone:\n- Make the title pink" in instruction, instruction)
        assertTrue("Changes published by others:\n- Make the title blue" in instruction, instruction)
        assertTrue(instruction.endsWith("Title.kt."))
        assertIs<PipelineState.AwaitingApproval>(coordinator.state.value)
        assertEquals(listOf<Byte>(1), coordinator.review.value?.before?.toList())
    }

    @Test
    fun crashOfTheUsersVersionDoesNotHideTheConflict() = runTest {
        saveProject()
        git.branch = "shroud/x"
        git.defaultStatus = RemoteStatus.Diverged(CommitId("l1"), CommitId("r1"))
        preview.nextLoad = PreviewLoadResult.Failed(FailureReason.PreviewCrashed("boom"))
        start().open()
        advanceUntilIdle()

        assertIs<PipelineState.Conflict>(coordinator.state.value)
    }

    @Test
    fun checkPublishedShowsAConflictThatAppearedWhileStudioWasOpen() = runTest {
        saveProject()
        git.branch = "shroud/x"
        start().open()
        advanceUntilIdle()
        git.defaultStatus = RemoteStatus.Diverged(CommitId("l1"), CommitId("r1"))

        coordinator.checkPublished()
        advanceUntilIdle()

        assertEquals(PipelineState.Conflict(CommitId("l1"), CommitId("r1")), coordinator.state.value)
        assertEquals(1, preview.loads)
    }

    @Test
    fun checkPublishedReloadsAfterTakingInTheLatest() = runTest {
        saveProject()
        git.branch = "shroud/x"
        start().open()
        advanceUntilIdle()
        git.defaultStatus = RemoteStatus.Behind(CommitId("r1"))
        git.mergeResult = MergeResult.FastForwarded(CommitId("r1"))

        coordinator.checkPublished()
        advanceUntilIdle()

        assertEquals(2, preview.loads)
        assertEquals(PipelineState.Idle, coordinator.state.value)
    }

    @Test
    fun checkPublishedWithNothingNewKeepsTheAppRunning() = runTest {
        saveProject()
        git.branch = "shroud/x"
        start().open()
        advanceUntilIdle()

        coordinator.checkPublished()
        advanceUntilIdle()

        assertEquals(1, preview.loads)
    }

    @Test
    fun goingBackFromAMergeReviewReturnsToTheConflict() = runTest {
        val conflict = openWithConflict()
        git.mergeResult = MergeResult.Merged(emptyList())
        coordinator.resolveConflict(MergeResolution.KeepMine)
        advanceUntilIdle()

        coordinator.undo()
        advanceUntilIdle()

        assertEquals(listOf("merge:KeepMine", "discard"), git.calls)
        assertEquals(conflict, coordinator.state.value)
        assertNull(coordinator.resolution.value)
    }

    @Test
    fun goBackRevertsASavedChange() = runTest {
        saveProject()
        git.branch = "shroud/x"
        val messages = mutableListOf<StudioMessage>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { start().messages.toList(messages) }
        coordinator.open()
        advanceUntilIdle()

        coordinator.goBack(entry("c1"))
        advanceUntilIdle()

        assertEquals(CommitId("r2"), assertIs<PipelineState.Synced>(coordinator.state.value).commit)
        assertEquals(CommitId("r2"), projects.projects.first().single().lastGoodCommit)
        assertEquals(listOf(StudioMessage.WentBack), messages)
        assertEquals(2, preview.loads)
    }

    @Test
    fun goBackThatConflictsLeavesTheAppAsItIs() = runTest {
        saveProject()
        git.branch = "shroud/x"
        git.revertResult = RevertResult.Conflict(listOf("Title.kt"))
        val messages = mutableListOf<StudioMessage>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { start().messages.toList(messages) }
        coordinator.open()
        advanceUntilIdle()

        coordinator.goBack(entry("c1"))
        advanceUntilIdle()

        assertEquals(listOf(StudioMessage.CantGoBack), messages)
        assertEquals(PipelineState.Idle, coordinator.state.value)
        assertEquals(1, preview.loads)
    }

    @Test
    fun goBackThatBreaksTheAppIsRolledBack() = runTest {
        saveProject()
        git.branch = "shroud/x"
        start().open()
        advanceUntilIdle()
        preview.nextLoad = PreviewLoadResult.Invalid(emptyList())

        coordinator.goBack(entry("c1"))
        advanceUntilIdle()

        assertTrue("reset:c0" in git.calls)
        assertEquals(PipelineState.Idle, coordinator.state.value)
    }

    private suspend fun TestScope.openWithConflict(): PipelineState.Conflict {
        saveProject()
        git.branch = "shroud/x"
        git.defaultStatus = RemoteStatus.Diverged(CommitId("l1"), CommitId("r1"))
        start().open()
        advanceUntilIdle()
        git.calls.clear()
        return assertIs<PipelineState.Conflict>(coordinator.state.value)
    }

    private fun entry(commit: String) = HistoryEntry(
        commit = CommitId(commit),
        subject = "Make the title red",
        committedAt = Instant.fromEpochMilliseconds(0),
        published = false,
        undoes = null,
        isMerge = false,
        isRoot = false,
    )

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
    var nextLoad: PreviewLoadResult? = null
    private var snapshots = 0
    val failures = MutableSharedFlow<FailureReason>()

    override suspend fun load(projectId: ProjectId): PreviewLoadResult {
        loads++
        return nextLoad?.also { nextLoad = null } ?: PreviewLoadResult.Ready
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
    var defaultStatus: RemoteStatus = RemoteStatus.UpToDate
    var mergeResult: MergeResult = MergeResult.UpToDate
    var mergeStateValue = MergeState.Open
    var revertResult: RevertResult = RevertResult.Reverted(CommitId("r2"))

    override suspend fun startSession(projectId: ProjectId, slug: String): String {
        calls += "session:$slug"
        return "shroud/20261219-$slug".also { branch = it }
    }

    override suspend fun currentBranch(projectId: ProjectId): String? = branch

    override suspend fun diff(projectId: ProjectId, maxChars: Int): String = "diff --git a/App.kt b/App.kt"

    var headValue = CommitId("c0")

    override suspend fun head(projectId: ProjectId): CommitId = headValue

    override suspend fun commit(projectId: ProjectId, message: String): CommitResult {
        commitMessages += message
        return commitResult
    }

    override suspend fun discardChanges(projectId: ProjectId) {
        calls += "discard"
    }

    override suspend fun clone(project: Project) = error("not used")

    override suspend fun initialize(project: Project, message: String) = error("not used")

    override suspend fun fetch(projectId: ProjectId): FetchResult = FetchResult.Fetched(RemoteStatus.UpToDate)

    override suspend fun connect(projectId: ProjectId, repo: RepoRef, defaultBranch: String) = error("not used")

    override suspend fun push(projectId: ProjectId, branch: String?) = error("not used")

    override suspend fun revert(projectId: ProjectId, commit: CommitId): RevertResult = revertResult

    override suspend fun mergeState(projectId: ProjectId, branch: String): MergeState = mergeStateValue

    override suspend fun defaultBranchStatus(projectId: ProjectId): RemoteStatus = defaultStatus

    override suspend fun mergeDefaultBranch(projectId: ProjectId, resolution: MergeResolution): MergeResult {
        calls += "merge:$resolution"
        (mergeResult as? MergeResult.FastForwarded)?.let { headValue = it.head }
        return mergeResult
    }

    override suspend fun resetTo(projectId: ProjectId, commit: CommitId) {
        calls += "reset:${commit.value}"
    }

    override suspend fun history(projectId: ProjectId, limit: Int): List<HistoryEntry> = emptyList()

    var divergenceValue = Divergence(emptyList(), emptyList())

    override suspend fun divergence(projectId: ProjectId, limit: Int): Divergence = divergenceValue
}

private class MemoryDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        transform(state.value).also { state.value = it }
}
