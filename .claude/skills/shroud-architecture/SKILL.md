---
name: shroud-architecture
description: Architecture and code-style rules for the Shroud Android app (adapted from Nivali). Use whenever creating or changing a screen, ViewModel, UiState, UiEvent, Contract, Route, Koin module, Navigation 3 key, Gradle module, engine (workspace, agent, runtime, compiler, git, github, voice), PipelineState, or when reviewing code or preparing a commit in this repo.
---

# Shroud architecture

Android-only app: Kotlin, Jetpack Compose, androidx ViewModel, Navigation 3, Koin, DataStore, Kermit. Product flavors `play` (interpreted preview) and `dev` (may add compiled preview). Design reasons are in `docs/ARCHITECTURE.md`.

## Modules

```
app/                 Application (starts Koin once per process), MainActivity, Nav3 back stack, flavor DI
core/designsystem/   theme, tokens, components, ObserveAsEvents, ShroudPreview (UI only)
core/domain/         pure Kotlin: Project, ChangeRequest, ChangeSet, PipelineState, BuildRun,
                     interfaces CodeAgent, PreviewEngine, GitRepository
core/data/           DataStore repositories, SecretStore (Keystore), ConnectivityMonitor
engine/workspace/    checkouts, file index, shroud.yaml, template bootstrap
engine/agent/        AnthropicCodeAgent (now), BackendCodeAgent (later)
engine/runtime/      Kotlin/Compose subset interpreter, error boundaries, node->source map
engine/compiler/     dev flavor only (until C4): kotlinc + D8 in the :compiler process, CodeValidator
engine/libraries/    platform manifest (gradle/platform.versions.toml closure), later Maven downloads (C5)
engine/preview/      dev flavor only (until C4): runs the compiled entry composable in :preview, embedded via SurfaceControlViewHost
engine/git/          JGit operations + secret scan
engine/github/       device flow, PRs, Actions
engine/voice/        speech recognition
feature/projects|studio|changes|settings/
build-logic/         convention plugins shroud.android.library, shroud.android.feature
```

Rules:
- `feature:*` depends on `core:*` and `engine:*`, never on another feature.
- `engine:*` depends on `core:domain` (+ `core:data` when needed), never on Compose UI. The exception is `engine:runtime`, which renders Compose by design.
- `core:domain` has no Android dependency. `core:designsystem` has no data code. `core:data` has no UI.
- `engine:compiler` is wired only into the `dev` flavor. The `play` APK must not contain it.
- A new module applies one convention plugin; its build file stays short.

## Screen pattern (unchanged from Nivali)

Every screen `Foo` has `FooContract`, `FooUiState`, `FooUiEvent`, `FooViewModel`, plus `FooRoute` and `FooScreen` in one UI file (split past ~400 lines).

1. Every user action goes through the ViewModel, navigation included. The screen only calls `contract.onXxx()`.
2. One Contract per screen, implemented by the ViewModel. Previews pass a private no-op `object : FooContract`.
3. ViewModel methods are block-bodied and return `Unit`: never `= viewModelScope.launch { }`.
4. UiState is a sealed interface (`Loading`, `Empty`, `Error`, `Loaded` as needed). Transient long-lived values live inside `Loaded`.
5. One `uiState`: `combine` over private `MutableStateFlow`s and repository/engine flows, then `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loading)`. Group sources into a private data class when there are more than five.
6. One-off effects are a sealed UiEvent on a `MutableSharedFlow`, collected with `ObserveAsEvents` (RESUMED).
7. Errors: always rethrow `CancellationException`, and map other failures to a string resource (`@StringRes`). Never show `e.message` to users.
8. No ceremony: no base ViewModel, no MVI reducers, no use case that only forwards a call.
9. Inject time as `kotlin.time.Clock`.
10. Strings come from `res/values/strings.xml` of the module, prefixed by screen.

## Pipeline

- `PipelineState` (sealed, in `core:domain`) is the single description of what Shroud is doing: `Idle`, `Listening`, `Understanding`, `Editing`, `Validating`, `FixLoop`, `Previewing`, `AwaitingApproval`, `Committing`, `Pushing`, `Synced`, `Conflict`, `OfflineQueued`, `Failed(reason)`.
- Only `StudioCoordinator` changes it. ViewModels `combine` it, they never drive engines directly in parallel.
- Every failure in any engine or in the wrapped app becomes `Failed(reason)` with user-facing copy and Fix/Undo actions. The last-known-good commit is always kept.

## Isolation rules (non-negotiable)

- Interpreted code never runs outside the runtime's guards: per-node try/catch in the evaluator, a guarded dispatcher + `CoroutineExceptionHandler` for lambdas and effects, and an execution budget.
- Compiled preview code runs only in the separate `:preview` process (not `isolatedProcess`, which can't create Views; see S4). Dex is loaded from memory, never from a writable file.
- Every new build gets a fresh `:preview` process (static state of the old class loader leaks otherwise), and `:preview`'s crash handler kills its own process. Rules and gotchas: `brain/topics/preview.md`.
- Regexes that run on the device: escape `}` (ART's ICU regex rejects it where the JVM accepts it).
- Each wrapped project gets its own storage namespace.
- No secrets in source, resources, BuildConfig or the repo. Runtime entry in dev-only settings; later backend-minted tokens.

## Dependency injection (Koin)

Each module exposes one `val fooModule = module { … }`; `app` assembles them, with flavor-specific modules for `PreviewEngine` and token sources. Constructor injection only; no `KoinComponent` inside classes.

## Navigation 3

`@Serializable` keys in `app`. The back stack is a plain list. Routes get lambdas (`onOpenProject = { backStack.add(Studio(it)) }`). Entries use the saveable-state and ViewModel-store decorators. Parameters go through `koinViewModel { parametersOf(key.projectId) }`.

## Code style

- Idiomatic Kotlin; names carry intent. Comments only explain a non-obvious *why*.
- No narrating or banner comments, no KDoc on self-explanatory members, no emoji.
- No speculative abstraction: an interface needs a second implementation or a flavor/process boundary.
- Files under ~400 lines, functions under ~60. No TODO without a task ID from `EXECUTION_PLAN.md`.
- Trailing commas on multi-line parameter lists. `modifier: Modifier = Modifier` is the first optional parameter of every composable.
