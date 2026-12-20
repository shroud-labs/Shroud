package com.shroudlabs.shroud.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.designsystem.component.LoadingState
import com.shroudlabs.shroud.core.designsystem.component.ShroudButton
import com.shroudlabs.shroud.core.designsystem.component.ShroudButtonStyle
import com.shroudlabs.shroud.core.designsystem.component.ShroudTopBar
import com.shroudlabs.shroud.core.designsystem.component.TopBarBack
import com.shroudlabs.shroud.core.designsystem.preview.FontScalePreview
import com.shroudlabs.shroud.core.designsystem.preview.ShroudPreview
import com.shroudlabs.shroud.core.designsystem.preview.ThemePreviews
import com.shroudlabs.shroud.core.designsystem.theme.ShroudSpacing
import com.shroudlabs.shroud.core.designsystem.util.ObserveAsEvents
import com.shroudlabs.shroud.core.domain.AgentModel
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.TokenUsage
import com.shroudlabs.shroud.engine.apk.UpdateProblem
import com.shroudlabs.shroud.engine.apk.UpdateState
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun SettingsRoute(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = koinViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    fun open(url: String) {
        // No browser installed is the only way this fails; there is nothing better to offer then.
        runCatching { uriHandler.openUri(url) }.onFailure { Logger.withTag("Settings").w(it) { "No app opens $url" } }
    }
    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            SettingsUiEvent.Close -> onClose()
            is SettingsUiEvent.OpenUrl -> open(event.url)
            is SettingsUiEvent.CopyCodeAndOpen -> {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("GitHub code", event.code))
                open(event.url)
            }
        }
    }
    SettingsScreen(uiState = uiState, contract = viewModel, modifier = modifier)
}

@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    contract: SettingsContract,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            ShroudTopBar(
                title = stringResource(R.string.settings_title),
                back = TopBarBack(stringResource(R.string.settings_back), contract::onBack),
            )
        },
    ) { innerPadding ->
        val contentModifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .consumeWindowInsets(innerPadding)
        when (uiState) {
            SettingsUiState.Loading -> LoadingState(label = stringResource(R.string.settings_loading), modifier = contentModifier)
            is SettingsUiState.Loaded -> LoadedSettings(uiState, contract, contentModifier)
        }
    }
}

@Composable
private fun LoadedSettings(
    state: SettingsUiState.Loaded,
    contract: SettingsContract,
    modifier: Modifier = Modifier,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(ShroudSpacing.lg),
        modifier = modifier
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(ShroudSpacing.md)
            .testTag("settings_content"),
    ) {
        UpdateSection(state.update, contract)
        HorizontalDivider()
        ApiKeySection(state.apiKey, contract)
        HorizontalDivider()
        ModelSection(state.model, contract)
        HorizontalDivider()
        UsageSection(state.usage, contract)
        HorizontalDivider()
        GitHubSection(state.github, contract)
        HorizontalDivider()
        AppsSection(state.apps, contract)
        if (BuildConfig.DEBUG) {
            state.dev?.let {
                HorizontalDivider()
                DevSection(it, contract)
            }
        }
    }
    state.confirmDelete?.let { DeleteDialog(it, contract) }
}

@Composable
private fun DeleteDialog(app: AppItem, contract: SettingsContract) {
    AlertDialog(
        onDismissRequest = contract::onDismissDelete,
        title = { Text(stringResource(R.string.settings_delete_title, app.name)) },
        text = { Text(stringResource(R.string.settings_delete_message)) },
        confirmButton = {
            ShroudButton(
                text = stringResource(R.string.settings_delete_confirm),
                onClick = contract::onConfirmDelete,
                style = ShroudButtonStyle.Text,
                modifier = Modifier.testTag("settings_delete_confirm"),
            )
        },
        dismissButton = {
            ShroudButton(
                text = stringResource(R.string.settings_delete_cancel),
                onClick = contract::onDismissDelete,
                style = ShroudButtonStyle.Text,
            )
        },
    )
}

