# On-phone APK build (engine:apk)

Created by P6 (2026-12-20). Create APK on the phone: build the app as saved on the phone, sign it, install it as its own app. CI builds: `topics/publish.md`. Compiler pieces reused: `topics/compiler.md`.

## Pieces (`com.shroudlabs.shroud.engine.apk`)

| Class | Process | Job |
|---|---|---|
| `AppModuleReader` | any (pure) | The single Android application module (separate `androidApp`; a KMP app module is reported unsupported): namespace, applicationId, min/target SDK (`libs.versions.x` or literals, minSdk floored at 26 = D8 min API), versionCode (`?: 3` fallback literal), versionName, `src/main/{kotlin,java}`, `src/main/res`, manifest; other modules' `androidMain/res` / `main/res` + namespace. |
| `ManifestMerger` | any (DOM) | App manifest + module manifests + platform AAR manifests: sets package/versions/`uses-sdk`, adds library permissions and components, merges children of same-named components (startup `InitializationProvider` meta-data), honours app `tools:node="remove"`, fills `${applicationId}`, drops `tools:`. |
| `Aapt2` | `:compiler` | Runs `nativeLibraryDir/libaapt2.so` (`compile --dir`, `link`), parses `path:line: error:` into diagnostics. |
| `SymbolTable` / `RClasses` | `:compiler` | Parse aapt2's `R.txt`; write `R` + `R$type` class files with ASM (shaded in kotlinc: `org.jetbrains.org.objectweb.asm`). App/module namespaces get every symbol; each platform AAR gets only its own `R.txt` names with final values. `BuildConfig` (DEBUG=false, BUILD_TYPE "release"). |
| `PlatformDex` | `:compiler` | Every toolchain `cp/` jar dexed (RELEASE, min API 26) then merged once into `noBackupFilesDir/platform-dex/<stamp hash>/merged`; older stamps deleted. |
| `ApkPackager` | `:compiler` | Zip: `resources.apk` entries (method kept), `classes*.dex` (platform first, then app), `assets/` (Compose resources folder), merged `META-INF/services`. |
| `ApkAssembler` | `:compiler` | Orchestration: `ProjectCompiler` (same cache as preview) → aapt2 compile app/module res, link with `-I android-res.jar`, platform `.flata` overlays, `--rename-manifest-package` → R/BuildConfig → kotlinc app module → **one** D8 DEBUG run over app + module classes + generated → merge with downloaded-library dex → package. |
| `ApkBuildService` | `:compiler` | AIDL `IApkBuildService.build(Bundle, IApkBuildCallback)` with progress; runs on `CompilerThread` (shared with `CompilerService`). |
| `ApkBuilder` | main | `ProjectLibraries.prepare` → bind service (20 min timeout, kill on hang) → sign. `ApkOutcome` Built/Errors/Failed(UnsupportedDevice, LibrariesMissing, Crashed). |
| `ApkSigning` | main | Per-project RSA 2048 key in AndroidKeyStore (`apk-signing-<projectId>`, cert "CN=Built with Shroud", 25 y), apksig v2+v3 (no v1, minSdk ≥ 26). Signing stays out of `:compiler`. |
| `AppInstaller` | main | `PackageInstaller` session, result via a not-exported dynamic receiver, starts the confirm intent on `PENDING_USER_ACTION`; `USER_ACTION_NOT_REQUIRED` + `UPDATE_PACKAGES_WITHOUT_USER_ACTION` → later updates skip Android's prompt. `open(packageName)` needs the `<queries>` LAUNCHER intent. |

feature:publish: `PhoneApkBuilder` (process-wide scope, `PhoneApkRun`), `PhoneApkCard`, `PublishApkSection.kt` (phone part first; CI part below for connected apps).

## Toolchain additions (build-logic)

- `DownloadAapt2`: `lzhiyong/android-sdk-tools` 37.0.0 static zips (Apache-2.0, AOSP aapt2 2.20-android-17), SHA-256 pinned, `build-tools/aapt2` → generated jniLibs `arm64-v8a`/`x86_64` `libaapt2.so`. `jniLibs.useLegacyPackaging = true` (extracted = executable).
- `CopyCompilerToolchain`: `android-res.jar` (android.jar's `resources.arsc` 19.6 MB + manifest; ~5 MB compressed), `aar/<lib>.{flata,xml,txt}` (host `build-tools/<buildToolsVersion>/aapt2 compile --dir`), `cp/` jars keep `META-INF/services/**`.

## Gotchas

- **`useLegacyPackaging` on jniLibs also made AGP store dex uncompressed** (debug APK 124 → 244 MB); `packaging.dex.useLegacyPackaging = true` restores it.
- **Toolchain artifact pairing bug (since C2):** `aars.files` (unordered set) was zipped with ids from another list, so jar/AAR names were shuffled (e.g. `androidx.core_core` held livedata's manifest). Now paired by index from the same `artifacts` list. cp jar *set* was unchanged.
- Separate D8 DEBUG runs each emit `com.android.tools.r8.annotations.LambdaMethod`; merging them fails ("defined multiple times"). Dex all app classes in one run.
- Host-compiled `.flat` (build-tools 37.0.0) link fine with the device aapt2.
- After granting "Install unknown apps" in Settings, Android aborts that session (→ "wasn't installed … Try again"); the next try works.
- Play Protect shows "App scan recommended" for each new build when online ("More details" → "Install without scanning"). Not shown offline.
- Package visibility blocked `getLaunchIntentForPackage` for the app Shroud installed (AppsFilter BLOCKED) until the `<queries>` entry.
- Reinstalling Shroud changes the toolchain stamp → platform dex rebuilt (~50 s).

## Measurements (emulator Pixel_10_Pro API 37, debug)

| | |
|---|---|
| First build (147 platform jars dexed + merged) | ~64 s total, platform part ~50 s |
| Later builds, platform cached | 4.6–5.9 s |
| aapt2 link (template + material3/ui/core) | ~30 ms |
| Template APK size | ~12 MB |

## Device recipe

Studio → Publish (cloud icon) → "Build and install". First time: Android's "Permission required" → Settings → Allow from this source → back → Try again → Install. `adb shell cmd connectivity airplane-mode enable` for the offline check. Logs: `ApkBuildService`, `AppInstaller`, `PhoneApkBuilder` tags.

## Limits / follow-ups

- Downloaded (C5) libraries' `res/`, manifests and `R` aren't linked (only their classes); an AAR with resources would crash on its `R`.
- KMP application modules (Android app inside `composeApp`) unsupported; non-trivial manifest merge rules (`tools:replace`, placeholders other than applicationId, `uses-sdk` overrides) not handled.
- All 147 platform jars go into every APK (~12 MB); pruning to the app's closure needs the graph in `platform.json`.
- Signing keys live in AndroidKeyStore: uninstalling Shroud loses them, then the app must be uninstalled before the next build installs. Keys of deleted projects are not removed.
- No unit test for `ApkAssembler`/`AppInstaller`/`PhoneApkBuilder` (device-verified only); no device instrumentation test yet.
