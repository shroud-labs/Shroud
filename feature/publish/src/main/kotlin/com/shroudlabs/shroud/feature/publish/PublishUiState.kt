package com.shroudlabs.shroud.feature.publish

import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState

interface PublishContract {
    fun onBack()
    fun onConnect()
    fun onPublish()
    fun onCreateApk()
    fun onOpenLink(url: String)
    fun onDone()
}

sealed interface PublishUiState {
    data object Loading : PublishUiState

    /** The project was deleted while the screen was open. */
    data object Missing : PublishUiState

    data class Loaded(
        val projectName: String,
        val repoFullName: String?,
        val github: GitHubCard,
        val apk: ApkCard,
    ) : PublishUiState
}

sealed interface GitHubCard {
    /** Release builds until B2: no bot credential on the device. */
    data object Unavailable : GitHubCard

    /** A phone-only app: the three steps (make a repo, invite shroud-bot, paste the link). */
    data class Connect(
        val link: TextFieldState,
        val isChecking: Boolean,
        @param:StringRes val error: Int?,
    ) : GitHubCard

    data object Ready : GitHubCard

    data class Working(
        @param:StringRes val step: Int,
        val stepNumber: Int,
        val stepCount: Int,
        val checksUrl: String?,
    ) : GitHubCard

    data class Published(val pullRequestUrl: String) : GitHubCard

    data class Failed(
        @param:StringRes val message: Int,
        val checksUrl: String?,
    ) : GitHubCard
}

sealed interface ApkCard {
    data object Unavailable : ApkCard

    /** Phone-only apps: CI builds need GitHub; the on-phone build is P6. */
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
