package com.shroudlabs.shroud.feature.studio

import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.domain.ChangeRequest
import com.shroudlabs.shroud.core.domain.ChangeRequestId
import com.shroudlabs.shroud.core.domain.ChangeSet
import com.shroudlabs.shroud.core.domain.CommitId
import com.shroudlabs.shroud.core.domain.Divergence
import com.shroudlabs.shroud.core.domain.FetchResult
import com.shroudlabs.shroud.core.domain.GitRepository
import com.shroudlabs.shroud.core.domain.HistoryEntry
import com.shroudlabs.shroud.core.domain.InputMode
import com.shroudlabs.shroud.core.domain.MergeResolution
import com.shroudlabs.shroud.core.domain.MergeResult
import com.shroudlabs.shroud.core.domain.MergeState
import com.shroudlabs.shroud.core.domain.PipelineState
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.RemoteStatus
import com.shroudlabs.shroud.core.domain.SESSION_SLUG
import java.util.UUID
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException

/** Git steps around what others published on the default branch. [StudioCoordinator] turns the results into state. */
internal class PublishedChanges(
    private val projectId: ProjectId,
    private val git: GitRepository,
    private val clock: Clock,
) {
    private val log = Logger.withTag("PublishedChanges")

    sealed interface Outcome {
        data object UpToDate : Outcome

        /** The branch moved without a conflict: fast-forwarded, or a new session after a published one. */
        data class Moved(val head: CommitId?, val gotLatest: Boolean) : Outcome

        data class Conflict(val state: PipelineState.Conflict) : Outcome
    }

    /** Fetches and fast-forwards when possible. Offline or without access, it works with what is on the phone. */
    suspend fun takeIn(): Outcome {
        val fetched = try {
            git.fetch(projectId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w(e) { "fetch failed" }
            null
        }
        if (fetched !is FetchResult.Fetched) return Outcome.UpToDate
        return when (val status = git.defaultBranchStatus(projectId)) {
            is RemoteStatus.Behind -> {
                val merged = git.mergeDefaultBranch(projectId, MergeResolution.Combine)
                Outcome.Moved(git.head(projectId), gotLatest = merged is MergeResult.FastForwarded)
            }
            is RemoteStatus.Diverged -> {
                val branch = git.currentBranch(projectId)
                // A published (e.g. squash-merged) session is not a conflict: continue on a new one.
                if (branch != null && git.mergeState(projectId, branch) == MergeState.Merged) {
                    git.startSession(projectId, SESSION_SLUG)
                    Outcome.Moved(git.head(projectId), gotLatest = false)
                } else {
                    Outcome.Conflict(PipelineState.Conflict(status.localHead, status.remoteHead))
                }
            }
            RemoteStatus.UpToDate, is RemoteStatus.Ahead -> Outcome.UpToDate
        }
    }

    suspend fun history(): List<HistoryEntry> = git.history(projectId, HISTORY_LIMIT)

    /** The review shows its own copy for merges, so the summary stays empty. */
    fun mergeChangeSet(resolution: MergeResolution) = ChangeSet(
        requestId = ChangeRequestId(UUID.randomUUID().toString()),
        summary = "",
        commitMessage = when (resolution) {
            MergeResolution.Combine -> "Combine with the published version"
            MergeResolution.KeepMine -> "Keep this phone's version"
            MergeResolution.KeepTheirs -> "Use the published version"
        },
        files = emptyList(),
        commit = null,
    )

    /** What each side changed, for the combine request. Empty when git can't tell. */
    suspend fun divergence(): Divergence = git.divergence(projectId, DIVERGENCE_LIMIT)

    fun combineRequest(conflicts: List<String>, sides: Divergence) = ChangeRequest(
        id = ChangeRequestId(UUID.randomUUID().toString()),
        projectId = projectId,
        instruction = combineInstruction(conflicts, sides),
        inputMode = InputMode.Typed,
        selection = null,
        requestedAt = clock.now(),
    )

    companion object {
        const val COMBINE_INSTRUCTION = "Someone else published changes to this app while the person made other changes " +
            "on this phone, and both versions are now merged into the working tree with conflict markers " +
            "(<<<<<<<, =======, >>>>>>>) where they overlap. The part before ======= is this phone's version, " +
            "the part after it is the published one. Resolve every conflict marker so the app does what both " +
            "sides intended: when both added something, keep both; when both changed the same detail in ways " +
            "that can't both be true (for example two colours for one title), keep this phone's version of that " +
            "detail. Change nothing outside the conflicts. Then validate. In finish, say in plain words what " +
            "the combined app shows, and name any detail where this phone's version won."
        const val HISTORY_LIMIT = 50
        const val DIVERGENCE_LIMIT = 20

        internal fun combineInstruction(conflicts: List<String>, sides: Divergence): String = buildString {
            append(COMBINE_INSTRUCTION)
            if (sides.mine.isNotEmpty()) append(sides.mine.joinToString("\n", prefix = "\n\nChanges made on this phone:\n") { "- $it" })
            if (sides.theirs.isNotEmpty()) append(sides.theirs.joinToString("\n", prefix = "\n\nChanges published by others:\n") { "- $it" })
            if (conflicts.isNotEmpty()) append(conflicts.joinToString(prefix = "\n\nFiles with conflict markers: ", postfix = "."))
        }
    }
}
