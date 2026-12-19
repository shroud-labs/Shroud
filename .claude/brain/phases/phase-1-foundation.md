# Phase 1: Foundation

**Goal:** A buildable Android-only Shroud skeleton following the Nivali architecture.

**Status:** DONE

## Tasks
- [x] F1 Gradle + build-logic
- [x] F2 core:designsystem
- [x] F3 core:domain
- [x] F4 core:data
- [x] F5 App shell
- [x] F6 CI for Shroud

## Journal

Append one entry per finished task:

```
### <ID> <title> (<date>)
- Done: what was built or learned (2–5 bullets)
- Files/modules: main paths touched
- Verified: commands/devices used; what could not be verified
- Gotchas: surprises worth remembering
- Follow-ups: work deferred to later tasks (with task ID)
```

### F1 Gradle + build-logic (2026-12-19)
- Done: Gradle 9.8.1 wrapper, version catalog with every planned library pinned, included build `build-logic/convention` with `shroud.android.application`, `shroud.android.library`, `shroud.android.feature`. `app` module with `play`/`dev` flavors (dev = `.dev` suffix), minSdk 26, targetSdk 36, compileSdk 37.1, R8 + resource shrinking in release, placeholder `MainActivity`.
- Q6 resolved by the user: application id `com.shroudlabs.shroud`.
- Files/modules: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/`, `gradlew*`, `build-logic/`, `app/`.
- Verified: `./gradlew :app:assemblePlayDebug :app:assembleDevDebug` passes, and both release variants too. aapt2 shows `com.shroudlabs.shroud` / `.dev`, minSdk 26, target 36. Both flavors installed and launched on the `Pixel_10_Pro` emulator (API 37) and showed the placeholder screen with no crash. A throwaway module applying `shroud.android.feature` (Compose + ViewModel + `koinViewModel`) assembled; it was then deleted. No physical device.
- Gotchas: AGP 9 built-in Kotlin, so don't apply `kotlin.android`. The `kotlin-dsl` JVM target had to be pinned to 17. Details in `topics/toolchain.md`.
- Follow-ups: F2 needs a compose-only convention (or a tiny `shroud.android.compose` plugin using `configureCompose`) for `core:designsystem`, and `shroud.android.feature` should then add `projects.core.designsystem`. F3 needs a pure-JVM convention (`shroud.kotlin.library`, the `kotlin-jvm` plugin is already in the catalog). F5 adds the serialization plugin to `app` for Nav3 keys and replaces the placeholder activity. B3 raises minSdk to 30 for the `dev` flavor only (`productFlavors.dev.minSdk`).

### F2 core:designsystem (2026-12-19)
- Done: Q7 answered by the user: Material 3 with a fixed brand palette (dynamic color off), with colors derived from the Shroud Labs org logo (cyan to violet on near-black). New module `core:designsystem` with `ShroudTheme` (light/dark schemes, `ExtendedColors` for success/warning/brand gradient, shapes, `ShroudSpacing`), components `ShroudButton` (primary/secondary/text, loading), `MicButton`, `StatusPill`, `ShroudTopBar`, `LoadingState`/`EmptyState`/`ErrorState`, hand-built `ShroudIcons` (Mic, ArrowBack), `ObserveAsEvents`, `ShroudPreview` + `@ThemePreviews`/`@FontScalePreview`, and `ComponentGallery`.
- New convention `shroud.android.compose` (library + Compose). `shroud.android.feature` now builds on it and adds `:core:designsystem`.
- Files/modules: `core/designsystem/`, `build-logic/convention/` (new `AndroidComposeConventionPlugin`, feature plugin), `gradle/libs.versions.toml`, `settings.gradle.kts`, `app/build.gradle.kts`, `MainActivity.kt` (temporarily shows the gallery).
- Verified: both flavors assemble with no Kotlin warnings. The dev flavor on the `Pixel_10_Pro` emulator shows the gallery in light and dark (night mode toggled), and at font scale 2.0 everything wraps. uiautomator: buttons are 48dp high, the mic is 64dp, labelled "Speak a change" and clickable. No crashes. Contrast ratios were checked with a script (topic note). IDE preview rendering was not checked from the CLI; the user can open `ComponentGallery.kt` in Android Studio.
- Gotchas: material3 1.5 doesn't pull in material-icons, so icons are hand-built `ImageVector`s from Material Symbols paths (no new dependency). The window theme is still `Theme.Material.Light.NoActionBar`, so dark mode can flash white on cold start.
- Follow-ups: F5 replaces the gallery in `MainActivity` with the Nav3 shell, and sets a DayNight window theme or splash with the ink background (`#0B0E14`). The Studio overlay (P2) should reuse `MicButton` and `StatusPill` for the `PipelineState` copy. Add more icons to `ShroudIcons` only when a screen needs them.

