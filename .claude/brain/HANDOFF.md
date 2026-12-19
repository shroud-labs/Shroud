# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 1 Foundation (IN PROGRESS). Journal: `phases/phase-1-foundation.md`.
- **Last finished task:** F4 core:data. `SecretStore` (Keystore AES-GCM, ciphertext in the `secrets` DataStore, `Secret` enum), `ConnectivityMonitor.isOnline` Flow (1 s offline grace, see journal gotcha), `ProjectStorage` (`files/projects/<id>/`, per-project DataStore), Koin `dataModule`. Verified on the emulator with temporary code that was reverted; nothing in `app` uses `core:data` yet.
- **Next task:** F5 App shell (deps F2, F4 DONE). `ShroudApplication` starting Koin once per process with `dataModule`, Navigation 3 back stack, empty Projects start screen, `play`/`dev` flavor DI bindings; replace the gallery in `MainActivity`; DayNight window theme or splash with ink background; `dataExtractionRules` excluding the secrets DataStore. Load `navigation-3`, `edge-to-edge`, `compose-previews`, `compose-accessibility`. Accept: installs, launches, rotation keeps state.
- **Blockers:** Q9: the user still has to send the Play support question (needed before B4). Q1: the user should confirm the v1 subset proposal (needed before E4). Q8 (remote for F6): the repo is public at `shroud-labs/Shroud`; confirm CI goes there.
- **Uncommitted work:** none.
- **Notes for the next session:**
  - `core:data` API: `SecretStore`, `ConnectivityMonitor`, `ProjectStorage`, `dataModule` in `core/data/src/main/kotlin/com/shroudlabs/shroud/core/data/`.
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
