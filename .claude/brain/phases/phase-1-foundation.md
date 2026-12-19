# Phase 1: Foundation

**Goal:** A buildable Android-only Shroud skeleton following the Nivali architecture.

**Status:** IN PROGRESS

## Tasks
- [x] F1 Gradle + build-logic
- [x] F2 core:designsystem
- [x] F3 core:domain
- [ ] F4 core:data
- [ ] F5 App shell
- [ ] F6 CI for Shroud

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

## Phase summary

_Written when the phase ends. The next phase reads only this block._

- Outcome:
- What the next phase inherits:
- Open risks:
