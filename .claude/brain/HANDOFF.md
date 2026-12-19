# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 2 Template (IN PROGRESS). Journal: `phases/phase-2-template.md`. Phase 1 is DONE (read only its "Phase summary").
- **Last finished task:** T2 Template CI. Template PR #1 (`ci/template-ci`, CI green) is **open, not merged**: merging is the user's call. `main` of `shroud-labs/shroud-template-hello` is branch-protected (required check `CI passed`, PRs only, admins included). Facts in `topics/template.md` ("CI (T2)").
- **Next task:** T3 Secrets hygiene (deps: T1 DONE). Harden `.gitignore`, a secret-scan regex set (to be shared later with engine:git), push-protection instructions. Accept: committing a fake key is caught by the scan. Because of branch protection, T3 changes to the template go through a PR (base it on `main` after PR #1 is merged, or on `ci/template-ci`). A scan job can join `ci.yml` and feed `CI passed`. Ask before enabling GitHub secret scanning / push protection in repo settings.
- **Blockers:** Q9: the user still has to send the Play support question (needed before B4). Q1: the user should confirm the v1 subset proposal (needed before E4). Q3 (repo ownership) blocks P1/B2. Q4 (who merges). Firebase/TestFlight uploads are untested until store accounts and secrets exist.
- **Uncommitted work:** none in Shroud. Template: branch `ci/template-ci` pushed (PR #1).
- **Notes for the next session:**
  - Template build: `./gradlew :androidApp:assembleDebug`, iOS Kotlin compile `:composeApp:compileKotlinIosSimulatorArm64` (works without Xcode). Don't set `kotlin.native.ignoreDisabledTargets`. iOS link and app build only in CI (Xcode not installed locally); the pbxproj is now proven by CI.
  - CI for Shroud: `.github/workflows/ci.yml`. `main` of Shroud is not branch-protected yet.
  - **Commits and PRs must not list Claude as author or co-author** (user rule). No `Co-Authored-By: Claude` trailer, no "Generated with Claude Code" line.
  - Remote `origin` = `github.com/shroud-labs/Shroud` (SSH, public). Ask before pushing. Shroud `main` is ahead of origin by a few commits (not pushed).
  - Build Shroud: `./gradlew :app:assemblePlayDebug :app:assembleDevDebug`. Launch: `adb shell am start -n com.shroudlabs.shroud/.MainActivity`.
  - Toolchain: `topics/toolchain.md`. Template: `topics/template.md`.
  - Bot: GitHub user `shroud-bot`; its PAT lives only at `~/.config/shroud/bot_pat` on the dev Mac. Never print it.
  - Emulator: AVD `Pixel_10_Pro` (API 37). No physical device yet.
  - Never use or bundle the user's SSH keys in app code.
