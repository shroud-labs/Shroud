# Phase 1: Foundation

**Goal:** A buildable Android-only Shroud skeleton following the Nivali architecture.

**Status:** IN PROGRESS

## Tasks
- [x] F1 Gradle + build-logic
- [ ] F2 core:designsystem
- [ ] F3 core:domain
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

## Phase summary

_Written when the phase ends. The next phase reads only this block._

- Outcome:
- What the next phase inherits:
- Open risks:
