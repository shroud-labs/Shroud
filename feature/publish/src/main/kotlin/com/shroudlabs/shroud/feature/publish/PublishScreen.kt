package com.shroudlabs.shroud.feature.publish

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shroudlabs.shroud.engine.github.AppTokenBroker
import com.shroudlabs.shroud.core.designsystem.component.ErrorState
import com.shroudlabs.shroud.core.designsystem.component.LoadingState
import com.shroudlabs.shroud.core.designsystem.component.ShroudButton
import com.shroudlabs.shroud.core.designsystem.component.ShroudButtonStyle
import com.shroudlabs.shroud.core.designsystem.component.ShroudTopBar
import com.shroudlabs.shroud.core.designsystem.component.TopBarBack
import com.shroudlabs.shroud.core.designsystem.preview.FontScalePreview
import com.shroudlabs.shroud.core.designsystem.preview.ShroudPreview
import com.shroudlabs.shroud.core.designsystem.preview.ThemePreviews
import com.shroudlabs.shroud.core.designsystem.theme.ShroudSpacing
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme
import com.shroudlabs.shroud.core.designsystem.util.ObserveAsEvents
import com.shroudlabs.shroud.core.domain.ProjectId
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun PublishRoute(
    projectId: ProjectId,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PublishViewModel = koinViewModel { parametersOf(projectId) },
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            is PublishUiEvent.OpenLink -> uriHandler.openUri(event.url)
            PublishUiEvent.Close -> onClose()
        }
    }
    PublishScreen(uiState = uiState, contract = viewModel, modifier = modifier)
}

@Composable
fun PublishScreen(
    uiState: PublishUiState,
    contract: PublishContract,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            ShroudTopBar(
                title = stringResource(R.string.publish_title),
                back = TopBarBack(stringResource(R.string.publish_back), contract::onBack),
            )
        },
    ) { innerPadding ->
        val contentModifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .consumeWindowInsets(innerPadding)
        when (uiState) {
            PublishUiState.Loading -> LoadingState(label = stringResource(R.string.publish_loading), modifier = contentModifier)
            PublishUiState.Missing -> ErrorState(
                message = stringResource(R.string.publish_missing),
                retryLabel = stringResource(R.string.publish_back),
                onRetry = contract::onBack,
                modifier = contentModifier,
            )
            is PublishUiState.Loaded -> Column(
                modifier = contentModifier
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(ShroudSpacing.md),
                verticalArrangement = Arrangement.spacedBy(ShroudSpacing.md),
            ) {
                GitHubSection(uiState, contract)
                ApkSection(uiState.phoneApk, uiState.apk, contract)
            }
        }
    }
}

@Composable
private fun GitHubSection(state: PublishUiState.Loaded, contract: PublishContract) {
    Section(title = stringResource(R.string.publish_github_heading)) {
        when (val card = state.github) {
            GitHubCard.Unavailable -> Body(stringResource(R.string.publish_github_unavailable))
            is GitHubCard.Connect -> ConnectForm(card, contract)
            is GitHubCard.Ready -> {
                Body(stringResource(R.string.publish_github_body, state.repoFullName.orEmpty()))
                if (card.offline) Body(stringResource(R.string.publish_github_offline), muted = true, live = true)
                ShroudButton(text = stringResource(R.string.publish_github_action), onClick = contract::onPublish)
            }
            GitHubCard.Queued -> {
                Body(stringResource(R.string.publish_queued), live = true)
                ShroudButton(
                    text = stringResource(R.string.publish_queued_cancel),
                    onClick = contract::onCancelQueued,
                    style = ShroudButtonStyle.Secondary,
                )
            }
            is GitHubCard.Working -> {
                Progress(stringResource(card.step), card.stepNumber.toFloat() / card.stepCount)
                Body(stringResource(R.string.publish_step_progress, card.stepNumber, card.stepCount), muted = true)
                card.checksUrl?.let { LinkButton(stringResource(R.string.publish_see_checks), it, contract) }
            }
            is GitHubCard.Published -> {
                Body(stringResource(R.string.publish_published), live = true)
                ShroudButton(text = stringResource(R.string.publish_done), onClick = contract::onDone)
                LinkButton(stringResource(R.string.publish_open_github), card.pullRequestUrl, contract)
            }
            is GitHubCard.Failed -> {
                Body(stringResource(card.message), error = true, live = true)
                if (card.message == R.string.publish_problem_not_installed) {
                    LinkButton(stringResource(R.string.publish_install_app), AppTokenBroker.INSTALL_URL, contract)
                }
                ShroudButton(text = stringResource(R.string.publish_try_again), onClick = contract::onPublish)
                card.checksUrl?.let { LinkButton(stringResource(R.string.publish_see_checks), it, contract) }
            }
        }
    }
}

@Composable
private fun ConnectForm(card: GitHubCard.Connect, contract: PublishContract) {
    Body(stringResource(R.string.publish_connect_intro))
    Body(stringResource(R.string.publish_connect_step_1))
    Body(stringResource(R.string.publish_connect_step_2))
    LinkButton(stringResource(R.string.publish_install_app), AppTokenBroker.INSTALL_URL, contract)
    Body(stringResource(R.string.publish_connect_step_3))
    OutlinedTextField(
        state = card.link,
        label = { Text(stringResource(R.string.publish_connect_label)) },
        placeholder = { Text(stringResource(R.string.publish_connect_placeholder)) },
        supportingText = card.error?.let { { Text(stringResource(it)) } },
        isError = card.error != null,
        enabled = !card.isChecking,
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
        modifier = Modifier.fillMaxWidth(),
    )
    ShroudButton(
        text = stringResource(R.string.publish_connect_action),
        onClick = contract::onConnect,
        isLoading = card.isChecking,
    )
}

