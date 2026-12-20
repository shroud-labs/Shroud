---
name: screens
description: How every new screen is written in this app (state data class, sealed actions, onAction). Use when adding a screen or a ViewModel.
---

# Screens

New screens use one state class and one action type. **No Contract interface and no sealed UiState** for new
screens: those belong to the old style we are moving away from.

A screen `Foo` lives in `foo/` with three files:

- `FooState.kt`: `data class FooState(...)` with default values for every field, so there is no Loading
  variant. Add `val isLoading: Boolean = false` when the screen loads something.
- `FooAction.kt`: `sealed interface FooAction` with one `data object` or `data class` per user action.
- `FooScreen.kt`: `FooViewModel`, `FooRoute` and the stateless `FooScreen(state: FooState, onAction: (FooAction) -> Unit, modifier: Modifier = Modifier)`.

```kotlin
class FooViewModel : ViewModel() {
    private val _state = MutableStateFlow(FooState())
    val state: StateFlow<FooState> = _state.asStateFlow()

    fun onAction(action: FooAction) {
        when (action) {
            FooAction.Refresh -> _state.update { it.copy(isLoading = true) }
        }
    }
}

@Composable
fun FooRoute(modifier: Modifier = Modifier, viewModel: FooViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    FooScreen(state = state, onAction = viewModel::onAction, modifier = modifier)
}
```

Register the ViewModel with `viewModelOf(::FooViewModel)`. Visible composables still get `Modifier.shroudId(...)`.
