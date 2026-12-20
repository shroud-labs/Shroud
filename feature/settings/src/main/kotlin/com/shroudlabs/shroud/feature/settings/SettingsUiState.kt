package com.shroudlabs.shroud.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import com.shroudlabs.shroud.core.domain.AgentModel
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.TokenUsage
import com.shroudlabs.shroud.engine.apk.UpdateState

interface SettingsContract {
    fun onBack()

    fun onGetKey()

    fun onSaveKey()

    fun onReplaceKey()

    fun onCancelReplaceKey()

    fun onRemoveKey()

    fun onModelSelected(model: AgentModel)

    fun onOpenConsole()

    fun onSignIn()

    fun onOpenGitHub()

    fun onCancelSignIn()

    fun onSignOut()

    fun onCheckForUpdate()

    fun onInstallUpdate()

    fun onOpenReleasePage()

    fun onDeleteApp(id: ProjectId)

    fun onConfirmDelete()

    fun onDismissDelete()

    fun onDevModeChange(enabled: Boolean)

    fun onSaveBotToken()

    fun onRemoveBotToken()
}

sealed interface SettingsUiState {
    data object Loading : SettingsUiState

    data class Loaded(
        val apiKey: ApiKeyUi,
        val model: AgentModel,
        val usage: UsageUi,
        val github: GitHubUi,
        val update: UpdateUi,
        val apps: List<AppItem>,
        /** The app waiting for the user to confirm its deletion. */
        val confirmDelete: AppItem?,
        /** Developer section; always null in release builds. */
        val dev: DevUi?,
    ) : SettingsUiState
}

data class ApiKeyUi(
    val isSaved: Boolean,
    /** Shown while there is no key, or while the user replaces the saved one. */
    val field: TextFieldState?,
    val isChecking: Boolean,
    @StringRes val error: Int?,
    val justSaved: Boolean,
)

data class UsageUi(
    val requests: Int,
    val estimatedCostUsd: Double,
    /** Developer mode only. */
    val tokens: TokenUsage?,
)

sealed interface GitHubUi {
    data object Checking : GitHubUi

    data class SignedOut(@StringRes val error: Int?) : GitHubUi

    data object Starting : GitHubUi

    /** The user enters [userCode] at [verificationUri] on GitHub. */
    data class WaitingForApproval(
        val userCode: String,
        val verificationUri: String,
    ) : GitHubUi

    data class SignedIn(val login: String) : GitHubUi

    /** Signed in earlier, but GitHub couldn't be reached to check. */
    data object Unverified : GitHubUi
}

data class UpdateUi(
    val currentVersion: String,
    val state: UpdateState,
)

data class AppItem(
    val id: ProjectId,
    val name: String,
    /** Null while the app is only on this phone. */
    val repoFullName: String?,
)

data class DevUi(
    val devMode: Boolean,
    val botTokenSaved: Boolean,
    val botTokenField: TextFieldState,
)

sealed interface SettingsUiEvent {
    data object Close : SettingsUiEvent

    data class OpenUrl(val url: String) : SettingsUiEvent

    /** Copies the sign-in code, then opens GitHub's device page. */
    data class CopyCodeAndOpen(
        val code: String,
        val url: String,
    ) : SettingsUiEvent
}
