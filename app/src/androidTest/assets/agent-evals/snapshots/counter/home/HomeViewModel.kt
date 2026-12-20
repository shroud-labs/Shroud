package com.shroudlabs.hello.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shroudlabs.hello.data.GreetingRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

class HomeViewModel(
    greetingRepository: GreetingRepository,
) : ViewModel(), HomeContract {

    private val count = MutableStateFlow(0)

    val uiState: StateFlow<HomeUiState> = combine(greetingRepository.greeting, count) { title, count ->
        HomeUiState.Loaded(title = title, count = count)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState.Loading)

    override fun onAddOneClick() {
        count.update { it + 1 }
    }
}
