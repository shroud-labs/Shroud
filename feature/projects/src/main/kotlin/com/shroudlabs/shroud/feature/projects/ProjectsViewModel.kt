package com.shroudlabs.shroud.feature.projects

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

// P1 replaces the constant source with the project repository flow and adds the contract.
class ProjectsViewModel : ViewModel() {
    val uiState: StateFlow<ProjectsUiState> = flowOf<ProjectsUiState>(ProjectsUiState.Empty)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProjectsUiState.Loading)
}