private val previewContract = object : SettingsContract {
    override fun onBack() = Unit
    override fun onGetKey() = Unit
    override fun onSaveKey() = Unit
    override fun onReplaceKey() = Unit
    override fun onCancelReplaceKey() = Unit
    override fun onRemoveKey() = Unit
    override fun onModelSelected(model: AgentModel) = Unit
    override fun onOpenConsole() = Unit
    override fun onSignIn() = Unit
    override fun onOpenGitHub() = Unit
    override fun onCancelSignIn() = Unit
    override fun onSignOut() = Unit
    override fun onCheckForUpdate() = Unit
    override fun onInstallUpdate() = Unit
    override fun onOpenReleasePage() = Unit
    override fun onDeleteApp(id: ProjectId) = Unit
    override fun onConfirmDelete() = Unit
    override fun onDismissDelete() = Unit
    override fun onDevModeChange(enabled: Boolean) = Unit
    override fun onSaveBotToken() = Unit
    override fun onRemoveBotToken() = Unit
}

private val sampleApps = listOf(
    AppItem(ProjectId("a"), "Recipe Box", "someone/recipe-box"),
    AppItem(ProjectId("b"), "kmp-weather", "someone/kmp-weather"),
)

private val firstRun = SettingsUiState.Loaded(
    apiKey = ApiKeyUi(isSaved = false, field = TextFieldState(), isChecking = false, error = null, justSaved = false),
    model = AgentModel.Opus,
    usage = UsageUi(requests = 0, estimatedCostUsd = 0.0, tokens = null),
    github = GitHubUi.SignedOut(error = null),
    update = UpdateUi("0.1.0", UpdateState.UpToDate),
    apps = emptyList(),
    confirmDelete = null,
    dev = null,
)

private val configured = firstRun.copy(
    apiKey = firstRun.apiKey.copy(isSaved = true, field = null),
    model = AgentModel.Sonnet,
    usage = UsageUi(requests = 14, estimatedCostUsd = 1.23, tokens = TokenUsage(120_000, 30_000, 900_000, 80_000)),
    github = GitHubUi.SignedIn("octocat"),
    apps = sampleApps,
    dev = DevUi(devMode = true, botTokenSaved = true, botTokenField = TextFieldState()),
)

@ThemePreviews
@Composable
private fun SettingsLoadingPreview() {
    ShroudPreview { SettingsScreen(uiState = SettingsUiState.Loading, contract = previewContract) }
}

@ThemePreviews
@FontScalePreview
@Composable
private fun SettingsFirstRunPreview() {
    ShroudPreview { SettingsScreen(uiState = firstRun, contract = previewContract) }
}

@ThemePreviews
@Composable
private fun SettingsKeyErrorPreview() {
    ShroudPreview {
        SettingsScreen(
            uiState = firstRun.copy(apiKey = firstRun.apiKey.copy(error = R.string.settings_key_error_rejected)),
            contract = previewContract,
        )
    }
}

@ThemePreviews
@FontScalePreview
@Composable
private fun SettingsConfiguredPreview() {
    ShroudPreview { SettingsScreen(uiState = configured, contract = previewContract) }
}

@ThemePreviews
@FontScalePreview
@Composable
private fun SettingsSignInCodePreview() {
    ShroudPreview {
        SettingsScreen(
            uiState = configured.copy(github = GitHubUi.WaitingForApproval("WDJB-MJHT", "https://github.com/login/device")),
            contract = previewContract,
        )
    }
}

@ThemePreviews
@FontScalePreview
@Composable
private fun SettingsUpdateAvailablePreview() {
    ShroudPreview {
        SettingsScreen(
            uiState = configured.copy(
                update = UpdateUi("0.1.0", UpdateState.Available("0.2.0", "Faster previews and a new Publish screen.", 98_000_000)),
            ),
            contract = previewContract,
        )
    }
}

@ThemePreviews
@Composable
private fun SettingsUpdateFailedPreview() {
    ShroudPreview {
        SettingsScreen(
            uiState = configured.copy(update = UpdateUi("0.1.0", UpdateState.Failed(UpdateProblem.SignatureMismatch, "0.2.0"))),
            contract = previewContract,
        )
    }
}

@ThemePreviews
@Composable
private fun SettingsDeletePreview() {
    ShroudPreview { SettingsScreen(uiState = configured.copy(confirmDelete = sampleApps.first()), contract = previewContract) }
}
