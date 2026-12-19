package com.shroudlabs.shroud.feature.projects

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shroudlabs.shroud.core.designsystem.component.EmptyState
import com.shroudlabs.shroud.core.designsystem.component.LoadingState
import com.shroudlabs.shroud.core.designsystem.component.ShroudTopBar
import com.shroudlabs.shroud.core.designsystem.preview.FontScalePreview
import com.shroudlabs.shroud.core.designsystem.preview.ShroudPreview
import com.shroudlabs.shroud.core.designsystem.preview.ThemePreviews
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun ProjectsRoute(
    modifier: Modifier = Modifier,
    viewModel: ProjectsViewModel = koinViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ProjectsScreen(uiState = uiState, modifier = modifier)
}

@Composable
fun ProjectsScreen(
    uiState: ProjectsUiState,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = { ShroudTopBar(title = stringResource(R.string.projects_title)) },
    ) { innerPadding ->
        val contentModifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .consumeWindowInsets(innerPadding)
        when (uiState) {
            ProjectsUiState.Loading -> LoadingState(
                label = stringResource(R.string.projects_loading),
                modifier = contentModifier,
            )
            ProjectsUiState.Empty -> EmptyState(
                title = stringResource(R.string.projects_empty_title),
                body = stringResource(R.string.projects_empty_body),
                modifier = contentModifier,
            )
        }
    }
}

@ThemePreviews
@Composable
private fun ProjectsScreenLoadingPreview() {
    ShroudPreview { ProjectsScreen(uiState = ProjectsUiState.Loading) }
}

@ThemePreviews
@FontScalePreview
@Composable
private fun ProjectsScreenEmptyPreview() {
    ShroudPreview { ProjectsScreen(uiState = ProjectsUiState.Empty) }
}
