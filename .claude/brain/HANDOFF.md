# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 2 Template (TODO, not started). Journal: `phases/phase-2-template.md`. Phase 1 is DONE (read only its "Phase summary").
- **Last finished task:** F6 CI for Shroud. `.github/workflows/ci.yml` (assemble both debug flavors, lint on all modules, errors fail). Green on `shroud-labs/Shroud` `main`. Q8 resolved.
- **Next task:** T1 Hello World KMP template (deps: Phase 1 DONE). Separate repo `shroud-template-hello`. Before starting, ask the user: where the template repo lives (likely `shroud-labs/shroud-template-hello`, public), whether to create it now with `gh`, and where to keep the local checkout (a sibling directory outside this repo, not inside `Shroud/`). iOS simulator build needs Xcode on the dev Mac; check `xcodebuild -version` first.
- **Blockers:** Q9: the user still has to send the Play support question (needed before B4). Q1: the user should confirm the v1 subset proposal (needed before E4). Q3 (repo ownership) blocks P1/B2, not T1.
- **Uncommitted work:** none.
- **Notes for the next session:**
  - CI: `.github/workflows/ci.yml` runs on push to `main` and on PRs; check runs with `gh run list -R shroud-labs/Shroud`. `main` is not branch-protected yet (follow-up in the phase 1 journal F6 entry).
  - App entry: `app/src/main/kotlin/com/shroudlabs/shroud/` (`ShroudApplication`, `MainActivity`, `navigation/`). Flavor DI: `app/src/{play,dev}/kotlin/com/shroudlabs/shroud/di/FlavorModule.kt`.
  - **Commits and PRs must not list Claude as author or co-author** (user rule). No `Co-Authored-By: Claude` trailer, no "Generated with Claude Code" line.
  - Remote `origin` = `github.com/shroud-labs/Shroud` (SSH, public). The user allowed pushing `main` for F6; ask again before later pushes unless told otherwise.
  - Build: `./gradlew :app:assemblePlayDebug :app:assembleDevDebug`. Launch: `adb shell am start -n com.shroudlabs.shroud/.MainActivity` (dev: `com.shroudlabs.shroud.dev/com.shroudlabs.shroud.MainActivity`).
  - Toolchain facts for mirroring in the template: `topics/toolchain.md`.
  - Bot: GitHub user `shroud-bot`; its PAT lives only at `~/.config/shroud/bot_pat` on the dev Mac. Never print it.
  - Emulator: AVD `Pixel_10_Pro` (API 37). No physical device yet.
  - Never use or bundle the user's SSH keys in app code.
