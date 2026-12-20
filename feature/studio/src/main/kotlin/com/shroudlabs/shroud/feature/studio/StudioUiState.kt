package com.shroudlabs.shroud.feature.studio

import android.view.SurfaceView
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.ImageBitmap
import com.shroudlabs.shroud.core.domain.MergeResolution
import com.shroudlabs.shroud.core.domain.TokenUsage

interface StudioContract {
    fun onBack()

    fun onDraftChange(text: String)

    fun onSend()

    fun onMicClick()

    fun onMicPermissionResult(granted: Boolean)

    fun onSelectModeChange(enabled: Boolean)

    fun onClearSelection()

    fun onAccept()

    fun onTryAgain()

    fun onUndo()

    fun onFix()

    fun onOpenSettings()

    fun onOpenPublish()

    /** The screen is shown again, e.g. after Publish was closed. */
    fun onScreenResumed()

    fun onDismissNotice()

    fun onOpenHistory()

    fun onCloseHistory()

    fun onGoBackTo(changeId: String)

    fun onResolveConflict(resolution: MergeResolution)

    fun onSurfaceCreated(view: SurfaceView)

    fun onSurfaceReleased(view: SurfaceView)
}

sealed interface StudioUiState {
    data object Loading : StudioUiState

    data class Loaded(
        val projectName: String,
        val app: AppStatus,
        val panel: StudioPanel,
        val draft: String,
        val selecting: Boolean,
        /** The shroudId the user tapped in select mode, e.g. `home/title`. */
        val selection: String?,
        val notice: StudioNotice?,
        /** The change history, shown in place of the app; null when closed. */
        val history: List<ChangeItem>?,
        /** No internet: the app runs, saved changes and going back work; anything the agent does is hidden. */
        val offline: Boolean = false,
    ) : StudioUiState
}

data class StudioNotice(
    @StringRes val text: Int,
    val isProblem: Boolean,
)

data class ChangeItem(
    val id: String,
    /** For [ChangeKind.GoBack], the subject of the change that was undone. */
    val subject: String,
    val kind: ChangeKind,
    val published: Boolean,
    val committedAtMillis: Long,
    val undone: Boolean,
    val canGoBack: Boolean,
)

enum class ChangeKind { Change, GoBack, Merge }

enum class AppStatus { Starting, Running, Stopped }

/** The bottom panel and, for [Problem], the card that replaces the app. */
sealed interface StudioPanel {
    /** Waiting for a request; [saved] right after a change was kept. */
    data class Ready(val saved: Boolean) : StudioPanel

    data class Listening(val transcript: String) : StudioPanel

    data class Working(
        val instruction: String,
        @StringRes val step: Int,
        val detail: String?,
    ) : StudioPanel

    data class Review(
        @StringRes val title: Int,
        /** Empty for merges, whose title says it all. */
        val summary: String,
        val canTryAgain: Boolean,
        val before: ImageBitmap?,
        val after: ImageBitmap?,
        /** Developer mode only (debug builds). */
        val devDetails: ReviewDevDetails? = null,
    ) : StudioPanel

    /** Someone else published changes that overlap with this phone's; replaces the app. */
    data object Conflict : StudioPanel

    data class Problem(
        @StringRes val title: Int,
        @StringRes val message: Int,
        val canFix: Boolean,
        /** The Anthropic key is missing or rejected: Settings fixes it, then the same request is retried. */
        val needsKey: Boolean = false,
    ) : StudioPanel
}

data class ReviewDevDetails(
    val diff: String,
    val usage: TokenUsage?,
)

sealed interface StudioUiEvent {
    data object Close : StudioUiEvent

    data object RequestMicPermission : StudioUiEvent

    data object OpenSettings : StudioUiEvent

    data object OpenPublish : StudioUiEvent
}
