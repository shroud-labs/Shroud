package com.shroudlabs.shroud.feature.projects.create

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.shroudlabs.shroud.feature.projects.R
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun CreateProjectRoute(
    resumeId: ProjectId?,
    onCreated: (ProjectId) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CreateProjectViewModel = koinViewModel { parametersOf(resumeId?.value) },
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            is CreateProjectUiEvent.Created -> onCreated(event.id)
            CreateProjectUiEvent.Close -> onClose()
        }
    }
    CreateProjectScreen(uiState = uiState, contract = viewModel, modifier = modifier)
}

@Composable
fun CreateProjectScreen(
    uiState: CreateProjectUiState,
    contract: CreateProjectContract,
    modifier: Modifier = Modifier,
) {
    // Leaving mid-way would cancel a half-done GitHub step; the screen stays until the step ends.
    BackHandler(onBack = contract::onBack)
    Scaffold(
        modifier = modifier,
        topBar = {
            ShroudTopBar(
                title = stringResource(R.string.create_title),
                back = TopBarBack(stringResource(R.string.create_back), contract::onBack)
                    .takeIf { uiState !is CreateProjectUiState.Working },
            )
        },
    ) { innerPadding ->
        val contentModifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .consumeWindowInsets(innerPadding)
        when (uiState) {
            CreateProjectUiState.Loading -> LoadingState(label = stringResource(R.string.create_loading), modifier = contentModifier)
            is CreateProjectUiState.Form -> CreateForm(uiState, contract, contentModifier)
            is CreateProjectUiState.Working -> WorkingView(uiState, contentModifier)
            is CreateProjectUiState.Failed -> FailedView(uiState, contract, contentModifier)
        }
    }
}

@Composable
private fun CreateForm(
    state: CreateProjectUiState.Form,
    contract: CreateProjectContract,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(ShroudSpacing.md),
        verticalArrangement = Arrangement.spacedBy(ShroudSpacing.md),
    ) {
        Text(text = stringResource(R.string.create_intro), style = ShroudTheme.typography.bodyLarge)
        FormField(
            state = state.appName,
            label = stringResource(R.string.create_app_name_label),
            help = stringResource(R.string.create_app_name_help),
            error = state.appNameError?.let { stringResource(it) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
        )
        FormField(
            state = state.packageName,
            label = stringResource(R.string.create_package_label),
            help = stringResource(R.string.create_package_help),
            error = state.packageNameError?.let { stringResource(it) },
            placeholder = stringResource(R.string.create_package_placeholder),
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Next,
            ),
        )
        FormField(
            state = state.repoName,
            label = stringResource(R.string.create_repo_label),
            help = stringResource(R.string.create_repo_help, state.repoOwner, state.repoName.text.ifEmpty { "…" }),
            error = state.repoNameError?.let { stringResource(it) },
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
            ),
        )
        val note = when {
            state.failureMessage != null -> stringResource(state.failureMessage)
            !state.isOnline -> stringResource(R.string.create_offline_note)
            else -> null
        }
        if (note != null) {
            Text(
                text = note,
                style = ShroudTheme.typography.bodyMedium,
                color = ShroudTheme.colors.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        ShroudButton(
            text = stringResource(R.string.create_submit),
            onClick = contract::onCreate,
            enabled = state.isOnline,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun FormField(
    state: TextFieldState,
    label: String,
    help: String,
    error: String?,
    keyboardOptions: KeyboardOptions,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
) {
    OutlinedTextField(
        state = state,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        supportingText = { Text(error ?: help) },
        isError = error != null,
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = keyboardOptions,
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun WorkingView(
    state: CreateProjectUiState.Working,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(ShroudSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ShroudSpacing.md, Alignment.CenterVertically),
    ) {
        Text(
            text = stringResource(state.stepLabel),
            style = ShroudTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        LinearProgressIndicator(
            progress = { state.stepNumber.toFloat() / state.stepCount },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(R.string.create_step_progress, state.stepNumber, state.stepCount),
            style = ShroudTheme.typography.bodyMedium,
            color = ShroudTheme.colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun FailedView(
    state: CreateProjectUiState.Failed,
    contract: CreateProjectContract,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(ShroudSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ShroudSpacing.md, Alignment.CenterVertically),
    ) {
        Text(
            text = stringResource(R.string.create_failed_title),
            style = ShroudTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(state.message),
            style = ShroudTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        ShroudButton(text = stringResource(R.string.create_retry), onClick = contract::onRetry)
        ShroudButton(
            text = stringResource(R.string.create_back),
            onClick = contract::onBack,
            style = ShroudButtonStyle.Text,
        )
    }
}

private val previewContract = object : CreateProjectContract {
    override fun onCreate() = Unit
    override fun onRetry() = Unit
    override fun onBack() = Unit
}

private val sampleForm = CreateProjectUiState.Form(
    appName = TextFieldState("Recipe Box"),
    packageName = TextFieldState("com.jane.recipes"),
    repoName = TextFieldState("recipe-box"),
    repoOwner = "shroud-labs",
    appNameError = null,
    packageNameError = null,
    repoNameError = null,
    failureMessage = null,
    isOnline = true,
)

@ThemePreviews
@FontScalePreview
@Composable
private fun CreateFormPreview() {
    ShroudPreview { CreateProjectScreen(uiState = sampleForm, contract = previewContract) }
}

@ThemePreviews
@Composable
private fun CreateFormErrorsPreview() {
    ShroudPreview {
        CreateProjectScreen(
            uiState = sampleForm.copy(
                packageName = TextFieldState("Recipes"),
                packageNameError = R.string.create_error_package,
                repoNameError = R.string.create_error_repo_taken,
                isOnline = false,
            ),
            contract = previewContract,
        )
    }
}

@ThemePreviews
@Composable
private fun CreateWorkingPreview() {
    ShroudPreview {
        CreateProjectScreen(
            uiState = CreateProjectUiState.Working(R.string.create_step_uploading, 5, 6),
            contract = previewContract,
        )
    }
}

@ThemePreviews
@Composable
private fun CreateFailedPreview() {
    ShroudPreview {
        CreateProjectScreen(
            uiState = CreateProjectUiState.Failed(R.string.failure_offline),
            contract = previewContract,
        )
    }
}
