package com.shroudlabs.shroud.lab

import android.os.Bundle
import android.view.SurfaceView
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shroudlabs.shroud.R
import com.shroudlabs.shroud.core.designsystem.component.LoadingState
import com.shroudlabs.shroud.core.designsystem.component.ShroudButton
import com.shroudlabs.shroud.core.designsystem.component.ShroudButtonStyle
import com.shroudlabs.shroud.core.designsystem.theme.ShroudSpacing
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.preview.PreviewStatus
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** Dev-only, not exported. Started by `PreviewDeviceTest` with [EXTRA_PROJECT_ID]. */
class PreviewLabActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val projectId = ProjectId(requireNotNull(intent.getStringExtra(EXTRA_PROJECT_ID)))
        setContent {
            ShroudTheme {
                PreviewLabRoute(projectId)
            }
        }
    }

    companion object {
        const val EXTRA_PROJECT_ID = "projectId"
    }
}

@Composable
private fun PreviewLabRoute(
    projectId: ProjectId,
    modifier: Modifier = Modifier,
    viewModel: PreviewLabViewModel = koinViewModel { parametersOf(projectId) },
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    PreviewLabScreen(uiState = uiState, contract = viewModel, modifier = modifier)
}

@Composable
private fun PreviewLabScreen(
    uiState: PreviewLabUiState,
    contract: PreviewLabContract,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .semantics { testTagsAsResourceId = true },
    ) {
        when (uiState) {
            PreviewLabUiState.Loading -> LoadingState(label = stringResource(R.string.lab_loading))
            is PreviewLabUiState.Loaded -> LoadedLab(uiState, contract)
        }
    }
}

@Composable
private fun ColumnScope.LoadedLab(state: PreviewLabUiState.Loaded, contract: PreviewLabContract) {
    Column(Modifier.padding(ShroudSpacing.md), verticalArrangement = Arrangement.spacedBy(ShroudSpacing.sm)) {
        Row(horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
            ShroudButton(
                text = stringResource(R.string.lab_run),
                onClick = contract::onRun,
                isLoading = state.compiling,
                modifier = Modifier.testTag("lab_run"),
            )
            ShroudButton(
                text = stringResource(R.string.lab_restart),
                onClick = contract::onRestart,
                style = ShroudButtonStyle.Secondary,
                modifier = Modifier.testTag("lab_restart"),
            )
            Switch(
                checked = state.selecting,
                onCheckedChange = contract::onSelectModeChange,
                modifier = Modifier.testTag("lab_select"),
            )
            Text(stringResource(R.string.lab_select), style = ShroudTheme.typography.bodyMedium)
        }
        Text(statusText(state.status), modifier = Modifier.testTag("lab_status"), style = ShroudTheme.typography.bodyMedium)
        // Always shown, so the surface below doesn't move when the first selection arrives.
        Text(stringResource(R.string.lab_selected, state.selection ?: "-"), modifier = Modifier.testTag("lab_selection"))
        state.problem?.let { Text(it, modifier = Modifier.testTag("lab_problem"), color = ShroudTheme.colors.error) }
    }
    Box(Modifier.fillMaxWidth().weight(1f)) {
        val crash = state.crash
        // The embedded surface draws above the host window, so it is hidden while the card shows.
        AndroidView(
            factory = { context -> SurfaceView(context).also(contract::onSurfaceCreated) },
            update = { it.visibility = if (crash == null) View.VISIBLE else View.INVISIBLE },
            onRelease = contract::onSurfaceReleased,
            modifier = Modifier.fillMaxSize().testTag("lab_surface"),
        )
        if (crash != null) {
            Text(crash, modifier = Modifier.padding(ShroudSpacing.md).testTag("lab_crash"), color = ShroudTheme.colors.error)
        }
    }
}

@Composable
private fun statusText(status: PreviewStatus): String = when (status) {
    PreviewStatus.Idle -> stringResource(R.string.lab_status_idle)
    PreviewStatus.Starting -> stringResource(R.string.lab_status_starting)
    is PreviewStatus.Running -> stringResource(R.string.lab_status_running, status.pid)
    is PreviewStatus.Stopped -> stringResource(R.string.lab_status_stopped)
}
