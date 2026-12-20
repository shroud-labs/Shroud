package com.shroudlabs.shroud.feature.publish

import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState

interface PublishContract {
    fun onBack()
    fun onConnect()
    fun onPublish()
    fun onCreateApk()
    fun onBuildOnPhone()
    fun onOpenBuiltApp()
    fun onOpenLink(url: String)
    fun onDone()
    fun onCancelQueued()
}

sealed interface PublishUiState {
    data object Loading : PublishUiState

    /** The project was deleted while the screen was open. */
    data object Missing : PublishUiState

    data class Loaded(
        val projectName: String,
        val repoFullName: String?,
        val github: GitHubCard,
        val phoneApk: PhoneApkCard,
        val apk: ApkCard,
    ) : PublishUiState
}

sealed interface GitHubCard {
    /** Release builds until B2: no bot credential on the device. */
    data object Unavailable : GitHubCard

    /** A phone-only app: the three steps (make a repo, install the Shroud app on it, paste the link). */
    data class Connect(
        val link: TextFieldState,
        val isChecking: Boolean,
        @param:StringRes val error: Int?,
    ) : GitHubCard

    /** [offline]: pressing Publish queues it until the phone is online. */
    data class Ready(val offline: Boolean) : GitHubCard

    data class Working(
        @param:StringRes val step: Int,
        val stepNumber: Int,
        val stepCount: Int,
        val checksUrl: String?,
    ) : GitHubCard

    /** Waiting in the offline queue (R2). */
    data object Queued : GitHubCard

    data class Published(val pullRequestUrl: String) : GitHubCard

    data class Failed(
        @param:StringRes val message: Int,
        val checksUrl: String?,
    ) : GitHubCard
}

/** Create APK on this phone (P6): build, install as its own app, open. */
sealed interface PhoneApkCard {
    data object Ready : PhoneApkCard

    /** [total] > 0 when the step counts items (platform libraries on the first build). */
    data class Working(
        @param:StringRes val step: Int,
        val done: Int,
        val total: Int,
    ) : PhoneApkCard

    data object Installed : PhoneApkCard

    data class Failed(@param:StringRes val message: Int) : PhoneApkCard
}

/** Create APK by GitHub's CI, for apps connected to GitHub. */
sealed interface ApkCard {
    data object Unavailable : ApkCard

    /** Phone-only apps: CI builds need GitHub. */
    data object NeedsGitHub : ApkCard

    data object Ready : ApkCard

    data class Working(
        @param:StringRes val step: Int,
        val runUrl: String?,
    ) : ApkCard

    data class Done(val downloadUrl: String) : ApkCard

    data class Failed(
        @param:StringRes val message: Int,
        val runUrl: String?,
    ) : ApkCard
}

sealed interface PublishUiEvent {
    data class OpenLink(val url: String) : PublishUiEvent
    data object Close : PublishUiEvent
}
