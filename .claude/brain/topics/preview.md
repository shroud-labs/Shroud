# Embedded preview (engine:preview)

Created by C3 (2026-12-19). Runs the wrapped app's entry composable, compiled in `:compiler`, in the `:preview` process and embeds it in Shroud. Background and ART gotchas from the spike: `topics/compiled-preview.md`. Compiler side: `topics/compiler.md`.

## Pieces (`com.shroudlabs.shroud.engine.preview`)

| Class | Process | Job |
|---|---|---|
| `CompiledPreview` | main | Dev `PreviewEngine`. `load(id)`: compile → `EntryFinder` → stage dex → render. `restart()`, `attach/detach(SurfaceView)`, `setSelectMode`, `hitTest(x, y)`, `describe()`, `status: StateFlow<PreviewStatus>`, `selections`, `runtimeFailures`. All state on the main thread. |
| `PreviewService` | `:preview` | Bound service (AIDL `IPreviewService` / oneway `IPreviewCallback`). Reads dex bytes → `InMemoryDexClassLoader` (parent = Shroud's loader) → `ComposeView` in a `SelectFrame` → `SurfaceControlViewHost`. Own uncaught handler. Never Koin, secrets or Shroud networking. |
| `EntryFinder` (engine:workspace since C4) | any (pure) | `entry:` in `shroud.yaml` (v2 `file` + `function`, or one fully qualified name), else the `setContent { X() }` call in any `.kt` file (MainActivity may live in `androidMain`). `X` must be a parameterless top-level `fun` in `commonMain`/`androidMain`; class = file facade (`App.kt` → `AppKt`, `@file:JvmName` honoured). The v1 indented `preview: entry:` (interpreter) is ignored. |
| `DexSnapshots` | main | `<projectDir>/preview/{staged,good}/NNN.dex + entry.txt`. Copies so a later compile can't delete what runs. |
| `ProjectContext` | `:preview` | Per-project `Context`: files/cache/no_backup/databases under `<projectDir>/appdata`, SharedPreferences prefixed `project_<id>_`, `applicationContext` = itself. Not a security boundary. |
| `PreviewOwner` | `:preview` | Lifecycle (RESUMED), SavedState, ViewModelStore, OnBackPressedDispatcher and NavigationEventDispatcher owners (Nav3 needs the last one). |
| `SemanticsProbe` | `:preview` | Walks the unmerged semantics tree (`RootForTest.semanticsOwner`). shroudId = config entry whose key **name** is `ShroudId` (the key object lives in the app's code). Hit test: deepest node under the point, later children first, nearest ancestor with an ID wins. |

Koin: `previewModule` binds `PreviewEngine`. Debug-only host: `app/src/debug/.../lab/PreviewLabActivity` (not exported) until Studio (P2).

## Lifecycle rules (learned the hard way)

- **One `:preview` process per build.** Rendering a new build in the same process leaks static state from the old class loader: the app's Koin global context kept the old module, and `HomeViewModel cannot be cast to HomeViewModel`. Before each render after the first, `CompiledPreview` kills the process, waits for its binder death, and binds again. Cost is about 0.35–0.65 s from bind to connected on the emulator.
- **Rebind after every death** (unbind + `bindService`) instead of relying on Android to restart the service: Android backs off restarts of a service that keeps crashing.
- **Crash handler doesn't chain to Android's default.** `KillApplicationHandler` reports to the system and blocked `:preview`'s main thread for seconds, so the heartbeat saw a hang instead of a crash. Now: log, oneway `onCrash`, `killProcess`, `exit(10)`. Shroud treats `onCrash` as the crash right away (stops, reports, kills the process if it lingers 0.9 s); binder death without a report = "The app stopped".
- **Compose swallows nothing:** a throw in composition arrives as `ComposeInternal: Error was captured in composition` followed by FATAL on main, so the uncaught handler covers composition, `onClick` and `LaunchedEffect` throws alike.
- **Hang:** Shroud pings every 1 s (oneway; `:preview` answers from its main thread). No pong for 5 s → `PreviewHung`, `killProcess`. No first frame within 30 s of the render call → hung too (since P2 the render completes on the first frame, and the heartbeat starts only then).
- **Last good build** = drew its first frame and stayed `Running` 2 s. A build that only crashes on a tap therefore does become "good" (it starts fine); `restart()` runs it again. A build that crashes while starting never does, so restart falls back to the previous one.
- **SurfaceView:** keep one view for the screen's lifetime and hide it with `INVISIBLE` (e.g. under the crash card; `setZOrderOnTop(true)` draws it above the host). A SurfaceView that Compose removed and re-added after a crash was attached, laid out and visible but **never got `surfaceCreated`** on API 37 (cause not found). Toggling visibility on the same view works.
- `setSelectMode` is oneway; the engine re-applies it after each render. In select mode `SelectFrame` swallows touches and reports `ACTION_UP` via `onSelected`.
- **ART regex:** ICU needs `\}`; `}` unescaped compiles on the JVM and throws `PatternSyntaxException` on the device (crashed `EntryFinder.<clinit>` in Shroud's process). Escape braces in every regex that runs on Android.

- **Load replaces the running build (R1):** while `load()` compiles, the outgoing build's heartbeat is paused and its crash reports are dropped (restored if the load ends before the new build starts). Under memory pressure from a big compile the old process missed heartbeats and failed the change as "stopped responding".
- **Only one render waits at a time (R1):** a render replaced by a newer one (Studio open: surface callback and load both render) completes as `Superseded` and returns the newer render's outcome. Before, the orphaned 30 s render timeout later killed the *current* process as hung.

- A new `SurfaceView` passed to `attach` while a build is loaded sets `renderOnSurface`, so the next first `surfaceChanged` renders that build again in a fresh process (its in-memory state is lost). The same view attached twice is a no-op (R3).

## Template contract (template PR #7, stacked on #6)

- `App()` starts Koin itself: `KoinApplication(configuration = koinConfiguration { modules(appModule) })`. No `Application` class. Imported apps that start Koin in `Application.onCreate` will crash embedded with "KoinApplication has not been started" (C4 report: detect `startKoin` outside composables).
- `Modifier.shroudId(id) = semantics { this[ShroudIdKey] = id }`, key name `"ShroudId"`.

## Measurements (emulator Pixel_10_Pro API 37, dev debug)

| | |
|---|---|
| Template + counter, Lab opened → Running (cold compiler process) | 8.2 s |
| Same, warm compiler | 3.0–3.2 s (compile ~2.3 s) |
| Bind → `:preview` connected (fresh process) | 0.35–0.65 s |
| Crash → reported in Shroud | ~0.25 s |
| Hang → reported | 5 s (timeout) |
| Platform sample (Koin + Nav3 + Ktor + VM) compile, cold | 8.7 s |

## Tests

- Host: `:engine:preview:testDebugUnitTest` (DexSnapshots), `:engine:workspace:testDebugUnitTest` (EntryFinder).
- Device: `app/src/androidTestDev/.../PreviewDeviceTest` (fixture `assets/preview-template` = template PR #7 + counter; `platform-sample` now has `androidMain/MainActivity.kt`). Screenshots go to `/sdcard/Download/c3-*.png`.
  ```
  ./gradlew :app:installDebug :app:installDebugAndroidTest
  adb shell am instrument -w -e class com.shroudlabs.shroud.PreviewDeviceTest com.shroudlabs.shroud.test/androidx.test.runner.AndroidJUnitRunner
  ```
- The platform sample's joke API returned HTTP 503 HTML on 2026-12-19; the sample then shows "Something went wrong" (not a preview bug; the fixture prints the exception).

## Follow-ups

- Done in P2: Studio hosts the SurfaceView, crash card with Fix/Go back, selection outline drawn in `SelectFrame`, `close()` kills and unbinds `:preview`, `snapshot(maxWidth)` JPEG for before/after, and **`load()` completes on the first frame** (heartbeat starts there; render timeout 30 s). Still open: forward the system back gesture to `:preview` (`PreviewOwner` dispatchers exist, nothing sends to them), pass Studio's insets.
- P2/agent: `describe()` (texts, shroudIds, bounds) can give the agent a description of the screen.
- Window insets inside the embedded view are zero (no `safeDrawing` padding reaches the app); decide in P2 whether to pass Studio's insets.
- Done in C4: `PreviewEngine` no longer extends `CodeValidator`, minSdk 30 app-wide, compatibility report checks the entry and Koin started outside composables.
- Done in C6: resources and library providers in `:preview` (`AppResources`, see `topics/resources.md`).
- Not verified: physical device, R8 release build running the preview, multi-window / rotation (relayout via `surfaceChanged` → `resize`).
