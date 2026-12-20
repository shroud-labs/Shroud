package com.shroudlabs.shroud.feature.projects

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.apk.ShroudUpdater
import com.shroudlabs.shroud.engine.apk.UpdateState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ProjectsViewModel(
    private val projects: ProjectRepository,
    private val updater: ShroudUpdater,
) : ViewModel(), ProjectsContract {
    private val _events = MutableSharedFlow<ProjectsUiEvent>()
    val events: SharedFlow<ProjectsUiEvent> = _events.asSharedFlow()

    val uiState: StateFlow<ProjectsUiState> = combine(projects.projects, updater.state) { list, update ->
        val updateVersion = (update as? UpdateState.Available)?.version
        if (list.isEmpty()) {
            ProjectsUiState.Empty(updateVersion)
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
                updateVersion,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProjectsUiState.Loading)

    init {
        viewModelScope.launch { projects.deleteUnsavedFolders() }
        updater.checkOnStart()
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
