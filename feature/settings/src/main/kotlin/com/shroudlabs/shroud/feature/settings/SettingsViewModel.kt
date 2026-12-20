package com.shroudlabs.shroud.feature.settings

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shroudlabs.shroud.core.data.AppSettings
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.data.Secret
import com.shroudlabs.shroud.core.data.SecretStore
import com.shroudlabs.shroud.core.data.UsageRepository
import com.shroudlabs.shroud.core.data.UsageSummary
import com.shroudlabs.shroud.core.domain.AgentModel
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.agent.ApiKeyVerifier
import com.shroudlabs.shroud.engine.agent.KeyCheck
import com.shroudlabs.shroud.engine.apk.ShroudUpdater
import com.shroudlabs.shroud.engine.apk.UpdateState
import com.shroudlabs.shroud.engine.github.GitHubAuth
import com.shroudlabs.shroud.engine.github.GitHubError
import com.shroudlabs.shroud.engine.github.GitHubResult
import com.shroudlabs.shroud.engine.github.SignInResult
import com.shroudlabs.shroud.engine.github.UserState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private data class Stored(
    val keySaved: Boolean,
    val model: AgentModel,
    val usage: UsageSummary,
    val apps: List<Project>,
    val devMode: Boolean,
    val botTokenSaved: Boolean,
)

private data class Local(
    val replacingKey: Boolean = false,
    val checkingKey: Boolean = false,
    val keyError: Int? = null,
    val keyJustSaved: Boolean = false,
    val github: GitHubUi = GitHubUi.Checking,
    val confirmDelete: ProjectId? = null,
)

