package com.shroudlabs.hello.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shroudlabs.hello.data.GreetingRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class HomeViewModel(
    greetingRepository: GreetingRepository,
) : ViewModel(), HomeContract {

    val uiState: StateFlow<HomeUiState> = greetingRepository.greeting
        .map<String, HomeUiState> { HomeUiState.Loaded(title = it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState.Loading)
}
