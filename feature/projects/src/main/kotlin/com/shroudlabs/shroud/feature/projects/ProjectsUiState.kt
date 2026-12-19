package com.shroudlabs.shroud.feature.projects

sealed interface ProjectsUiState {
    data object Loading : ProjectsUiState
    data object Empty : ProjectsUiState
}
