# Compose resources (C6)

Created by C6 (2026-12-19). How a wrapped app's resources reach the embedded run. Compiler side: `topics/compiler.md`; preview side: `topics/preview.md`; library download: `topics/libraries.md`.

## Two generations of the API, both supported

| | Modern (CMP 1.6+) | Legacy (CMP ≤1.5, e.g. archived `JetBrains/compose-multiplatform-ios-android-template`) |
|---|---|---|
| Files | `src/{commonMain,androidMain}/composeResources/{drawable,font,values,files}[-qualifiers]` | `src/commonMain/resources/x.xml` (Java resources) |
| Code | generated `Res` (`Res.drawable.x`, `stringResource(Res.string.x)`) | `painterResource("x.xml")` (String path) |
| Runtime read | `DefaultAndroidResourceReader`: `AndroidContextProvider.ANDROID_CONTEXT.assets` → instrumentation assets → `javaClass.classLoader.getResourceAsStream`; `Font()` uses `LocalContext.current.assets` only | `AndroidResourceImpl`: `Thread.contextClassLoader ?: javaClass.classLoader` `.getResourceAsStream(path)` |
| Library | `org.jetbrains.compose.components:components-resources` (downloaded, C5) | same coordinate at 1.5.x → redirects to `components:library-android` (downloaded) |

components-resources is **not** in the platform (user decision: download per app).

## Pipeline

1. **`:compiler`, `ComposeResources.prepare`** (before kotlinc, every compile): per module, scans `composeResources`, writes `<project>/build/resources/assets/composeResources/<package>/<folder>/<file>`, converts `values*/…xml` to `<name>.<sourceSet>.cvr` (`StringValues`), generates `<project>/build/resources/kotlin/<module>/<package path>/Res.kt` (`ResClassWriter`), added to the module's common sources (so it is in the module cache key). Also copies `src/{commonMain,androidMain,main}/resources` and `src/{androidMain,main}/assets` to the root of the same `assets` folder. `CompileReport.resources` / `CompileOutcome.Compiled.resources` = that folder or null.
2. **Main process:** `CompilerClient` adds `LibrarySetup.Ready.providers` (AAR manifest `<provider>` classes, stored in `libraries.json`) to `Compiled.providers`. `DexSnapshots.stage` copies the resources folder to `staged/resources` and writes `providers.txt` (the last-good fallback stays consistent).
3. **`:preview`, `PreviewService.render`:** `AppResources.install(displayContext.resources, dir)` adds a `ResourcesLoader` with `ResourcesProvider.empty(AssetsProvider)` (public, API 30+); the app's dex loader's parent is `AppResourceLoader` (serves the folder as class loader resources); the main thread's context class loader = the app loader; `AppResources.startProviders` instantiates and `attachInfo`s library providers loaded by the app loader (not Shroud's own classes), failures logged and skipped.

## Generated `Res` (matches the CMP plugin's public shape)

- Package: `packageOfResClass` from the module build file, else `<group>.<module>.generated.resources` lowercased, `-`→`_`; group = `group = "…"` in the module build file, else Gradle's default `<rootProject.name>[.<parent path>]`. Template fixture → `shroud_template_hello.composeapp.generated.resources`.
- `internal` unless `publicResClass = true`; `nameOfResClass`; `generateResClass = never` skips generation (files still served).
- `object Res { readBytes(path), getUri(path), object drawable/string/array/plurals/font }`, top-level `val Res.drawable.x` extension properties (apps import them by name), `Res.allDrawableResources` etc. Ids `drawable:<accessor>`, `string:<accessor>`. Names: non-identifier chars → `_`, leading digit / keyword → backticks.
- Qualifiers: language (`cs`), region (`rCZ`), `light`/`dark`, densities. Unknown folder → compile error "Unknown resource folder".
- `.cvr` line: `type|key|base64`, arrays comma-separated base64, plurals `quantity:base64`; `ResourceItem(offset, size)` = the line's byte range **without** the newline. Android escapes (`\n`, `\'`, `\"`, `\uXXXX`, surrounding quotes) are applied.

## Gotchas

- **`AssetsProvider.loadAssetFd` gets APK paths:** `assets/composeResources/…` for `assets.open("composeResources/…")`, and also `resources.arsc`. Serve only `assets/` paths with the prefix stripped. Without that, reads silently fell back to the class loader ("Android Instrumentation context is not available" in logcat) and fonts didn't load.
- `InMemoryDexClassLoader` is final: resources come from a parent loader instead.
- CMP string formatting supports only positional args (`%1$d`); `%d` stays literal.
- `/*` or `*/` in a KDoc (`values*/…`) closes/opens comments: avoid glob paths in KDoc.
- `ContentProvider` classes bundled by Shroud itself (e.g. androidx.startup) are never started for the app: they would read Shroud's manifest.

## Measurements (emulator Pixel_10_Pro API 37, debug)

| | |
|---|---|
| Legacy template: resolve + download (components-resources 1.5.11 → library-android, Material 1.5.11 → androidx material 1.5.4) + first compile | ~9.4 s (kotlinc 3.9 s, D8 4.8 s incl. 2 library jars) |
| Template + composeResources + components-resources 1.13.0, first compile | 5.4–6.2 s (D8 1.9 s incl. library) |
| Same, library dex cached | 2.7 s |

## Tests

- Host: `ComposeResourcesTest` (`:engine:compiler`; real kotlinc against an API stub module, classes loaded on the JVM: paths, qualifiers, cvr byte ranges, custom package, unknown folder, no-resources app), `EntryFinderTest.legacyTemplateEntryInTheDefaultPackage`, `CompatibilityCheckerTest.legacyTemplateVersionsComeFromGradleProperties`, `LibraryStoreTest.manifestProvidersAreListedAndKeptInTheProjectList`.
- Device: `ResourcesDeviceTest` (needs network): `legacy-cmp-template` fixture (the JetBrains repo, Apache 2.0, LICENSE kept) and `preview-template` + `compose-resources` fixture (Coming Soon font from the emulator's `/system/fonts`, Apache 2.0). Image presence = saturated-pixel count below the toggle before/after (`Image` without contentDescription has no semantics node). Screenshots `/sdcard/Download/c6-*.png`.
  ```
  adb shell am instrument -w -e class com.shroudlabs.shroud.ResourcesDeviceTest com.shroudlabs.shroud.test/androidx.test.runner.AndroidJUnitRunner
  ```

## Limits / follow-ups

- Android `res/` of the app or libraries (`R` classes, XML layouts, `stringResource(R.string.x)` from AndroidX) still don't exist embedded (P6 aapt2 work).
- `compose.resources { customDirectory(...) }` and resources in intermediate source sets (`jvmAndAndroidMain`) are ignored.
- The resources folder is copied into each staged snapshot; large media would make every run slower (hash/hard-link if it matters).
- Library providers run with the project `Context`; ones that need their manifest `meta-data` (androidx.startup `InitializationProvider`) fail and are skipped.
