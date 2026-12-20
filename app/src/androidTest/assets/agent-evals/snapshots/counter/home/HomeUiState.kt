package com.shroudlabs.hello.home

sealed interface HomeUiState {
    data object Loading : HomeUiState

    data class Loaded(val title: String, val count: Int) : HomeUiState
}
