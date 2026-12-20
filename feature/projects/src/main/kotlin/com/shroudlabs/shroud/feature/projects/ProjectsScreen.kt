package com.shroudlabs.shroud.feature.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shroudlabs.shroud.core.designsystem.component.EmptyState
import com.shroudlabs.shroud.core.designsystem.component.LoadingState
import com.shroudlabs.shroud.core.designsystem.component.ShroudButton
import com.shroudlabs.shroud.core.designsystem.component.ShroudButtonStyle
import com.shroudlabs.shroud.core.designsystem.component.ShroudIcons
import com.shroudlabs.shroud.core.designsystem.component.ShroudTopBar
import com.shroudlabs.shroud.core.designsystem.preview.FontScalePreview
import com.shroudlabs.shroud.core.designsystem.preview.ShroudPreview
import com.shroudlabs.shroud.core.designsystem.preview.ThemePreviews
import com.shroudlabs.shroud.core.designsystem.theme.ShroudSpacing
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme
import com.shroudlabs.shroud.core.designsystem.util.ObserveAsEvents
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.ProjectOrigin
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun ProjectsRoute(
    onCreateApp: () -> Unit,
    onImportApp: () -> Unit,
    onOpenProject: (ProjectId) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ProjectsViewModel = koinViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            ProjectsUiEvent.CreateApp -> onCreateApp()
            ProjectsUiEvent.ImportApp -> onImportApp()
            is ProjectsUiEvent.OpenProject -> onOpenProject(event.id)
            ProjectsUiEvent.OpenSettings -> onOpenSettings()
        }
    }
    ProjectsScreen(uiState = uiState, contract = viewModel, modifier = modifier)
}

@Composable
fun ProjectsScreen(
    uiState: ProjectsUiState,
    contract: ProjectsContract,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            Column {
                ShroudTopBar(
                    title = stringResource(R.string.projects_title),
                    actions = {
                        IconButton(onClick = contract::onOpenSettings, modifier = Modifier.testTag("projects_settings")) {
                            Icon(imageVector = ShroudIcons.Settings, contentDescription = stringResource(R.string.projects_settings))
                        }
                    },
                )
                uiState.updateVersion()?.let { UpdateBanner(version = it, onClick = contract::onOpenSettings) }
            }
        },
        bottomBar = {
            if (uiState is ProjectsUiState.Loaded) {
                Column {
                    HorizontalDivider()
                    ProjectActions(
                        contract = contract,
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(ShroudSpacing.md),
                    )
                }
            }
        },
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
            is ProjectsUiState.Empty -> Column(modifier = contentModifier.padding(ShroudSpacing.md)) {
                EmptyState(
                    title = stringResource(R.string.projects_empty_title),
                    body = stringResource(R.string.projects_empty_body),
                    modifier = Modifier.weight(1f),
                )
                ProjectActions(contract = contract)
            }
            is ProjectsUiState.Loaded -> LazyColumn(
                modifier = contentModifier,
                contentPadding = PaddingValues(ShroudSpacing.md),
                verticalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
            ) {
                items(uiState.projects, key = { it.id.value }) { item ->
                    ProjectCard(item = item, onClick = { contract.onOpenProject(item.id) })
                }
            }
        }
    }
}

@Composable
private fun UpdateBanner(
    version: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = ShroudTheme.colors.primaryContainer),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ShroudSpacing.md, vertical = ShroudSpacing.xs)
            .testTag("projects_update_banner"),
    ) {
        Row(
            modifier = Modifier.padding(ShroudSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
        ) {
            Text(
                text = stringResource(R.string.projects_update_ready, version),
                style = ShroudTheme.typography.bodyMedium,
                color = ShroudTheme.colors.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.projects_update_action),
                style = ShroudTheme.typography.labelLarge,
                color = ShroudTheme.colors.onPrimaryContainer,
            )
        }
    }
}

private fun ProjectsUiState.updateVersion(): String? = when (this) {
    ProjectsUiState.Loading -> null
    is ProjectsUiState.Empty -> updateVersion
    is ProjectsUiState.Loaded -> updateVersion
}

@Composable
private fun ProjectActions(
    contract: ProjectsContract,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShroudSpacing.sm)) {
        ShroudButton(
            text = stringResource(R.string.projects_new_app),
            onClick = contract::onCreateApp,
            modifier = Modifier.fillMaxWidth(),
        )
        ShroudButton(
            text = stringResource(R.string.projects_import_app),
            onClick = contract::onImportApp,
            modifier = Modifier.fillMaxWidth(),
            style = ShroudButtonStyle.Secondary,
        )
    }
}

@Composable
private fun ProjectCard(
    item: ProjectItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(onClick = onClick, modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(ShroudSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ShroudSpacing.xs)) {
                Text(text = item.name, style = ShroudTheme.typography.titleMedium)
                Text(
                    text = item.repoFullName ?: stringResource(R.string.projects_only_on_phone),
                    style = ShroudTheme.typography.bodyMedium,
                    color = ShroudTheme.colors.onSurfaceVariant,
                )
                Text(
                    text = stringResource(
                        when (item.origin) {
                            ProjectOrigin.Template -> R.string.projects_origin_template
                            ProjectOrigin.Imported -> R.string.projects_origin_imported
                        },
                    ),
                    style = ShroudTheme.typography.bodySmall,
                    color = ShroudTheme.colors.onSurfaceVariant,
                )
            }
        }
    }
}

private val previewContract = object : ProjectsContract {
    override fun onCreateApp() = Unit
    override fun onImportApp() = Unit
    override fun onOpenProject(id: ProjectId) = Unit
    override fun onOpenSettings() = Unit
}

private val sampleProjects = listOf(
    ProjectItem(ProjectId("a"), "Recipe Box", "jane/recipe-box", ProjectOrigin.Template),
    ProjectItem(ProjectId("b"), "Habit Tracker", null, ProjectOrigin.Template),
    ProjectItem(ProjectId("c"), "kmp-weather", "someone/kmp-weather", ProjectOrigin.Imported),
)

@ThemePreviews
@Composable
private fun ProjectsScreenLoadingPreview() {
    ShroudPreview { ProjectsScreen(uiState = ProjectsUiState.Loading, contract = previewContract) }
}

@ThemePreviews
@FontScalePreview
@Composable
private fun ProjectsScreenEmptyPreview() {
    ShroudPreview { ProjectsScreen(uiState = ProjectsUiState.Empty(), contract = previewContract) }
}

@ThemePreviews
@FontScalePreview
@Composable
private fun ProjectsScreenLoadedPreview() {
    ShroudPreview { ProjectsScreen(uiState = ProjectsUiState.Loaded(sampleProjects, updateVersion = "0.2.0"), contract = previewContract) }
}
