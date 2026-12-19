package com.shroudlabs.shroud.feature.studio

import android.view.SurfaceView
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.ImageBitmap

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

    fun onDismissNotice()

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
        @StringRes val notice: Int?,
    ) : StudioUiState
}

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
        val summary: String,
        val before: ImageBitmap?,
        val after: ImageBitmap?,
    ) : StudioPanel

    data class Problem(
        @StringRes val title: Int,
        @StringRes val message: Int,
        val canFix: Boolean,
    ) : StudioPanel
}

sealed interface StudioUiEvent {
    data object Close : StudioUiEvent

    data object RequestMicPermission : StudioUiEvent
}
