# Template: shroud-template-hello

Created by T1 (2026-12-19). Facts about the Hello World template that every generated project starts from.

## Where

- GitHub: `github.com/shroud-labs/shroud-template-hello` (public). Local checkout: `~/AndroidStudioProjects/shroud-template-hello` (sibling of `Shroud/`, never inside it).
- Package / applicationId / bundle ID: `com.shroudlabs.hello`, app name "Hello". engine:workspace renames both per project; the anchors it needs are listed in `topics/workspace.md`.

## Layout

- `:composeApp`: KMP library. AGP 9 forbids `com.android.application` + KMP in one module, so Android uses `com.android.kotlin.multiplatform.library` (`kotlin { android { ... } }`) and the app lives in `:androidApp`.
- `commonMain/kotlin/com/shroudlabs/hello/`: `App.kt` (starts Koin), `di/` (`appModule`), `designsystem/HelloTheme`, `data/GreetingRepository`, `shroud/ShroudId.kt`, `home/` (Contract, UiState, ViewModel, Screen, Content).
- `iosMain`: `MainViewController()`. `iosApp/`: hand-written Xcode project, framework search path `composeApp/build/xcode-frameworks/$(CONFIGURATION)/$(SDK_NAME)`, deployment target iOS 16.
- `shroud.yaml`, `CLAUDE.md` (+ `AGENTS.md` pointer), `api/` (OpenAPI specs).

## Contract with Shroud

- `gradle/libs.versions.toml` `[versions]`/`[libraries]` mirror Shroud's `gradle/platform.versions.toml` (C2, template PR #6). Change both together (`topics/libraries.md`).

- Only `*Content.kt` files are interpreted. `shroud.yaml` names the preview file and a **parameterless** entry (`HomePreview`).
- `subset: 0` = what the S2 interpreter supports (listed in the template's `CLAUDE.md`). Bump it together with E4's interpreter, and update the template's `CLAUDE.md` subset list at the same time.
- `Modifier.shroudId("screen/name")` sets a semantics property named `ShroudId` (template PR #7); the interpreter reads the call, the compiled preview hit-tests the property (`topics/preview.md`).
- `App()` starts Koin itself (`KoinApplication(configuration = …)`, PR #7): Shroud runs `App()` embedded, detected from `MainActivity`'s `setContent { App() }`. No `Application` class.
- Empty `HomeContract` on purpose: unlike Shroud's own screens (F5 decision), the template keeps the slot so the agent always extends an existing pattern.

## Build commands

- Android: `./gradlew :androidApp:assembleDebug` (launch: `adb shell am start -n com.shroudlabs.hello/.MainActivity`).
- iOS Kotlin compile without Xcode: `./gradlew :composeApp:compileKotlinIosSimulatorArm64`. Linking needs Xcode.
- Interpreter check: install `spikes/s2` `hand` debug, copy the file into its `files/` with `run-as`, then `am start ... --es file HomeContent.kt --es entry HomePreview`.

## CI (T2)

- Workflows: `.github/workflows/ci.yml` (PR check) and `distribute.yml` (tester uploads on push to `main`). Full secret list and setup: template `docs/CI.md`.
- Required check name: **`CI passed`** (aggregator job). engine:github / B2 should require exactly this context on generated repos.
- `scripts/protect-main.sh <owner>/<repo>` applies branch protection via `gh api` (classic protection). Applied to `shroud-labs/shroud-template-hello`. Since `enforce_admins` is on, template changes go through PRs too.
- iOS job runs on `macos-26` (arm64). Kotlin/Native toolchain cached at `~/.konan`, keyed on `libs.versions.toml`.
- Release signing: env vars `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`; `BUILD_NUMBER` sets `versionCode`. Without them `assembleRelease` gives `androidApp-release-unsigned.apk`.
- GitHub Actions gotcha: `runner.*` context is not allowed in job-level `env` (workflow fails to parse, run shows only the file path as its name). Use step-level `env`.

## Secrets (T3)

- `Secret scan` CI job (part of `CI passed`), `scripts/secret-scan.py` + shared rules `scripts/secret-patterns.json`, opt-in pre-commit hook via `scripts/install-hooks.sh`, `docs/SECURITY.md`. Details and the engine:git contract: `topics/secret-scan.md`.
- Template PRs: #1 (CI) → #3 (secrets, stacked on #1). Merge #1 first; GitHub then retargets #3 to `main`.
