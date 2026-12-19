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
                    onCreateApp = { backStack.add(CreateProject()) },
                    onImportApp = { backStack.add(ImportProject) },
                    // P2 adds the Studio key and opens it here.
                    onOpenProject = {},
                    onResumeSetup = { backStack.add(CreateProject(it.value)) },
                )
            }
            entry<CreateProject> { key ->
                CreateProjectRoute(
                    resumeId = key.resumeProjectId?.let(::ProjectId),
                    onCreated = { backStack.removeLastOrNull() },
                    onClose = { backStack.removeLastOrNull() },
                )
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
