# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 1 Foundation (IN PROGRESS). Journal: `phases/phase-1-foundation.md`.
- **Last finished task:** F5 App shell. `ShroudApplication` (Koin: `dataModule`, `flavorModule`, `projectsModule`), `MainActivity` → `ShroudNavDisplay` (Nav3 back stack, `Projects` key), new `feature:projects` with an empty "Your apps" screen, `AppFlavor` bound per flavor, DayNight window theme, `dataExtractionRules` excluding the secrets DataStore.
- **Next task:** F6 CI for Shroud (dep F1 DONE). GitHub Actions workflow: assemble both flavors, lint. Accept: green run. Ask the user first to confirm CI goes to `shroud-labs/Shroud` (Q8) and whether to push.
- **Blockers:** Q9: the user still has to send the Play support question (needed before B4). Q1: the user should confirm the v1 subset proposal (needed before E4). Q8: confirm CI runs on `shroud-labs/Shroud`.
- **Uncommitted work:** none.
- **Notes for the next session:**
  - App entry: `app/src/main/kotlin/com/shroudlabs/shroud/` (`ShroudApplication`, `MainActivity`, `navigation/ShroudNavKeys.kt`, `navigation/ShroudNavDisplay.kt`). Flavor DI: `app/src/{play,dev}/kotlin/com/shroudlabs/shroud/di/FlavorModule.kt`.
  - New screens: a `feature:*` module (convention `shroud.android.feature`), key in `ShroudNavKeys.kt`, `entry<Key> { FooRoute(...) }` in `ShroudNavDisplay`, Koin module added in `ShroudApplication`.
  - `app:lintPlayDebug` currently reports only version-bump notices, `MissingApplicationIcon` (B4) and a `fullBackupContent` hint; decide in F6 whether CI fails on warnings (probably errors only, or a lint baseline).
  - `core:data` API: `SecretStore`, `ConnectivityMonitor`, `ProjectStorage`, `dataModule`. Domain types in `core/domain/src/main/kotlin/com/shroudlabs/shroud/core/domain/`.
  - **Commits and PRs must not list Claude as author or co-author** (user rule). No `Co-Authored-By: Claude` trailer, no "Generated with Claude Code" line.
  - Remote `origin` = `github.com/shroud-labs/Shroud` (SSH). Push only when the user asks. Local `main` is ahead of `origin/main`.
  - Build: `./gradlew :app:assemblePlayDebug :app:assembleDevDebug`. Launch: `adb shell am start -n com.shroudlabs.shroud/.MainActivity` (dev: `com.shroudlabs.shroud.dev/com.shroudlabs.shroud.MainActivity`).
  - The root `local.properties` (gitignored) holds `sdk.dir` only.
  - The compiled preview (B3) needs minSdk 30 in the `dev` flavor only, and must keep the full Koin graph out of the `:preview` process.
  - Bot: GitHub user `shroud-bot`; its PAT lives only at `~/.config/shroud/bot_pat` on the dev Mac. Never print it.
  - Emulator: AVD `Pixel_10_Pro` (API 37). No physical device yet.
  - Never use or bundle the user's SSH keys in app code.
