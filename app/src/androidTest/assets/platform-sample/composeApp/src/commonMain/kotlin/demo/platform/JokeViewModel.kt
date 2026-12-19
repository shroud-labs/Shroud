package demo.platform

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

sealed interface JokeUiState {
    data object Loading : JokeUiState
    data class Loaded(val joke: Joke, val fetchedAt: LocalDateTime) : JokeUiState
    data object Error : JokeUiState
}

class JokeViewModel(private val api: JokeApi) : ViewModel() {
    private val _state = MutableStateFlow<JokeUiState>(JokeUiState.Loading)
    val state: StateFlow<JokeUiState> = _state.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            _state.value = try {
                JokeUiState.Loaded(api.random(), Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("JokeViewModel: request failed: $e")
                JokeUiState.Error
            }
        }
    }
}
