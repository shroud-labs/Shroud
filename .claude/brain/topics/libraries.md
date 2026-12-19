# Libraries: platform set (engine:libraries)

Created by C2 (2026-12-19). C5 (downloaded libraries) extends this note.

## The platform

- Source of truth: `gradle/platform.versions.toml`, registered in `settings.gradle.kts` as catalog **`shroudPlatform`** (not `platform`: that name clashes with Gradle's `platform()`). It lists libraries under the coordinates a **wrapped app** declares (CMP `org.jetbrains.compose.*`, `org.jetbrains.androidx.*`, KMP roots like `io.ktor:ktor-client-core`). Every entry must resolve for Android.
- Contents (user decision 2026-12-19): CMP 1.13.0 (runtime, foundation, material3, ui, ui-tooling-preview), material-icons-core 1.7.3, JetBrains lifecycle 2.11.0 (runtime-compose, viewmodel-compose, viewmodel-navigation3), navigation3-ui 1.2.0, Koin 4.2.2 (core, compose, compose-viewmodel), coroutines 1.11.0, serialization-json 1.13.0, kotlinx-datetime 0.8.0, Ktor 3.6.2 (core, okhttp, content-negotiation, logging, serialization-kotlinx-json), activity-compose 1.13.0. **Not included:** Navigation Compose 2.x (user chose Nav3 only; 2.x apps need C5 downloads), koin-compose-viewmodel-navigation.
- CMP ↔ AndroidX: the CMP Android artifacts are empty redirects (24-byte `classes.jar`) to AndroidX: CMP 1.13.0 → Compose 1.13.0 / material3 1.5.0; JetBrains lifecycle 2.11.0 → androidx lifecycle 2.11.0; CMP nav3 1.2.0 → androidx.navigation3 1.2.0; CMP icons 1.7.3 → androidx icons 1.7.6. So depending on them from Shroud adds no duplicate classes.
- kotlinx-datetime: Ktor 3.6.2 pulls 0.6.2 (via `ktor-openapi-schema`) but no Ktor jar references `kotlinx.datetime.Instant`, so 0.8.0 is safe. 0.9.0 was one day old at C2 time.
- The template (`shroud-template-hello`, PR #6) copies `[versions]` and `[libraries]` verbatim into its `libs.versions.toml`, with the same aliases. **Change both together.**

## How the build uses it (build-logic `shroud.android.compiler.toolchain`)

- Adds every `shroudPlatform` library to `devImplementation` (C4: `implementation`). Shroud's own deps may raise versions through conflict resolution; the runtime-resolved version is what ships and what the manifest lists.
- `CopyCompilerToolchain` walks the variant's resolved runtime graph (`resolutionResult.rootComponent` as a task input) from the platform roots. That closure (≈250 modules incl. KMP roots, ~147 jars) is the only set that goes into `toolchain/cp/`. It fails if a platform root is missing from the graph.
- Jars are stripped to `.class`, top-level `META-INF/*.kotlin_module`, `*.kotlin_builtins` and `META-INF/MANIFEST.MF`. **Gotcha:** the serialization compiler plugin reads the runtime version from kotlinx-serialization-core's `MANIFEST.MF`. Without it every `@Serializable` fails with "kotlinx.serialization core version is unknown".
- `android.jar` keeps only `.class` entries: 41 MB → 5.7 MB (the SDK jar is mostly `res/`).
- `toolchain/plugins/`: Compose and kotlinx-serialization compiler plugin jars (their classes are in Shroud's dex through engine:compiler deps; kotlinc gets `-Xplugin=` per jar).
- `toolchain/platform.json`: `{"kotlin": "...", "libraries": ["group:module:version", ...]}`.
- **R8 guard:** the task reads the `-keep class <pkg>.** { *; }` lines of `engine/compiler/consumer-rules.pro` and fails the build if any closure class package isn't covered. A new platform library with a new top-level package needs a keep line there. (AGP 9's variant API has no `proguardFiles`, so the rules can't be generated.)

## engine:libraries

- `PlatformManifest.parse(json)`, `match(group, module, version)` → `Provided(platformVersion)` / `NewerThanPlatform(requested, platformVersion)` / `NotInPlatform`. Kotlin itself is checked through `org.jetbrains.kotlin:kotlin-stdlib`.
- `MavenVersion.compare`: numeric segments plus qualifier ranks (alpha < beta < milestone < rc < snapshot < release < sp).
- `PlatformManifestSource(context).load()` reads the asset (every build has it since C4). Koin `librariesModule` (also binds `CompatibilityChecker`). Consumers: C4 report, C5 resolver.
- **Compatibility check (C4):** `VersionCatalog.parse` (toml as text: `[versions]`, `[libraries]` in `module`/`group+name`/`"g:m:v"` form, multi-line `[bundles]`, `[plugins]`; aliases normalised to accessors, `-`/`_` → `.`). `AppBuildReader.read(root, paths)` scans all `*.gradle(.kts)` minus settings, strips comments, drops test and non-Android source-set blocks (brace-matched), skips test/debug/other-platform configurations and `platform()` BOMs, resolves `libs.*`, `libs.bundles.*`, `"g:m:v"` and CMP `compose.*` accessors (versioned by the `org.jetbrains.compose` plugin). Also: Kotlin version (KMP/android plugin), KSP/kapt, native code (`externalNativeBuild`, `.so`, CMakeLists/Android.mk), `startKoin` in `commonMain`/`androidMain`/`main` `.kt`. `CompatibilityChecker.assess` → `CompatibilityReport(shape, providedLibraries, entryFound, blockers)`; `canRun` = supported + no blockers. Blockers: `NoEntry`, `KoinStartedOutsideApp`, `NewerKotlin`, `NewerLibraries`, `AnnotationProcessing`, `NativeCode`, `NeedsDownload` (module names; C5 resolves these).

## Sizes (2026-12-19)

| | before C2 | after C2 |
|---|---|---|
| Toolchain assets | 74 MB (android.jar 41, cp 32 = all of Shroud's androidx/kotlinx/koin) | 44 MB (android.jar 5.7, cp 37 incl. Ktor/datetime/icons, plugins 1.3) |
| Dev debug APK | 128.6 MB | 111.8 MB (with the new runtime libraries) |
| Dev release APK (R8, unsigned) | not built | 76.9 MB |
| Play debug APK | 36.6 MB | 36.6 MB |

Further shrink idea (not done): ABI-only jars (strip private members and non-inline bodies) for `cp/`.

## Tests

- Host: `:engine:libraries:testDebugUnitTest` (manifest, version order).
- Device: `app/src/androidTest/.../PlatformDeviceTest` (manifest via Koin; sample app in `androidTest/assets/platform-sample`: Ktor + logging + JSON, `expect`/`actual` OkHttp engine, `@Serializable` model + Nav3 keys, Koin `KoinApplication(configuration = koinConfiguration {})` + `viewModelOf` + `koinViewModel`, ViewModel, kotlinx-datetime, material icons). Run: `adb shell am instrument -w -e class com.shroudlabs.shroud.PlatformDeviceTest com.shroudlabs.shroud.test/androidx.test.runner.AndroidJUnitRunner`. Sample cold compile 4.6 s (kotlinc 3.55 s, D8 0.84 s), dex 67 KB.