class SettingsViewModel(
    private val secrets: SecretStore,
    private val keyVerifier: ApiKeyVerifier,
    private val settings: AppSettings,
    usage: UsageRepository,
    private val auth: GitHubAuth,
    private val projects: ProjectRepository,
    private val updater: ShroudUpdater,
    private val isDebugBuild: Boolean = BuildConfig.DEBUG,
) : ViewModel(), SettingsContract {
    private val keyField = TextFieldState()
    private val botTokenField = TextFieldState()
    private val local = MutableStateFlow(Local())
    private var signInJob: Job? = null

    private val _events = MutableSharedFlow<SettingsUiEvent>()
    val events: SharedFlow<SettingsUiEvent> = _events.asSharedFlow()

    private val stored = combine(
        combine(secrets.isSet(Secret.AnthropicApiKey), settings.model, usage.thisMonth(), ::Triple),
        combine(projects.projects, settings.devMode, secrets.isSet(Secret.GitHubToken), ::Triple),
    ) { (keySaved, model, summary), (apps, devMode, botSaved) ->
        Stored(keySaved, model, summary, apps, devMode, botSaved)
    }

    val uiState: StateFlow<SettingsUiState> = combine(stored, local, updater.state) { stored, local, update ->
        val showDev = isDebugBuild && stored.devMode
        val apps = stored.apps.map { AppItem(it.id, it.name, it.repo?.fullName) }
        SettingsUiState.Loaded(
            apiKey = ApiKeyUi(
                isSaved = stored.keySaved,
                field = keyField.takeIf { !stored.keySaved || local.replacingKey },
                isChecking = local.checkingKey,
                error = local.keyError,
                justSaved = local.keyJustSaved,
            ),
            model = stored.model,
            usage = UsageUi(
                requests = stored.usage.requests,
                estimatedCostUsd = stored.usage.estimatedCostUsd,
                tokens = stored.usage.total.takeIf { showDev },
            ),
            github = local.github,
            update = UpdateUi(updater.installedVersion, update),
            apps = apps,
            confirmDelete = apps.firstOrNull { it.id == local.confirmDelete },
            dev = if (isDebugBuild) DevUi(stored.devMode, stored.botTokenSaved, botTokenField) else null,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState.Loading)

    init {
        viewModelScope.launch { refreshGitHub() }
        if (updater.state.value == UpdateState.NotChecked) updater.check()
    }

    override fun onBack() {
        viewModelScope.launch { _events.emit(SettingsUiEvent.Close) }
    }

    override fun onGetKey() {
        viewModelScope.launch { _events.emit(SettingsUiEvent.OpenUrl(KEYS_URL)) }
    }

    override fun onSaveKey() {
        val key = keyField.text.toString().trim()
        if (key.isEmpty() || local.value.checkingKey) return
        local.update { it.copy(checkingKey = true, keyError = null, keyJustSaved = false) }
        viewModelScope.launch {
            val error = when (keyVerifier.check(key)) {
                KeyCheck.Valid -> null
                KeyCheck.Rejected -> R.string.settings_key_error_rejected
                KeyCheck.Offline -> R.string.settings_key_error_offline
                KeyCheck.Failed -> R.string.settings_key_error_failed
            }
            if (error == null) {
                secrets.put(Secret.AnthropicApiKey, key)
                keyField.clearText()
            }
            local.update {
                it.copy(checkingKey = false, keyError = error, keyJustSaved = error == null, replacingKey = error != null && it.replacingKey)
            }
        }
    }

    override fun onReplaceKey() {
        keyField.clearText()
        local.update { it.copy(replacingKey = true, keyError = null, keyJustSaved = false) }
    }

    override fun onCancelReplaceKey() {
        keyField.clearText()
        local.update { it.copy(replacingKey = false, keyError = null) }
    }

    override fun onRemoveKey() {
        viewModelScope.launch {
            secrets.remove(Secret.AnthropicApiKey)
            local.update { it.copy(replacingKey = false, keyError = null, keyJustSaved = false) }
        }
    }

    override fun onModelSelected(model: AgentModel) {
        viewModelScope.launch { settings.setModel(model) }
    }

    override fun onOpenConsole() {
        viewModelScope.launch { _events.emit(SettingsUiEvent.OpenUrl(USAGE_URL)) }
    }

    override fun onSignIn() {
        if (signInJob?.isActive == true) return
        local.update { it.copy(github = GitHubUi.Starting) }
        signInJob = viewModelScope.launch {
            val code = when (val started = auth.start()) {
                is GitHubResult.Failed -> {
                    local.update { it.copy(github = GitHubUi.SignedOut(started.error.toMessage())) }
                    return@launch
                }
                is GitHubResult.Ok -> started.value
            }
            local.update { it.copy(github = GitHubUi.WaitingForApproval(code.userCode, code.verificationUri)) }
            val github = when (val result = auth.awaitSignIn(code)) {
                is SignInResult.SignedIn -> GitHubUi.SignedIn(result.user.login)
                SignInResult.Denied -> GitHubUi.SignedOut(R.string.settings_github_error_denied)
                SignInResult.Expired -> GitHubUi.SignedOut(R.string.settings_github_error_expired)
                is SignInResult.Failed -> GitHubUi.SignedOut(result.error.toMessage())
            }
            local.update { it.copy(github = github) }
        }
    }

    override fun onOpenGitHub() {
        val waiting = local.value.github as? GitHubUi.WaitingForApproval ?: return
        viewModelScope.launch { _events.emit(SettingsUiEvent.CopyCodeAndOpen(waiting.userCode, waiting.verificationUri)) }
    }

    override fun onCancelSignIn() {
        signInJob?.cancel()
        local.update { it.copy(github = GitHubUi.SignedOut(error = null)) }
    }

    override fun onSignOut() {
        viewModelScope.launch {
            auth.signOut()
            local.update { it.copy(github = GitHubUi.SignedOut(error = null)) }
        }
    }

    override fun onCheckForUpdate() {
        updater.check()
    }

    override fun onInstallUpdate() {
        updater.install()
    }

    override fun onOpenReleasePage() {
        viewModelScope.launch { _events.emit(SettingsUiEvent.OpenUrl(RELEASES_URL)) }
    }

    override fun onDeleteApp(id: ProjectId) {
        local.update { it.copy(confirmDelete = id) }
    }

    override fun onConfirmDelete() {
        val id = local.value.confirmDelete ?: return
        local.update { it.copy(confirmDelete = null) }
        viewModelScope.launch { projects.delete(id) }
    }

    override fun onDismissDelete() {
        local.update { it.copy(confirmDelete = null) }
    }

    override fun onDevModeChange(enabled: Boolean) {
        if (!isDebugBuild) return
        viewModelScope.launch { settings.setDevMode(enabled) }
    }

    override fun onSaveBotToken() {
        if (!isDebugBuild) return
        val token = botTokenField.text.toString().trim()
        if (token.isEmpty()) return
        viewModelScope.launch {
            secrets.put(Secret.GitHubToken, token)
            botTokenField.clearText()
        }
    }

    override fun onRemoveBotToken() {
        if (!isDebugBuild) return
        viewModelScope.launch { secrets.remove(Secret.GitHubToken) }
    }

    private suspend fun refreshGitHub() {
        val github = when (val state = auth.currentUser()) {
            is UserState.SignedIn -> GitHubUi.SignedIn(state.user.login)
            UserState.SignedOut -> GitHubUi.SignedOut(error = null)
            is UserState.Unknown -> GitHubUi.Unverified
        }
        local.update { if (it.github == GitHubUi.Checking) it.copy(github = github) else it }
    }

    private fun GitHubError.toMessage(): Int = when (this) {
        GitHubError.Offline -> R.string.settings_github_error_offline
        else -> R.string.settings_github_error_failed
    }

    internal companion object {
        const val KEYS_URL = "https://platform.claude.com/settings/keys"
        const val USAGE_URL = "https://platform.claude.com/usage"
        const val RELEASES_URL = "https://github.com/shroud-labs/Shroud/releases/latest"
    }
}
