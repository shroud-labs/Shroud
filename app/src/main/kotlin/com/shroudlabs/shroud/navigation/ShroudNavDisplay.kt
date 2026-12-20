package com.shroudlabs.shroud.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.feature.projects.ProjectsRoute
import com.shroudlabs.shroud.feature.projects.create.CreateProjectRoute
import com.shroudlabs.shroud.feature.projects.importing.ImportProjectRoute
import com.shroudlabs.shroud.feature.publish.PublishRoute
import com.shroudlabs.shroud.feature.settings.SettingsRoute
import com.shroudlabs.shroud.feature.studio.StudioRoute

@Composable
fun ShroudNavDisplay(modifier: Modifier = Modifier) {
    val backStack = rememberNavBackStack(Projects)
    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<Projects> {
                ProjectsRoute(
                    onCreateApp = { backStack.add(CreateProject) },
                    onImportApp = { backStack.add(ImportProject) },
                    onOpenProject = { backStack.add(Studio(it.value)) },
                    onOpenSettings = { backStack.add(Settings) },
                )
            }
            entry<CreateProject> {
                CreateProjectRoute(
                    onCreated = { backStack.removeLastOrNull() },
                    onClose = { backStack.removeLastOrNull() },
                )
            }
            entry<Studio> { key ->
                StudioRoute(
                    projectId = ProjectId(key.projectId),
                    onClose = { backStack.removeLastOrNull() },
                    onOpenSettings = { backStack.add(Settings) },
                    onOpenPublish = { backStack.add(Publish(key.projectId)) },
                )
            }
            entry<Publish> { key ->
                PublishRoute(projectId = ProjectId(key.projectId), onClose = { backStack.removeLastOrNull() })
            }
            entry<Settings> {
                SettingsRoute(onClose = { backStack.removeLastOrNull() })
            }
            entry<ImportProject> {
                ImportProjectRoute(
                    onAdded = { backStack.removeLastOrNull() },
                    onClose = { backStack.removeLastOrNull() },
                )
            }
        },
    )
}
