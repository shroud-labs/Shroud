package com.shroudlabs.shroud.feature.projects

import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.ProjectOrigin

sealed interface ProjectsUiState {
    data object Loading : ProjectsUiState
    data object Empty : ProjectsUiState
    data class Loaded(val projects: List<ProjectItem>) : ProjectsUiState
}

data class ProjectItem(
    val id: ProjectId,
    val name: String,
    /** Null while the app is only on this phone. */
    val repoFullName: String?,
    val origin: ProjectOrigin,
)

interface ProjectsContract {
    fun onCreateApp()
    fun onImportApp()
    fun onOpenProject(id: ProjectId)
    fun onOpenSettings()
}

sealed interface ProjectsUiEvent {
    data object CreateApp : ProjectsUiEvent
    data object ImportApp : ProjectsUiEvent
    data class OpenProject(val id: ProjectId) : ProjectsUiEvent
    data object OpenSettings : ProjectsUiEvent
}