### F3 core:domain (2026-12-19)
- Done: new convention `shroud.kotlin.library` (kotlin-jvm, Java/JVM target 17 from the catalog). Pure Kotlin module `core:domain` (package `com.shroudlabs.shroud.core.domain`): value-class ids (`ProjectId`, `ChangeRequestId`, `CommitId`, `NodeId`), `Project`/`RepoRef`/`ProjectOrigin`, `ChangeRequest` with `NodeSelection` + `SourceRange`, `ChangeSet`/`FileChange`, `Diagnostic`, `BuildRun`/`BuildStatus`, sealed `PipelineState` (all 14 states) and sealed `FailureReason`, and interfaces `CodeAgent` (Flow of `AgentEvent`), `PreviewEngine` (`validate`, `load`, `runtimeFailures`), `GitRepository` (clone, session branch, commit/fetch/push/revert with typed `CommitResult`/`RemoteStatus`/`PushResult`).
- Only dependency: `api(kotlinx-coroutines-core)` for `Flow`. Timestamps use `kotlin.time.Instant` (no opt-in needed on Kotlin 2.4).
- Files/modules: `core/domain/`, `build-logic/convention/` (`KotlinLibraryConventionPlugin`), `gradle/libs.versions.toml`, `settings.gradle.kts`.
- Verified: `./gradlew :core:domain:build` passes with no compiler warnings; runtime classpath is only kotlin-stdlib + coroutines (no Android). A temporary `implementation(projects.core.domain)` in `app` assembled both flavors, then was reverted. No device check needed (no runtime code).
- Gotchas: none.
- Follow-ups: F5/P2 decide how Studio gets the engine-owned preview surface (domain `PreviewEngine` has no UI; likely a flavor-bound composable host provided by `app` DI). E2 implements `GitRepository` and maps JGit failures to `CommitResult`/`PushResult`/`FailureReason.GitFailed`. E5 implements `CodeAgent` and emits `AgentEvent.Failed` for expected failures. P2 maps every `FailureReason` subtype to string resources. No unit tests yet (no logic beyond trivial getters, and no test dependency in the catalog); add a test convention when the first engine has logic.

