package com.shroudlabs.shroud.feature.projects.importing

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shroudlabs.shroud.core.designsystem.component.LoadingState
import com.shroudlabs.shroud.core.designsystem.component.ShroudButton
import com.shroudlabs.shroud.core.designsystem.component.ShroudButtonStyle
import com.shroudlabs.shroud.core.designsystem.component.ShroudTopBar
import com.shroudlabs.shroud.core.designsystem.component.StatusPill
import com.shroudlabs.shroud.core.designsystem.component.StatusTone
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

@Composable
fun ImportProjectRoute(
    onAdded: (ProjectId) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ImportProjectViewModel = koinViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            is ImportProjectUiEvent.Added -> onAdded(event.id)
            ImportProjectUiEvent.Close -> onClose()
        }
    }
    ImportProjectScreen(uiState = uiState, contract = viewModel, modifier = modifier)
}

@Composable
fun ImportProjectScreen(
    uiState: ImportProjectUiState,
    contract: ImportProjectContract,
    modifier: Modifier = Modifier,
) {
    // Back from the report throws the download away; while working, it waits for the step to end.
    BackHandler(onBack = contract::onBack)
    Scaffold(
        modifier = modifier,
        topBar = {
            ShroudTopBar(
                title = stringResource(R.string.import_title),
                back = TopBarBack(stringResource(R.string.create_back), contract::onBack)
                    .takeIf { uiState !is ImportProjectUiState.Working },
            )
        },
    ) { innerPadding ->
        val contentModifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .consumeWindowInsets(innerPadding)
        when (uiState) {
            is ImportProjectUiState.Form -> LinkForm(uiState, contract, contentModifier)
            is ImportProjectUiState.Working -> LoadingState(label = stringResource(uiState.stepLabel), modifier = contentModifier)
            is ImportProjectUiState.Report -> ReportView(uiState, contract, contentModifier)
        }
    }
}

@Composable
private fun LinkForm(
    state: ImportProjectUiState.Form,
    contract: ImportProjectContract,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(ShroudSpacing.md),
        verticalArrangement = Arrangement.spacedBy(ShroudSpacing.md),
    ) {
        Text(text = stringResource(R.string.import_intro), style = ShroudTheme.typography.bodyLarge)
        OutlinedTextField(
            state = state.link,
            label = { Text(stringResource(R.string.import_link_label)) },
            placeholder = { Text(stringResource(R.string.import_link_placeholder)) },
            supportingText = state.error?.let { { Text(stringResource(it)) } },
            isError = state.error != null,
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Go,
            ),
            onKeyboardAction = { contract.onCheck() },
            modifier = Modifier.fillMaxWidth(),
        )
        if (!state.isOnline) {
            Text(
                text = stringResource(R.string.import_offline_note),
                style = ShroudTheme.typography.bodyMedium,
                color = ShroudTheme.colors.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        ShroudButton(
            text = stringResource(R.string.import_submit),
            onClick = contract::onCheck,
            enabled = state.isOnline && state.canCheck,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ReportView(
    state: ImportProjectUiState.Report,
    contract: ImportProjectContract,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(ShroudSpacing.md),
        verticalArrangement = Arrangement.spacedBy(ShroudSpacing.md),
    ) {
        Text(
            text = state.repoFullName,
            style = ShroudTheme.typography.bodyMedium,
            color = ShroudTheme.colors.onSurfaceVariant,
        )
        Text(
            text = stringResource(
                when {
                    !state.isSupported -> R.string.import_report_unsupported
                    state.canRun -> R.string.import_report_can_run
                    else -> R.string.import_report_blocked
                },
            ),
            style = ShroudTheme.typography.headlineSmall,
            modifier = Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
        )
        if (!state.isSupported) {
            Text(text = stringResource(R.string.import_report_unsupported_body), style = ShroudTheme.typography.bodyLarge)
        }
        state.problems.forEach { problem ->
            Text(
                text = stringResource(problem.text, *problem.args.toTypedArray()),
                style = ShroudTheme.typography.bodyLarge,
            )
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            state.checks.forEachIndexed { index, check ->
                if (index > 0) HorizontalDivider()
                CheckRow(check)
            }
        }
        if (state.isSupported) {
            ShroudButton(
                text = stringResource(R.string.import_add),
                onClick = contract::onAdd,
                modifier = Modifier.fillMaxWidth(),
            )
            ShroudButton(
                text = stringResource(R.string.import_cancel),
                onClick = contract::onBack,
                style = ShroudButtonStyle.Text,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            ShroudButton(
                text = stringResource(R.string.import_close),
                onClick = contract::onBack,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun CheckRow(
    check: ReportCheck,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ShroudSpacing.md, vertical = ShroudSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
    ) {
        Text(text = stringResource(check.label), style = ShroudTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        StatusPill(
            label = stringResource(if (check.passed) R.string.import_check_yes else R.string.import_check_no),
            tone = if (check.passed) StatusTone.Success else StatusTone.Neutral,
        )
    }
}

private val previewContract = object : ImportProjectContract {
    override fun onCheck() = Unit
    override fun onAdd() = Unit
    override fun onBack() = Unit
}

private val sampleReport = ImportProjectUiState.Report(
    repoFullName = "someone/kmp-weather",
    isSupported = true,
    canRun = true,
    checks = listOf(
        ReportCheck(R.string.import_check_kmp, true),
        ReportCheck(R.string.import_check_compose, true),
        ReportCheck(R.string.import_check_android, true),
        ReportCheck(R.string.import_check_ios, true),
        ReportCheck(R.string.import_check_entry, true),
        ReportCheck(R.string.import_check_libraries, true),
    ),
    problems = emptyList(),
)

@ThemePreviews
@Composable
private fun ImportFormPreview() {
    ShroudPreview {
        ImportProjectScreen(
            uiState = ImportProjectUiState.Form(
                TextFieldState("github.com/someone/app"),
                R.string.import_error_not_found,
                isOnline = true,
                canCheck = true,
            ),
            contract = previewContract,
        )
    }
}

@ThemePreviews
@FontScalePreview
@Composable
private fun ImportReportPreview() {
    ShroudPreview { ImportProjectScreen(uiState = sampleReport, contract = previewContract) }
}

@ThemePreviews
@FontScalePreview
@Composable
private fun ImportBlockedPreview() {
    ShroudPreview {
        ImportProjectScreen(
            uiState = sampleReport.copy(
                canRun = false,
                checks = sampleReport.checks.map { if (it.label == R.string.import_check_libraries) it.copy(passed = false) else it },
                problems = listOf(
                    ReportProblem(R.string.import_problem_koin),
                    ReportProblem(R.string.import_problem_libraries_not_found, listOf("leaflet-compose")),
                ),
            ),
            contract = previewContract,
        )
    }
}

@ThemePreviews
@Composable
private fun ImportUnsupportedPreview() {
    ShroudPreview {
        ImportProjectScreen(
            uiState = sampleReport.copy(
                isSupported = false,
                canRun = false,
                checks = sampleReport.checks.map { it.copy(passed = false) },
            ),
            contract = previewContract,
        )
    }
}
