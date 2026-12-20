package com.shroudlabs.shroud.feature.studio

import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.domain.AgentEvent
import com.shroudlabs.shroud.core.domain.ChangeRequest
import com.shroudlabs.shroud.core.domain.ChangeRequestId
import com.shroudlabs.shroud.core.domain.ChangeSet
import com.shroudlabs.shroud.core.domain.CodeAgent
import com.shroudlabs.shroud.core.domain.CommitId
import com.shroudlabs.shroud.core.domain.CommitResult
import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.Divergence
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.core.domain.GitRepository
import com.shroudlabs.shroud.core.domain.HistoryEntry
import com.shroudlabs.shroud.core.domain.MergeResolution
import com.shroudlabs.shroud.core.domain.MergeResult
import com.shroudlabs.shroud.core.domain.InputMode
import com.shroudlabs.shroud.core.domain.NodeSelection
import com.shroudlabs.shroud.core.domain.PipelineState
import com.shroudlabs.shroud.core.domain.PreviewEngine
import com.shroudlabs.shroud.core.domain.PreviewLoadResult
import com.shroudlabs.shroud.core.domain.TokenUsage
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.RevertResult
import com.shroudlabs.shroud.core.domain.SESSION_SLUG
import com.shroudlabs.shroud.core.domain.hasErrors
import com.shroudlabs.shroud.engine.voice.VoiceEvent
import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch

/** What the app looked like before and after the change under review (small JPEGs). */
class ChangeReview(
    val before: ByteArray?,
    val after: ByteArray?,
    val details: DevDetails? = null,
)

/** Developer mode only: the raw diff and what the agent spent. */
class DevDetails(val diff: String, val usage: TokenUsage?)

/** Short messages about something the coordinator did on its own or could not do. */
enum class StudioMessage { GotLatest, WentBack, CantGoBack }

/**
 * Drives one project's [PipelineState]: agent, compile, preview, approval, local commit on the
 * session branch. The only writer of that state. Each action is ignored unless the pipeline is in
 * a state that allows it, so double taps are harmless. Runs on the main thread.
 */
