# Libraries: platform set (engine:libraries)

Created by C2 (2026-12-19). C5 (downloaded libraries) extends this note.

## The platform

- Source of truth: `gradle/platform.versions.toml`, registered in `settings.gradle.kts` as catalog **`shroudPlatform`** (not `platform`: that name clashes with Gradle's `platform()`). It lists libraries under the coordinates a **wrapped app** declares (CMP `org.jetbrains.compose.*`, `org.jetbrains.androidx.*`, KMP roots like `io.ktor:ktor-client-core`). Every entry must resolve for Android.
- Contents (user decision 2026-12-19): CMP 1.13.0 (runtime, foundation, material3, ui, ui-tooling-preview), material-icons-core 1.7.3, JetBrains lifecycle 2.11.0 (runtime-compose, viewmodel-compose, viewmodel-navigation3), navigation3-ui 1.2.0, Koin 4.2.2 (core, compose, compose-viewmodel), coroutines 1.11.0, serialization-json 1.13.0, kotlinx-datetime 0.8.0, Ktor 3.6.2 (core, okhttp, content-negotiation, logging, serialization-kotlinx-json), activity-compose 1.13.0, DataStore Preferences 1.3.0 (`datastore-preferences` + `-core`, A3; closure adds datastore-core/-okio/-proto/external-protobuf and okio, all under existing keep rules). Shroud's own `androidx-datastore` is the same 1.3.0. **Not included:** Navigation Compose 2.x (user chose Nav3 only; 2.x apps need C5 downloads), koin-compose-viewmodel-navigation.
- CMP ↔ AndroidX: the CMP Android artifacts are empty redirects (24-byte `classes.jar`) to AndroidX: CMP 1.13.0 → Compose 1.13.0 / material3 1.5.0; JetBrains lifecycle 2.11.0 → androidx lifecycle 2.11.0; CMP nav3 1.2.0 → androidx.navigation3 1.2.0; CMP icons 1.7.3 → androidx icons 1.7.6. So depending on them from Shroud adds no duplicate classes.
- kotlinx-datetime: Ktor 3.6.2 pulls 0.6.2 (via `ktor-openapi-schema`) but no Ktor jar references `kotlinx.datetime.Instant`, so 0.8.0 is safe. 0.9.0 was one day old at C2 time.
- The template (`shroud-template-hello`, PR #6) copies `[versions]` and `[libraries]` verbatim into its `libs.versions.toml`, with the same aliases. **Change both together.**

## How the build uses it (build-logic `shroud.android.compiler.toolchain`)

- Adds every `shroudPlatform` library to `devImplementation` (C4: `implementation`). Shroud's own deps may raise versions through conflict resolution; the runtime-resolved version is what ships and what the manifest lists.
- `CopyCompilerToolchain` walks the variant's resolved runtime graph (`resolutionResult.rootComponent` as a task input) from the platform roots. That closure (≈250 modules incl. KMP roots, ~147 jars) is the only set that goes into `toolchain/cp/`. It fails if a platform root is missing from the graph.
- Jars are stripped to `.class`, top-level `META-INF/*.kotlin_module`, `*.kotlin_builtins` and `META-INF/MANIFEST.MF`. **Gotcha:** the serialization compiler plugin reads the runtime version from kotlinx-serialization-core's `MANIFEST.MF`. Without it every `@Serializable` fails with "kotlinx.serialization core version is unknown".
- `android.jar` keeps only `.class` entries: 41 MB → 5.7 MB (the SDK jar is mostly `res/`).
- `toolchain/plugins/`: Compose and kotlinx-serialization compiler plugin jars (their classes are in Shroud's dex through engine:compiler deps; kotlinc gets `-Xplugin=` per jar).
- `toolchain/platform.json`: `{"kotlin": "...", "libraries": ["group:module:version", ...], "catalog": [{"alias": "kotlinx.datetime", "library": "g:m:v"}, ...]}`. `catalog` (A3) is the catalog's own entries as declared (`platformCatalog` task input); Gradle gives aliases in accessor form (dots), so the agent sees `libs.kotlinx.datetime`.
- **Pairing fix (P6):** jars/AARs are paired with their ids by index from one `artifacts` list (`aarPaths`/`jarPaths`); before, the unordered `artifactFiles` set was zipped with ids, so names were shuffled. `cp/` jars also keep `META-INF/services/**` (installed apps need it). Platform AAR resources for the APK build: `topics/apk.md`.
- **R8 guard:** the task reads the `-keep class <pkg>.** { *; }` lines of `engine/compiler/consumer-rules.pro` and fails the build if any closure class package isn't covered. A new platform library with a new top-level package needs a keep line there. (AGP 9's variant API has no `proguardFiles`, so the rules can't be generated.)

## engine:libraries

- `PlatformManifest.parse(json)`, `catalog: List<PlatformLibrary(alias, coordinate, version)>` (A3; feeds the agent's `<platform_libraries>` block through Koin `PlatformManifestSource`), `match(group, module, version)` → `Provided(platformVersion)` / `NewerThanPlatform(requested, platformVersion)` / `NotInPlatform`. Kotlin itself is checked through `org.jetbrains.kotlin:kotlin-stdlib`.
- `MavenVersion.compare`: numeric segments plus qualifier ranks (alpha < beta < milestone < rc < snapshot < release < sp).
- `PlatformManifestSource(context).load()` reads the asset (every build has it since C4). Koin `librariesModule` (also binds `CompatibilityChecker`). Consumers: C4 report, C5 resolver.
- **Compatibility check (C4):** `VersionCatalog.parse` (toml as text: `[versions]`, `[libraries]` in `module`/`group+name`/`"g:m:v"` form, multi-line `[bundles]`, `[plugins]`; aliases normalised to accessors, `-`/`_` → `.`). `AppBuildReader.read(root, paths)` scans all `*.gradle(.kts)` minus settings, strips comments, drops test and non-Android source-set blocks (brace-matched), skips test/debug/other-platform configurations and `platform()` BOMs, resolves `libs.*`, `libs.bundles.*`, `"g:m:v"` and CMP `compose.*` accessors (versioned by the `org.jetbrains.compose` plugin). Also: Kotlin version (KMP/android plugin), KSP/kapt, native code (`externalNativeBuild`, `.so`, CMakeLists/Android.mk), `startKoin` in `commonMain`/`androidMain`/`main` `.kt`. `CompatibilityChecker.assess` → `CompatibilityReport(shape, providedLibraries, entryFound, blockers)`; `canRun` = supported + no blockers. Blockers: `NoEntry`, `KoinStartedOutsideApp`, `NewerKotlin`, `NewerLibraries`, `AnnotationProcessing`, `NativeCode`, `LibrariesNotFound`, `LibrariesDownloadFailed` (module names; C5).

## Downloaded libraries (C5)

- **Flow:** `ProjectLibraries.prepare(projectId, offline = false)` (main process, Koin single; `CompilerClient.compile` and `CompatibilityChecker.check` call it) → `AppBuildReader` roots → if none is `NotInPlatform`: `Ready([])`. Else `LibraryStore`: project list `build/libraries.json` hit (key = sha256 of declared `g:m:v` + platform) → `Ready(jars)` with no I/O beyond stat; otherwise (under a Mutex) `LibraryResolver` → fetch artifacts → AAR extract → write list.
- **Resolver:** `MavenRepository.fetch(MavenFile, offline)` (cached files are final; 404/403 → next repo; other status/IO → `LibraryDownloadException` → `DownloadFailed`). POM first; if it says `published-with-gradle-metadata`, the `.module` decides (`GradleModule.androidNode`: library category, java-runtime/api, androidJvm/jvm, release build type preferred; `available-at` → redirect node with no files). Else `Pom.node` (parent chain ≤10, properties incl. `project.*`, dependencyManagement own → imported BOM → parents; runtime/compile/no scope, no optional, no classifier; packaging pom → no file, aar → `.aar`, else `.jar`; version ranges → lower bound).
- **Problems** (`LibraryProblem`, `library` = `g:m[:v]`): `NotFound`, `NoVersion`, `NoAndroidVariant`, `Unreadable`, `NeedsNewerPlatform` (direct newer, or transitive newer minor/major; a newer patch lets the platform win), `NativeCode` (AAR with `jni/*.so`). The checker maps them to `LibrariesNotFound` / `NewerLibraries` / `NativeCode` blockers; `CompilerClient` turns `Blocked` into `CompileOutcome.Errors` (one diagnostic per problem, no range) and `DownloadFailed` into `Failed(Unexpected("Libraries: …"))`.
- **Dex:** `ProjectCompiler.compile(checkout, out, libraries)` → jars on kotlinc + D8 classpath (paths in the module key), each jar dexed once (`DexBuilder.runJar`, RELEASE mode, min API 26) into `<jar>.dex/d8-<hash>/`, emitted as `ModuleOutput("library:<dir>/<jar>")` before app modules; `CompiledPreview` loads all dex in one in-memory loader (parent-first: Shroud's bundled classes win).
- **Since C6:** `LibrarySetup.Ready.providers` = `<provider>` classes of downloaded AARs (in `libraries.json`, format `libraries-v2`), started in `:preview`; `kotlin-stdlib-jdk7/jdk8/common` match the platform stdlib; `AppBuildReader` reads compose/kotlin versions from `gradle.properties` and inline plugin versions (`topics/resources.md`).
- **Limits:** no library `R`/`res`/manifest (startup initializers, providers don't run); no `ServiceLoader` (no `META-INF/services` in memory); no checksum check (HTTPS only); no cache GC; BOM-managed non-platform roots → `NoVersion`.
- **Numbers (emulator, 2026-12-19):** template + `io.coil-kt.coil3:coil-compose:3.6.3` → 6 jars (coil-compose/-core/coil/core, accompanist-drawablepainter 0.37.3, exifinterface 1.4.2), resolve + download 2.1 s; cold compile 50.5 s (kotlinc 18.6 s, D8 31 s mostly libraries, once); after an edit 9.2 s with library dex cached.

## Sizes (2026-12-19)

| | before C2 | after C2 |
|---|---|---|
| Toolchain assets | 74 MB (android.jar 41, cp 32 = all of Shroud's androidx/kotlinx/koin) | 44 MB (android.jar 5.7, cp 37 incl. Ktor/datetime/icons, plugins 1.3) |
| Dev debug APK | 128.6 MB | 111.8 MB (with the new runtime libraries) |
| Dev release APK (R8, unsigned) | not built | 76.9 MB |
| Play debug APK | 36.6 MB | 36.6 MB |

Further shrink idea (not done): ABI-only jars (strip private members and non-inline bodies) for `cp/`.

## Tests

- Host: `:engine:libraries:testDebugUnitTest` (manifest, version order, checker, resolver + store against `FakeMaven`, a Ktor `MockEngine` repository).
- Device: `app/src/androidTest/.../PlatformDeviceTest` (manifest via Koin; sample app in `androidTest/assets/platform-sample`: Ktor + logging + JSON, `expect`/`actual` OkHttp engine, `@Serializable` model + Nav3 keys, Koin `KoinApplication(configuration = koinConfiguration {})` + `viewModelOf` + `koinViewModel`, ViewModel, kotlinx-datetime, material icons; since A3 DataStore via an expect/actual `rememberDataStorePath` (`LocalContext.current.filesDir`) and `clock.todayIn`). `PreviewDeviceTest#platformSampleRunsEmbedded` checks "Today: <date>", "Starts: 1", then reloads (fresh `:preview`) and expects "Starts: 2" (DataStore persisted in the project's `appdata`). The sample's joke API sometimes shows "Something went wrong" (external site), which the test doesn't check. Run: `adb shell am instrument -w -e class com.shroudlabs.shroud.PlatformDeviceTest com.shroudlabs.shroud.test/androidx.test.runner.AndroidJUnitRunner`. Sample cold compile 4.6 s (kotlinc 3.55 s, D8 0.84 s), dex 67 KB.
- Device: `LibrariesDeviceTest` (C5; needs network): template + Coil runs embedded and recompiles offline; KSP and an unknown coordinate are reported. `adb shell am instrument -w -e class com.shroudlabs.shroud.LibrariesDeviceTest com.shroudlabs.shroud.test/androidx.test.runner.AndroidJUnitRunner`.
