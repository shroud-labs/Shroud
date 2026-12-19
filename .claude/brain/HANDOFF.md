# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 1 Foundation (IN PROGRESS). Journal: `phases/phase-1-foundation.md`.
- **Last finished task:** F3 core:domain. Pure Kotlin module (convention `shroud.kotlin.library`) with ids, `Project`, `ChangeRequest`, `ChangeSet`, `Diagnostic`, `BuildRun`, sealed `PipelineState` + `FailureReason`, and interfaces `CodeAgent`, `PreviewEngine`, `GitRepository` with typed results. Only dependency: coroutines-core. Nothing depends on it yet (F5 wires it into `app`).
- **Next task:** F4 core:data (deps F1, F3 DONE). DataStore, Keystore-backed `SecretStore`, `ConnectivityMonitor` (Flow), per-project storage namespaces; accept = a debug screen or log shows connectivity and a stored+read secret on device. Uses `shroud.android.library`; DataStore + Koin + Kermit are already in the catalog. ConnectivityMonitor needs the `ACCESS_NETWORK_STATE` permission (normal, no runtime prompt). No user input expected.
- **Blockers:** Q9: the user still has to send the Play support question (needed before B4). Q1: the user should confirm the v1 subset proposal (needed before E4). Q8 (remote for F6): the repo is public at `shroud-labs/Shroud`; confirm CI goes there.
- **Uncommitted work:** none.
- **Notes for the next session:**
  - Domain types live in `core/domain/src/main/kotlin/com/shroudlabs/shroud/core/domain/`. Domain decisions: `decisions.md` "F3 domain shape".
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
