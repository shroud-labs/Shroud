package com.shroudlabs.shroud.feature.projects

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.domain.ProjectId
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ProjectsViewModel(
    private val projects: ProjectRepository,
) : ViewModel(), ProjectsContract {
    private val _events = MutableSharedFlow<ProjectsUiEvent>()
    val events: SharedFlow<ProjectsUiEvent> = _events.asSharedFlow()

    val uiState: StateFlow<ProjectsUiState> = projects.projects
        .map { list ->
            if (list.isEmpty()) {
                ProjectsUiState.Empty
            } else {
                ProjectsUiState.Loaded(
                    list.map {
                        ProjectItem(
                            id = it.id,
                            name = it.name,
                            repoFullName = it.repo?.fullName,
                            origin = it.origin,
                        )
                    },
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProjectsUiState.Loading)

    init {
        viewModelScope.launch { projects.deleteUnsavedFolders() }
    }

    override fun onCreateApp() {
        viewModelScope.launch { _events.emit(ProjectsUiEvent.CreateApp) }
    }

    override fun onImportApp() {
        viewModelScope.launch { _events.emit(ProjectsUiEvent.ImportApp) }
    }

    override fun onOpenSettings() {
        viewModelScope.launch { _events.emit(ProjectsUiEvent.OpenSettings) }
    }

    override fun onOpenProject(id: ProjectId) {
        viewModelScope.launch { _events.emit(ProjectsUiEvent.OpenProject(id)) }
    }
}