class StudioCoordinator(
    private val projectId: ProjectId,
    private val agent: CodeAgent,
    private val preview: PreviewEngine,
    private val git: GitRepository,
    private val projects: ProjectRepository,
    private val clock: Clock,
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val devDetails: suspend () -> Boolean = { false },
) {
    private val log = Logger.withTag("StudioCoordinator")
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val sync = PublishedChanges(projectId, git, clock)

    private val _state = MutableStateFlow<PipelineState>(PipelineState.Idle)
    val state: StateFlow<PipelineState> = _state.asStateFlow()

    private val _progress = MutableStateFlow<String?>(null)
    /** The agent's latest plain-language step ("Working on HomeContent.kt"). */
    val progress: StateFlow<String?> = _progress.asStateFlow()

    private val _review = MutableStateFlow<ChangeReview?>(null)
    val review: StateFlow<ChangeReview?> = _review.asStateFlow()

    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    private val _resolution = MutableStateFlow<MergeResolution?>(null)
    /** How the conflict under review is being resolved; null outside a conflict. */
    val resolution: StateFlow<MergeResolution?> = _resolution.asStateFlow()

    private val _messages = MutableSharedFlow<StudioMessage>(extraBufferCapacity = 4)
    val messages: SharedFlow<StudioMessage> = _messages.asSharedFlow()

    private var job: Job? = null
    private var opened = false
    private var lastGood: CommitId? = null

    /** The request whose edits are in the working tree but not committed yet. */
    private var pending: ChangeRequest? = null
    private var before: ByteArray? = null

    /** The conflict being resolved, to return to when the user goes back. */
    private var conflict: PipelineState.Conflict? = null

    /** The user's version before a conflict was resolved: the "before" picture of every resolution's review. */
    private var conflictBefore: ByteArray? = null

    /** True while the user's version starts for that picture; its crashes don't hide the conflict. */
    private var preparingConflict = false

    private val isReady: Boolean
        get() = job?.isActive != true && (_state.value is PipelineState.Idle || _state.value is PipelineState.Synced)

    /** Puts the checkout on a session branch and starts the app. */
    fun open() {
        if (opened) return
        opened = true
        scope.launch { preview.runtimeFailures.collect(::onRuntimeFailure) }
        job = scope.launch {
            if (!startSession()) return@launch
            if (!takeInPublishedChanges(appRunning = false)) return@launch
            refreshHistory()
            loadApp()
        }
    }

    /**
     * Looks for newly published changes while Studio stays open, e.g. back from a publish that
     * someone else's change got in the way of. Takes them in like [open] does; ignored while busy.
     */
    fun checkPublished() {
        if (!opened || !isReady) {
            log.i { "published changes not checked: opened=$opened state=${_state.value::class.simpleName} busy=${job?.isActive}" }
            return
        }
        job = scope.launch {
            log.i { "checking for published changes" }
            val head = attempt("head") { git.head(projectId) }
            if (!takeInPublishedChanges(appRunning = true)) {
                log.i { "published changes: ${_state.value::class.simpleName}" }
                return@launch
            }
            log.i { "published changes taken in: moved=${lastGood != head}" }
            if (lastGood != head) {
                refreshHistory()
                loadApp()
            }
        }
    }

    /** One voice session: [PipelineState.Listening] while it runs. Returns the final or failed event. */
    suspend fun listen(events: Flow<VoiceEvent>): VoiceEvent? {
        if (!isReady) return null
        val previous = _state.value
        _state.value = PipelineState.Listening("")
        var last: VoiceEvent? = null
        try {
            events
                .transformWhile { event ->
                    emit(event)
                    event !is VoiceEvent.Final && event !is VoiceEvent.Failed
                }
                .collect { event ->
                    last = event
                    if (event is VoiceEvent.Partial) _state.value = PipelineState.Listening(event.text)
                }
        } finally {
            if (_state.value is PipelineState.Listening) _state.value = previous
        }
        return last
    }

    fun submit(instruction: String, inputMode: InputMode, selection: NodeSelection?) {
        if (!isReady || instruction.isBlank()) return
        val request = ChangeRequest(
            id = ChangeRequestId(UUID.randomUUID().toString()),
            projectId = projectId,
            instruction = instruction.trim(),
            inputMode = inputMode,
            selection = selection,
            requestedAt = clock.now(),
        )
        job = scope.launch {
            before = preview.snapshot()
            runChange(request, previousFailure = null)
        }
    }

    fun accept() {
        val changeSet = (_state.value as? PipelineState.AwaitingApproval)?.changeSet ?: return
        job = scope.launch { commit(changeSet) }
    }

    /** Throws the proposed change away and asks the agent again with the same words. */
    fun tryAgain() {
        val request = pending ?: return
        if (_state.value !is PipelineState.AwaitingApproval && _state.value !is PipelineState.Failed) return
        val resolving = conflict
        val resolution = _resolution.value
        job = scope.launch {
            if (!discard()) return@launch
            if (resolving != null && resolution != null) {
                resolve(resolving, resolution)
            } else {
                runChange(request.copy(id = ChangeRequestId(UUID.randomUUID().toString()), requestedAt = clock.now()), null)
            }
        }
    }

    /** "Go back": drops uncommitted edits and runs the last saved version again, or returns to the conflict. */
    fun undo() {
        if (_state.value !is PipelineState.AwaitingApproval && _state.value !is PipelineState.Failed) return
        job?.cancel()
        val resolving = conflict
        job = scope.launch {
            if (!opened || !discard()) return@launch
            if (resolving != null) {
                _review.value = null
                _resolution.value = null
                _state.value = resolving
            } else {
                loadApp()
            }
        }
    }

    /** Undoes an earlier saved change with a new commit ("go back" in the history). */
    fun goBack(entry: HistoryEntry) {
        if (!isReady) return
        job = scope.launch {
            val previous = attempt("head") { git.head(projectId) }
            val reverted = previous?.let { attempt("revert") { git.revert(projectId, entry.commit) } }
            if (reverted !is RevertResult.Reverted || previous == null) {
                _messages.tryEmit(StudioMessage.CantGoBack)
                return@launch
            }
            _state.value = PipelineState.Previewing(
                ChangeSet(ChangeRequestId(UUID.randomUUID().toString()), entry.subject, "", emptyList(), reverted.commit),
            )
            if (preview.load(projectId) == PreviewLoadResult.Ready) {
                saved(reverted.commit)
                _messages.tryEmit(StudioMessage.WentBack)
            } else {
                // The older code no longer fits the rest of the app; keep what worked.
                guarded { git.resetTo(projectId, previous) }
                _messages.tryEmit(StudioMessage.CantGoBack)
                loadApp()
            }
        }
    }

    /** Answers the conflict screen: combine with the agent's help, keep the user's version, or take theirs. */
    fun resolveConflict(resolution: MergeResolution) {
        val current = _state.value as? PipelineState.Conflict ?: return
        if (job?.isActive == true) return
        job = scope.launch { resolve(current, resolution) }
    }

    /** Lets the agent repair what failed (the pending change if there is one, else the running app), or retries after a key problem. */
    fun fix() {
        val failed = _state.value as? PipelineState.Failed ?: return
        val request = pending ?: ChangeRequest(
            id = ChangeRequestId(UUID.randomUUID().toString()),
            projectId = projectId,
            instruction = FIX_INSTRUCTION,
            inputMode = InputMode.Typed,
            selection = null,
            requestedAt = clock.now(),
        )
        // A missing key is fixed in Settings; the retry is the same request, with nothing for the agent to repair.
        val previousFailure = failed.reason.takeUnless { it is FailureReason.ApiKeyNeeded }
        job = scope.launch {
            if (before == null) before = preview.snapshot()
            runChange(request, previousFailure)
        }
    }

    fun close() {
        scope.cancel()
    }

    private suspend fun startSession(): Boolean = guarded {
        val project = projects.get(projectId) ?: error("Project ${projectId.value} not found")
        // Edits that were never accepted (Shroud closed mid-change) are dropped; only commits are kept.
        git.discardChanges(projectId)
        val branch = git.currentBranch(projectId)
        if (branch == null || branch == project.defaultBranch) git.startSession(projectId, SESSION_SLUG)
        lastGood = git.head(projectId)
    }

    /**
     * Returns false when the user has to choose (the state is then [PipelineState.Conflict]) or a
     * git step failed. Before a conflict is shown the user's version runs, unless [appRunning]
     * already, so its picture can stand as "before" in the review.
     */
    private suspend fun takeInPublishedChanges(appRunning: Boolean): Boolean {
        var outcome: PublishedChanges.Outcome = PublishedChanges.Outcome.UpToDate
        if (!guarded { outcome = sync.takeIn() }) return false
        return when (val result = outcome) {
            PublishedChanges.Outcome.UpToDate -> true
            is PublishedChanges.Outcome.Moved -> {
                lastGood = result.head
                if (result.gotLatest) _messages.tryEmit(StudioMessage.GotLatest)
                true
            }
            is PublishedChanges.Outcome.Conflict -> {
                refreshHistory()
                conflictBefore = pictureOfCurrentVersion(appRunning)
                _state.value = result.state
                false
            }
        }
    }

    private suspend fun pictureOfCurrentVersion(appRunning: Boolean): ByteArray? {
        if (appRunning) return preview.snapshot()
        preparingConflict = true
        return try {
            if (preview.load(projectId) != PreviewLoadResult.Ready) return null
            delay(AFTER_SNAPSHOT_DELAY)
            preview.snapshot()
        } finally {
            preparingConflict = false
        }
    }

    private suspend fun resolve(current: PipelineState.Conflict, resolution: MergeResolution) {
        conflict = current
        _resolution.value = resolution
        _state.value = PipelineState.Previewing(sync.mergeChangeSet(resolution))
        // Read before merging; the merge doesn't move HEAD, but a failed one must not lose the request.
        val sides = if (resolution == MergeResolution.Combine) attempt("divergence") { sync.divergence() } else null
        val merged = attempt("merge") { git.mergeDefaultBranch(projectId, resolution) } ?: run {
            endResolution()
            _state.value = failed(FailureReason.GitFailed("Merging the published version failed"))
            return
        }
        before = conflictBefore
        when (merged) {
            MergeResult.UpToDate, is MergeResult.FastForwarded -> {
                endResolution()
                conflictBefore = null
                lastGood = git.head(projectId)
                refreshHistory()
                loadApp()
            }
            is MergeResult.Merged -> {
                val request = sync.combineRequest(merged.conflicts, sides ?: Divergence(emptyList(), emptyList()))
                if (merged.conflicts.isEmpty()) {
                    pending = request
                    showChange(sync.mergeChangeSet(resolution))
                } else {
                    runChange(request, previousFailure = null)
                }
            }
        }
    }

    private suspend fun refreshHistory() {
        _history.value = attempt("history") { sync.history() }.orEmpty()
    }

    private fun endResolution() {
        conflict = null
        _resolution.value = null
    }

    /** Runs a step whose failure is reported some other way than [PipelineState.Failed]. */
    private suspend fun <T> attempt(step: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.w(e) { "$step failed" }
        null
    }

    private suspend fun loadApp() {
        _progress.value = null
        _review.value = null
        before = null
        _state.value = when (val result = preview.load(projectId)) {
            PreviewLoadResult.Ready -> PipelineState.Idle
            is PreviewLoadResult.Invalid -> failed(FailureReason.ValidationFailed(result.diagnostics))
            is PreviewLoadResult.Failed -> failed(result.reason)
        }
    }

    private suspend fun runChange(request: ChangeRequest, previousFailure: FailureReason?) {
        pending = request
        _review.value = null
        _progress.value = null
        _state.value = PipelineState.Understanding(request)
        var lastDiagnostics = emptyList<Diagnostic>()
        var outcome: AgentEvent? = null
        agent.run(request, previousFailure).collect { event ->
            when (event) {
                is AgentEvent.Progress -> {
                    _progress.value = event.message
                    if (_state.value is PipelineState.Understanding) _state.value = PipelineState.Editing(request)
                }
                is AgentEvent.FileChanged -> if (_state.value !is PipelineState.FixLoop) _state.value = PipelineState.Editing(request)
                is AgentEvent.Validated -> {
                    lastDiagnostics = event.diagnostics
                    if (!event.diagnostics.hasErrors) _state.value = PipelineState.Validating(request)
                }
                is AgentEvent.FixAttempt -> _state.value = PipelineState.FixLoop(request, event.attempt, lastDiagnostics)
                is AgentEvent.Completed, is AgentEvent.Failed -> outcome = event
            }
        }
        when (val done = outcome) {
            is AgentEvent.Completed -> showChange(done.changeSet)
            is AgentEvent.Failed -> _state.value = failed(done.reason)
            else -> _state.value = failed(FailureReason.AgentFailed("The agent stopped without a result"))
        }
    }

    private suspend fun showChange(changeSet: ChangeSet) {
        _state.value = PipelineState.Previewing(changeSet)
        when (val result = preview.load(projectId)) {
            PreviewLoadResult.Ready -> {
                // Let the new build draw before taking the "after" picture.
                delay(AFTER_SNAPSHOT_DELAY)
                _review.value = ChangeReview(before, preview.snapshot(), detailsFor(changeSet))
                if (_state.value is PipelineState.Previewing) _state.value = PipelineState.AwaitingApproval(changeSet)
            }
            is PreviewLoadResult.Invalid -> _state.value = failed(FailureReason.ValidationFailed(result.diagnostics))
            is PreviewLoadResult.Failed -> _state.value = failed(result.reason)
        }
    }

    private suspend fun commit(changeSet: ChangeSet) {
        _state.value = PipelineState.Committing(changeSet)
        val result = try {
            git.commit(projectId, changeSet.commitMessage)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w(e) { "commit failed" }
            _state.value = failed(FailureReason.GitFailed(e.toString()))
            return
        }
        val commit = when (result) {
            is CommitResult.Committed -> result.commit
            // The agent's edits matched what was already saved.
            CommitResult.NothingToCommit -> lastGood ?: git.head(projectId)
            is CommitResult.BlockedBySecrets -> {
                _state.value = failed(FailureReason.SecretsDetected(result.paths))
                return
            }
        } ?: run {
            _state.value = failed(FailureReason.GitFailed("Nothing was committed and the branch has no commit"))
            return
        }
        saved(commit)
    }

    private suspend fun saved(commit: CommitId) {
        lastGood = commit
        projects.get(projectId)?.let { projects.save(it.copy(lastGoodCommit = commit)) }
        pending = null
        before = null
        endResolution()
        conflictBefore = null
        _review.value = null
        _progress.value = null
        refreshHistory()
        _state.value = PipelineState.Synced(commit, build = null)
    }

    private suspend fun detailsFor(changeSet: ChangeSet): DevDetails? {
        if (!devDetails()) return null
        val diff = attempt("diff") { git.diff(projectId, MAX_DIFF_CHARS) }.orEmpty()
        return DevDetails(diff, changeSet.usage)
    }

    private suspend fun discard(): Boolean = guarded {
        git.discardChanges(projectId)
        pending = null
    }

    private fun onRuntimeFailure(reason: FailureReason) {
        // While the agent works the old build may still crash; the next load replaces it anyway.
        val state = _state.value
        if (preparingConflict) return
        val showsApp = state is PipelineState.Idle || state is PipelineState.Synced ||
            state is PipelineState.Previewing || state is PipelineState.AwaitingApproval
        if (showsApp) {
            job?.cancel()
            _state.value = failed(reason)
        }
    }

    /** Runs a git step; a failure becomes [PipelineState.Failed] and false. */
    private suspend fun guarded(block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.w(e) { "git step failed" }
        _state.value = failed(FailureReason.GitFailed(e.toString()))
        false
    }

    private fun failed(reason: FailureReason) = PipelineState.Failed(reason, lastGood)

    internal companion object {
        const val FIX_INSTRUCTION = "The app stopped working. Find the cause and fix it, keeping everything else as it is."
        val AFTER_SNAPSHOT_DELAY = 1.seconds
        const val MAX_DIFF_CHARS = 60_000
    }
}
