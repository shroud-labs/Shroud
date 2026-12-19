# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 1 Foundation (IN PROGRESS). Journal: `phases/phase-1-foundation.md`.
- **Last finished task:** F2 core:designsystem. Q7 resolved: M3 with a fixed brand palette from the Shroud Labs logo (cyan/steel/violet on ink `#0B0E14`), with dynamic color off. Theme, extended colors, base components, `ObserveAsEvents`, `ShroudPreview`, and `ComponentGallery`. New convention `shroud.android.compose`; `shroud.android.feature` now adds `:core:designsystem`. `MainActivity` temporarily shows the gallery. API and contrast table: `topics/design-system.md`.
- **Next task:** F3 core:domain (deps F1 DONE). Pure Kotlin: needs a JVM convention (`shroud.kotlin.library`; the `kotlin-jvm` plugin is already in the catalog). No user input needed.
- **Blockers:** Q9: the user still has to send the Play support question (needed before B4). Q1: the user should confirm the v1 subset proposal (needed before E4). Q8 (remote for F6): the repo is public at `shroud-labs/Shroud`; confirm CI goes there.
- **Uncommitted work:** none.
- **Notes for the next session:**
  - **Commits and PRs must not list Claude as author or co-author** (user rule). No `Co-Authored-By: Claude` trailer, no "Generated with Claude Code" line.
  - Remote `origin` = `github.com/shroud-labs/Shroud` (SSH). Push only when the user asks. Local `main` is ahead of `origin/main`.
  - Build: `./gradlew :app:assemblePlayDebug :app:assembleDevDebug`. Launch: `adb shell am start -n com.shroudlabs.shroud/.MainActivity` (dev: `com.shroudlabs.shroud.dev/com.shroudlabs.shroud.MainActivity`).
  - The root `local.properties` (gitignored) holds `sdk.dir` only.
  - New modules: add `include(...)` in `settings.gradle.kts`, apply one plugin via `alias(libs.plugins.shroud.*)`, set `namespace = "com.shroudlabs.shroud.<group>.<name>"`.
  - F5: replace the gallery in `MainActivity`, and set a DayNight window theme or splash with an ink background (the current `Theme.Material.Light` window can flash white in dark mode).
  - The compiled preview (B3) needs minSdk 30 in the `dev` flavor only.
  - Bot: GitHub user `shroud-bot`; its PAT lives only at `~/.config/shroud/bot_pat` on the dev Mac. Never print it.
  - Emulator: AVD `Pixel_10_Pro` (API 37). No physical device yet. The crash buffer has old S4 spike crashes; filter by process.
  - Never use or bundle the user's SSH keys in app code.