### F4 core:data (2026-12-19)
- Done: Android library `core:data` (`com.shroudlabs.shroud.core.data`, `api` on `core:domain` + DataStore preferences). `SecretStore`: AES-256-GCM key `shroud_secrets_v1` in the Android Keystore, only base64 `iv+ciphertext` stored in the `secrets` preferences DataStore; `put`/`get`/`remove`/`isSet(Flow)` over a `Secret` enum (`AnthropicApiKey`, `GitHubToken`); an undecryptable entry (key lost) is dropped and read as null. `ConnectivityMonitor.isOnline: Flow<Boolean>` (default network callback, INTERNET + VALIDATED, distinct, logs via Kermit). `ProjectStorage`: `files/projects/<id>/{checkout,work,settings.preferences_pb}`, one cached DataStore per project with its own job, `delete(id)` cancels it and removes the directory, ids must match `[A-Za-z0-9_-]{1,64}`. Koin `dataModule` (not yet loaded; F5 starts Koin). Library manifest adds `ACCESS_NETWORK_STATE`.
- Files/modules: `core/data/`, `settings.gradle.kts`.
- Verified on `Pixel_10_Pro` (API 37), dev flavor, with temporary check code in `app` (reverted, app data cleared): secret stored as ciphertext (no plaintext in the DataStore), read back, still readable after a force-stop and relaunch; two projects keep separate preferences, deleting one removes its dir only; `../x` id rejected; connectivity logs `true` on an online start, `false` on an offline start (wifi + data off), `true` when the network returns, `false` when it drops. No crashes. Both app flavors assemble, `:core:data:lintDebug` has no issues. Not verified: Keystore behaviour on a physical device (StrongBox/TEE), minSdk 26 devices.
- Gotchas: on API 37 `ConnectivityManager.activeNetwork` is null for a moment right after process start even when online, so seeding the flow from it produced a false "offline" blip. Fixed with a 1 s grace: emit offline only if the callback stays silent (it never fires with no default network).
- Follow-ups: F5 loads `dataModule` in `ShroudApplication` and adds `dataExtractionRules` excluding `datastore/secrets.preferences_pb` from device-to-device transfer (`allowBackup=false` doesn't cover D2D on API 31+; a transferred secret just reads as null, but excluding it is cleaner). P4 (settings) adds the dev-only screen that writes `Secret.AnthropicApiKey`/`GitHubToken`. E1 uses `ProjectStorage.checkoutDir`. B3 revisits that the `:preview` process shares the UID and so the Keystore key.

### F5 App shell (2026-12-19)
- Done: `ShroudApplication` starts Koin once (`dataModule`, `flavorModule`, `projectsModule`). `MainActivity` (edge-to-edge, `adjustResize`) hosts `ShroudNavDisplay`: `rememberNavBackStack(Projects)` with the saveable-state and ViewModel-store decorators; `@Serializable data object Projects : NavKey` in `app/navigation`. New module `feature:projects` with `ProjectsUiState` (`Loading`, `Empty`), `ProjectsViewModel` (constant `Empty` source via `stateIn`), `ProjectsRoute`/`ProjectsScreen` (Scaffold + `ShroudTopBar` "Your apps" + `EmptyState`), previews, Koin `projectsModule`. Flavor DI: `src/play|dev/.../di/FlavorModule.kt` bind `AppFlavor.Play`/`Dev` (new enum in `core:domain`). Window theme `Theme.Shroud` with DayNight `windowBackground`/`windowSplashScreenBackground` (`#F8FAFD` / ink `#0B0E14`). `dataExtractionRules` excludes `datastore/secrets.preferences_pb` from cloud backup and device transfer. The F2 gallery is no longer shown by the app (still in `core:designsystem`).
- Files/modules: `app/` (build file, manifest, `ShroudApplication`, `MainActivity`, `navigation/`, `src/play`, `src/dev`, `res/values*/themes.xml|colors.xml`, `res/xml/data_extraction_rules.xml`), `feature/projects/`, `core/domain/.../AppFlavor.kt`, `settings.gradle.kts`.
- Verified on `Pixel_10_Pro` (API 37) with temporary logging (reverted): both flavors install and launch, Koin resolves `AppFlavor.Play` / `Dev`; rotating to landscape and back created no new `ProjectsViewModel` and no crash; landscape respects the camera cutout; dark-mode cold start shows the ink splash (no white flash) and the dark screen; uiautomator shows the three texts. `:feature:projects:lintDebug` clean; `:app:lintPlayDebug` only version-bump notices, `MissingApplicationIcon`, and a `fullBackupContent` hint (`allowBackup=false` already covers API < 31). Not verified: process-death restore of the back stack (only one key exists), IDE preview rendering, physical device.
- Gotchas: none beyond the above.
- Follow-ups: P1 adds `ProjectsContract`, a real project-list source, Loaded/Error states and the create/import actions (the empty state has no button until then). B3: `ShroudApplication.onCreate` also runs in the `:preview` process; skip or slim the Koin graph there. B4: app icon (`MissingApplicationIcon`). E4/B3 bind `PreviewEngine` in the flavor modules. P4 can read `AppFlavor` for dev-only settings.

### F6 CI for Shroud (2026-12-19)
- Done: Q8 resolved by the user: CI runs on the existing public remote `shroud-labs/Shroud`; the user allowed pushing `main`. `.github/workflows/ci.yml` runs on push to `main`, on every PR and by hand: JDK 17 (Temurin), `gradle/actions/setup-gradle` (cache written only from `main`), `assemblePlayDebug assembleDevDebug`, then `lintDebug lintPlayDebug lintDevDebug`, and uploads the lint HTML reports. Read-only token, cancel-in-progress per ref, 30 min timeout.
- Lint policy: fail on lint errors only (AGP default `abortOnError`), warnings are reported. No baseline needed: today's findings are all warnings (version bumps, `MissingApplicationIcon`, backup hint).
- Files/modules: `.github/workflows/ci.yml`.
- Verified: the same Gradle commands pass locally. Run 50481270653 on `main` was green (~5 min cold). The actions were then bumped to their current majors (checkout v7, setup-java v6, setup-gradle v6, upload-artifact v7) because the v4 ones target deprecated Node 20, and the bumped workflow was pushed and checked again (see HANDOFF). Unqualified task names pick up new modules automatically. Pushed only after scanning the unpushed history for token patterns (none).
- Gotchas: the unqualified `lintDebug` matches every Android library module and is skipped in `app` (which only has flavored variants), so no module list to maintain. `core:domain` (pure JVM) has no Android lint; it's compiled through `app`.
- Follow-ups: add `test` (or `testDebugUnitTest` + `:core:domain:test`) to CI once the first unit tests exist (E1+). Branch protection on `main` requiring this check: set it when PRs become the workflow (rule: `main` is branch-protected; the user decides when, since it blocks direct pushes). B4 fixes `MissingApplicationIcon`. Release builds (R8) are not in CI yet; add with B4.

## Phase summary

_Written when the phase ends. The next phase reads only this block._

- Outcome: a buildable Android-only Shroud skeleton on the Nivali architecture, green in CI. Modules: `app` (play/dev flavors, Koin, Nav3 shell), `core:designsystem` (M3 + Shroud Labs palette, base components, previews), `core:domain` (pure JVM: ids, `Project`, `ChangeRequest`, `PipelineState`, `FailureReason`, `CodeAgent`/`PreviewEngine`/`GitRepository` interfaces, `AppFlavor`), `core:data` (Keystore `SecretStore`, `ConnectivityMonitor`, per-project `ProjectStorage`), `feature:projects` (empty "Your apps" screen). CI: `.github/workflows/ci.yml` on public `shroud-labs/Shroud`.
- What the next phase inherits: the pinned toolchain (`topics/toolchain.md`: Gradle 9.8.1, AGP 9.5.3, Kotlin 2.4.21, Compose 1.13, compileSdk 37.1, JDK 17), which the template (T1) should mirror where it applies to KMP. Convention plugins `shroud.android.{application,library,compose,feature}` and `shroud.kotlin.library`. New screen recipe: `feature:*` module + key in `app/navigation/ShroudNavKeys.kt` + `entry<Key>` in `ShroudNavDisplay` + Koin module in `ShroudApplication`. The CI workflow shape (setup-java v6, setup-gradle v6) can be reused for the template (T2).
- Open risks: Q1 (interpreter subset, before E4), Q3/Q4 (repo ownership, who merges), Q9 (Play support answer, before B4) still open. No unit tests or test convention yet. `main` is not branch-protected yet. No physical-device verification so far (emulator API 37 only). `:preview` process (B3) will also run `ShroudApplication.onCreate`.