@Composable
internal fun Section(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(ShroudSpacing.md),
            verticalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
        ) {
            Text(text = title, style = ShroudTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            content()
        }
    }
}

@Composable
internal fun Body(
    text: String,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
    error: Boolean = false,
    live: Boolean = false,
) {
    Text(
        text = text,
        style = ShroudTheme.typography.bodyMedium,
        color = when {
            error -> ShroudTheme.colors.error
            muted -> ShroudTheme.colors.onSurfaceVariant
            else -> ShroudTheme.colors.onSurface
        },
        modifier = if (live) modifier.semantics { liveRegion = LiveRegionMode.Polite } else modifier,
    )
}

@Composable
internal fun Progress(label: String, progress: Float?) {
    Body(label, live = true)
    if (progress == null) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
internal fun LinkButton(text: String, url: String, contract: PublishContract) {
    ShroudButton(text = text, onClick = { contract.onOpenLink(url) }, style = ShroudButtonStyle.Text)
}

private val previewContract = object : PublishContract {
    override fun onBack() = Unit
    override fun onConnect() = Unit
    override fun onPublish() = Unit
    override fun onCreateApk() = Unit
    override fun onBuildOnPhone() = Unit
    override fun onOpenBuiltApp() = Unit
    override fun onOpenLink(url: String) = Unit
    override fun onDone() = Unit
    override fun onCancelQueued() = Unit
}

private fun sample(
    github: GitHubCard,
    apk: ApkCard,
    repo: String? = "jane/recipe-box",
    phoneApk: PhoneApkCard = PhoneApkCard.Ready,
) = PublishUiState.Loaded(projectName = "Recipe Box", repoFullName = repo, github = github, phoneApk = phoneApk, apk = apk)

@ThemePreviews
@FontScalePreview
@Composable
private fun PublishConnectPreview() {
    ShroudPreview {
        PublishScreen(
            uiState = sample(GitHubCard.Connect(TextFieldState(), isChecking = false, error = null), ApkCard.NeedsGitHub, repo = null),
            contract = previewContract,
        )
    }
}

@ThemePreviews
@Composable
private fun PublishConnectErrorPreview() {
    ShroudPreview {
        PublishScreen(
            uiState = sample(
                GitHubCard.Connect(TextFieldState("github.com/jane/recipes"), isChecking = false, error = R.string.publish_problem_not_installed),
                ApkCard.NeedsGitHub,
                repo = null,
            ),
            contract = previewContract,
        )
    }
}

@ThemePreviews
@FontScalePreview
@Composable
private fun PublishReadyPreview() {
    ShroudPreview { PublishScreen(uiState = sample(GitHubCard.Ready(offline = false), ApkCard.Ready), contract = previewContract) }
}

@ThemePreviews
@FontScalePreview
@Composable
private fun PublishOfflinePreview() {
    ShroudPreview { PublishScreen(uiState = sample(GitHubCard.Ready(offline = true), ApkCard.Ready), contract = previewContract) }
}

@ThemePreviews
@FontScalePreview
@Composable
private fun PublishQueuedPreview() {
    ShroudPreview { PublishScreen(uiState = sample(GitHubCard.Queued, ApkCard.Ready), contract = previewContract) }
}

@ThemePreviews
@Composable
private fun PublishWorkingPreview() {
    ShroudPreview {
        PublishScreen(
            uiState = sample(
                GitHubCard.Working(R.string.publish_step_waiting, 5, 6, checksUrl = "https://github.com"),
                ApkCard.Working(R.string.publish_apk_step_building, runUrl = "https://github.com"),
                phoneApk = PhoneApkCard.Working(R.string.publish_phone_step_platform, done = 40, total = 147),
            ),
            contract = previewContract,
        )
    }
}

@ThemePreviews
@Composable
private fun PublishDonePreview() {
    ShroudPreview {
        PublishScreen(
            uiState = sample(GitHubCard.Published("https://github.com"), ApkCard.Done("https://github.com"), phoneApk = PhoneApkCard.Installed),
            contract = previewContract,
        )
    }
}

@ThemePreviews
@Composable
private fun PublishFailedPreview() {
    ShroudPreview {
        PublishScreen(
            uiState = sample(
                GitHubCard.Failed(R.string.publish_problem_checks_failed, checksUrl = "https://github.com"),
                ApkCard.Failed(R.string.publish_apk_build_failed, runUrl = null),
                phoneApk = PhoneApkCard.Failed(R.string.publish_phone_problem_conflict),
            ),
            contract = previewContract,
        )
    }
}

@ThemePreviews
@Composable
private fun PublishUnavailablePreview() {
    ShroudPreview { PublishScreen(uiState = sample(GitHubCard.Unavailable, ApkCard.Unavailable), contract = previewContract) }
}

@ThemePreviews
@Composable
private fun PublishLoadingPreview() {
    ShroudPreview { PublishScreen(uiState = PublishUiState.Loading, contract = previewContract) }
}
