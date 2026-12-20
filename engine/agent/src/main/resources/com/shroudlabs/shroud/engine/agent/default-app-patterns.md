---
name: app-architecture
description: How screens, state, dependency injection and navigation are written in this Compose Multiplatform app (Contract + sealed UiState + UiEvent + ViewModel, one combine + stateIn, Koin constructor injection, Navigation 3). Use when adding or changing a screen, a ViewModel, a repository or navigation.
---

# App architecture

Shared code lives in `commonMain`. Platform source sets hold entry points only.

## Screens

Every screen `Foo` lives in its own package `foo/` with these files:

| File | Holds |
|---|---|
| `FooContract.kt` | `interface FooContract` with one `fun onXxx()` per user action, navigation included |
| `FooUiState.kt` | `sealed interface FooUiState` (`Loading`, `Loaded`, plus `Empty`/`Error` when needed) |
| `FooUiEvent.kt` | `sealed interface FooUiEvent` for one-off effects (navigate, show a message), only when the screen has some |
| `FooViewModel.kt` | `class FooViewModel(...) : ViewModel(), FooContract` |
| `FooScreen.kt` | `FooRoute` (gets the ViewModel, collects state and events) and `FooScreen` (stateless) |
| `FooContent.kt` | the visible UI: takes values and lambdas, never the ViewModel |

Rules:

1. Every user action goes through the contract. `FooContent` receives `onXxx: () -> Unit` lambdas; `FooScreen` passes `contract::onXxx`.
2. The ViewModel exposes one `val uiState: StateFlow<FooUiState>`: `combine` its private `MutableStateFlow`s and repository flows, map to `Loaded`, then `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FooUiState.Loading)`.
3. ViewModel methods are block-bodied and return `Unit` (never `= viewModelScope.launch { }`).
4. One-off effects go through a `MutableSharedFlow<FooUiEvent>` exposed as `val events: SharedFlow<FooUiEvent>`, collected in `FooRoute` with `LaunchedEffect`.
5. Rethrow `CancellationException`. Never show an exception's message to the user: map failures to an `Error` state with friendly text.
6. No base ViewModel, no reducers, no use case that only forwards a call.

```kotlin
class FooViewModel(
    private val repository: FooRepository,
) : ViewModel(), FooContract {
    private val query = MutableStateFlow("")

    val uiState: StateFlow<FooUiState> = combine(repository.items, query) { items, query ->
        FooUiState.Loaded(items = items.filter { query in it.name }, query = query)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FooUiState.Loading)

    override fun onQueryChange(value: String) {
        query.value = value
    }
}

@Composable
fun FooRoute(
    modifier: Modifier = Modifier,
    viewModel: FooViewModel = koinViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    FooScreen(uiState = uiState, contract = viewModel, modifier = modifier)
}
```

## Composables

- `modifier: Modifier = Modifier` is the first optional parameter, applied to the root element.
- Hoist state: content composables are stateless. Short-lived UI state (an expanded menu, a text field being typed) may use `remember { mutableStateOf(...) }`; anything the app needs later goes to the ViewModel.
- Pass immutable data (data classes with `val`s, `List`) and lambdas, never ViewModels or flows.
- Take colors, typography and shapes from `MaterialTheme` (or the app's theme), and reuse the app's shared components.
- Accessibility: a `contentDescription` for meaningful icons and images (`null` for decorative ones), touch targets of at least 48 dp, text sizes from the typography so they scale.

## Data and dependency injection

- Repositories expose `Flow`s and `suspend` functions. Inject time as `kotlin.time.Clock`.
- Koin constructor injection only. Register every new class in the app's Koin module (`singleOf(::FooRepository)`, `viewModelOf(::FooViewModel)`). No `KoinComponent` inside classes.

## Navigation

- With Navigation 3: `@Serializable` keys, the back stack is a plain list, routes get lambdas (`onOpenDetail = { backStack.add(Detail(it)) }`).
- With a simpler shell (tabs held in a ViewModel), add a tab or a state there instead of introducing a navigation library.
