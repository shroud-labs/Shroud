# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 1 Foundation (IN PROGRESS). Journal: `phases/phase-1-foundation.md`.
- **Last finished task:** F1 Gradle + build-logic. Wrapper 9.8.1, catalog, `build-logic/convention` (`shroud.android.application|library|feature`), `app` with `play`/`dev` flavors. App id `com.shroudlabs.shroud` (dev: `.dev`). Both flavors assemble, install and launch on the emulator. Toolchain facts in `topics/toolchain.md`.
- **Next task:** F2 core:designsystem (deps F1 DONE). **Ask the user about the visual direction first (Q7).** It needs a Compose-only convention for a non-feature module; see the F1 follow-ups in the journal. Skills: `compose-previews`, `compose-accessibility`.
- **Blockers:** F2 waits for the Q7 answer. Q9: the user still has to send the Play support question (needed before B4). Q1: the user should confirm the v1 subset proposal (needed before E4). Q8 (remote for F6): the repo is public at `shroud-labs/Shroud`; confirm CI goes there.
- **Uncommitted work:** none.
- **Notes for the next session:**
  - **Commits and PRs must not list Claude as author or co-author** (user rule). No `Co-Authored-By: Claude` trailer, no "Generated with Claude Code" line.
  - Remote `origin` = `github.com/shroud-labs/Shroud` (SSH). Push only when the user asks. Local `main` is ahead of `origin/main`.
  - Build: `./gradlew :app:assemblePlayDebug :app:assembleDevDebug`. Launch: `adb shell am start -n com.shroudlabs.shroud/.MainActivity` (dev: `com.shroudlabs.shroud.dev/com.shroudlabs.shroud.MainActivity`).
  - The root `local.properties` (gitignored) holds `sdk.dir` only.
  - New modules: add `include(...)` in `settings.gradle.kts`, apply one plugin via `alias(libs.plugins.shroud.*)`, set `namespace = "com.shroudlabs.shroud.<group>.<name>"`.
  - The compiled preview (B3) needs minSdk 30 in the `dev` flavor only.
  - Bot: GitHub user `shroud-bot`; its PAT lives only at `~/.config/shroud/bot_pat` on the dev Mac. Never print it.
  - Emulator: AVD `Pixel_10_Pro` (API 37). No physical device yet. The crash buffer has old S4 spike crashes; filter by process.
  - Never use or bundle the user's SSH keys in app code.
