# On-device compiler (engine:compiler)

Created by C1 (2026-12-19). Production version of the S4 pipeline (`topics/compiled-preview.md` has the spike background and ART gotchas).

## Pieces (`com.shroudlabs.shroud.engine.compiler`)

| Class | Process | Job |
|---|---|---|
| `ProjectLayout` | any (pure) | Modules from `settings.gradle.kts` `include(...)`, deps from `project(":x")` and `projects.fooBar` (→ `:foo-bar`), topological order, cycle check. KMP module = `src/commonMain` + `src/androidMain` (`kotlin`/`java` dirs with `.kt`); plain Android library = `src/main`. **Android application modules are skipped** (MainActivity, `R`, `BuildConfig` only exist in a real build). |
| `KotlinCompilation` | `:compiler` | One K2 run per module via `K2JVMCompiler.exec(MessageCollector, …)`. KMP modules compile as fragments: `-Xmulti-platform -Xfragments=common,android -Xfragment-refines=android:common -Xfragment-sources=…` (+ `-Xexpect-actual-classes`). Diagnostics are structured (relative path, line, column); location-less warnings are dropped (ART NIO unmapping noise). |
| `DexBuilder` | `:compiler` | D8, DEBUG mode, minApi 26, `DexIndexed` (multi-dex if needed). |
| `ProjectCompiler` | `:compiler` | Orchestration + cache: `<project>/build/modules/<module>/<key>/{classes,dex,done}`; key = SHA-256 of toolchain stamp, module name, source paths + bytes, dependency keys. A changed module replaces its entry (old dex deleted). Dependents of a failed module are skipped. |
| `ToolchainInstaller` | `:compiler` | Copies `assets/toolchain/` to `noBackupFilesDir/toolchain` once per APK (`lastUpdateTime-versionName` stamp), via a staging dir + rename. |
| `CompilerService` | `:compiler` | Bound service, AIDL `ICompilerService.compile(Bundle, ICompileCallback)` oneway, single 64 MB-stack worker thread, catches Exception/LinkageError/OOM into a `failure` Bundle. |
| `CompilerClient` | main | Binds lazily and stays bound. `linkToDeath` + timeout (3 min, then `killProcess`) → `CompileOutcome.Failed(FailureReason.Unexpected)`. Waits for a live binder after a crash (Android restarts the service). `outputDir(id)` = `<projectDir>/build`. |
| `CompilerValidator` | main | Agent's `CodeValidator` in dev: `workspace.validate` + compile errors only (max 50). Compiler breakage throws `ValidatorUnavailableException` → agent emits `AgentEvent.Failed(reason)`. |

Protocol (`CompileProtocol`): Bundles; dex comes back as **file paths** (binder 1 MB cap; same UID). C3 must read the bytes before the next compile replaces them.

## Toolchain assets (build-logic `shroud.android.compiler.toolchain`)

- Applied by `app`; runs for every variant (flavors removed in C4). Task `copy<Variant>CompilerToolchain` → generated assets `toolchain/{android.jar, plugins/*.jar, cp/*.jar, platform.json}`, plus `packaging.resources.pickFirsts("**/*")` for that variant.
- Since C2 the classpath is the resolved closure of the platform catalog only, stripped; details, sizes and the R8 keep guard in `topics/libraries.md`.
- Since C5 `CompileProtocol.Request.libraries` adds downloaded jars (classpath + module cache key); each is dexed once next to the jar and returned as a `library:` module before the app modules (`topics/libraries.md`, "Downloaded libraries").
- **Gotcha:** AGP's `android-classes-jar` transform on the runtime classpath strips `META-INF/*.kotlin_module`, so kotlinc can't resolve top-level functions (`Column`, `dp`, `viewModelOf`: "Unresolved reference") while classes still resolve. The task takes raw `aar`/`jar` artifacts (lenient views) and extracts `classes.jar` itself.
- Engine R8 keeps live in `engine/compiler/consumer-rules.pro` (S4 set + one line per platform package; the toolchain task fails when a platform package is missing). Dev R8 release builds since C2 (static check only: platform classes present by name).

- Since P6: `CompilerThread` (one 64 MB-stack thread) is shared by `CompilerService` and engine:apk's `ApkBuildService`; `ToolchainInstaller` also sets kotlinc's system properties and extracts `android-res.jar` + `aar/`; `KotlinCompilation`, `DexBuilder` (+ `merge`), `ToolchainInstaller` are public; `ModuleOutput.classesDir`. APK build: `topics/apk.md`.

## Out of memory (R1)

- kotlinc catches its own `OutOfMemoryError` and reports it as an EXCEPTION message; `KotlinCompilation` rethrows it so it never reaches the agent as a code error.
- Near the limit kotlinc thrashes in GC for minutes instead of throwing. `MemoryWatchdog` (in `CompilerService.compile`) replies "out of memory" when the heap stays ≥ 90 % of `maxMemory` for 10 s, then kills the process after 2 s if the client hasn't.
- OOM failures carry `restart = true`; `CompilerClient` kills the `:compiler` pid after reading the reply, and Android restarts the bound service (~1 s back-off). Compiler OOM in Studio → "Something went wrong" (Fix + Go back) after ~11 s on the emulator.
- Not yet in `ApkBuildService` (it catches OOM but neither watches the heap nor restarts).

## Process rules

- `ShroudApplication` starts Koin only in the main process (`getProcessName()` on 28+, `ActivityManager` before). `:compiler` must never use Koin, secrets or network.
- `largeHeap="true"` comes from engine:compiler's manifest (app-wide, dev only).

## Measurements (emulator Pixel_10_Pro API 37, debug build, template = 1 module, 12 files)

| | ms |
|---|---|
| Toolchain extraction, first run after install | 318–498 |
| Toolchain check, later process starts | 7–9 |
| Cold compile in a fresh process: kotlinc / D8 / total | 2 540–2 830 / 630–720 / 3 200–3 800 |
| Warm (same process, one file edited): kotlinc / D8 / total | 1 225–1 460 / 290–360 / 1 500–1 820 |
| Unchanged project (cache hit) | 1–6 |
| Type error compile | 880–915 |
| Dex size of the template | 43 KB |
| Debug APK | 124 MB (before C4: play debug 37 MB) |

## Tests

- Host JVM (`:engine:compiler:testDebugUnitTest`, JDK 21 ok): layout parsing, real kotlinc + D8 on a two-module expect/actual fixture against the SDK `android.jar` (`local.properties` `sdk.dir`), cache reuse, type error location, missing `actual`.
- Device (`app/src/androidTest/.../CompilerDeviceTest`, uses the app's Koin graph, needs network):
  ```
  ./gradlew :app:installDebug :app:installDebugAndroidTest
  adb shell "run-as com.shroudlabs.shroud sh -c 'mkdir -p files && cat > files/anthropic_key'" < ~/.config/shroud/anthropic_key   # only for the agent test
  adb shell am instrument -w -e class com.shroudlabs.shroud.CompilerDeviceTest com.shroudlabs.shroud.test/androidx.test.runner.AndroidJUnitRunner
  ```
  The agent test restores any previous key in the app's SecretStore afterwards.

## Known limits / follow-ups

- K2 puts an initializer type mismatch on the `=` column, not the value.
- Cancelling the client coroutine doesn't stop the compile in the service; the next request waits behind it (C3/P2 if it matters).
- The client never unbinds; `:compiler` (~200 MB) stays alive while Shroud runs. P2: unbind when Studio closes.
- Intermediate source sets (`jvmAndAndroidMain` etc.), `src/androidMain/java` Java files, KSP/kapt: not compiled (C5 report).
- No physical-device timings yet.
