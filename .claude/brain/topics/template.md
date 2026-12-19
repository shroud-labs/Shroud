# Template: shroud-template-hello

Created by T1 (2026-12-19). Facts about the Hello World template that every generated project starts from.

## Where

- GitHub: `github.com/shroud-labs/shroud-template-hello` (public). Local checkout: `~/AndroidStudioProjects/shroud-template-hello` (sibling of `Shroud/`, never inside it).
- Package / applicationId / bundle ID: `com.shroudlabs.hello` (E1 renames per project). App name "Hello".

## Layout

- `:composeApp`: KMP library. AGP 9 forbids `com.android.application` + KMP in one module, so Android uses `com.android.kotlin.multiplatform.library` (`kotlin { android { ... } }`) and the app lives in `:androidApp`.
- `commonMain/kotlin/com/shroudlabs/hello/`: `App.kt`, `di/` (`appModule`, `initKoin`), `designsystem/HelloTheme`, `data/GreetingRepository`, `shroud/ShroudId.kt`, `home/` (Contract, UiState, ViewModel, Screen, Content).
- `iosMain`: `MainViewController()`. `iosApp/`: hand-written Xcode project, framework search path `composeApp/build/xcode-frameworks/$(CONFIGURATION)/$(SDK_NAME)`, deployment target iOS 16.
- `shroud.yaml`, `CLAUDE.md` (+ `AGENTS.md` pointer), `api/` (OpenAPI specs).

## Contract with Shroud

- Only `*Content.kt` files are interpreted. `shroud.yaml` names the preview file and a **parameterless** entry (`HomePreview`).
- `subset: 0` = what the S2 interpreter supports (listed in the template's `CLAUDE.md`). Bump it together with E4's interpreter, and update the template's `CLAUDE.md` subset list at the same time.
- `Modifier.shroudId("screen/name")` is `= this` in compiled code. Only the interpreter reads it.
- Empty `HomeContract` on purpose: unlike Shroud's own screens (F5 decision), the template keeps the slot so the agent always extends an existing pattern.

## Build commands

- Android: `./gradlew :androidApp:assembleDebug` (launch: `adb shell am start -n com.shroudlabs.hello/.MainActivity`).
- iOS Kotlin compile without Xcode: `./gradlew :composeApp:compileKotlinIosSimulatorArm64`. Linking needs Xcode.
- Interpreter check: install `spikes/s2` `hand` debug, copy the file into its `files/` with `run-as`, then `am start ... --es file HomeContent.kt --es entry HomePreview`.
