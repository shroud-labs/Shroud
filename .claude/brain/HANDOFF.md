# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 3 Engines (not started). Journal: `phases/phase-3-engines.md`. Phases 1 and 2 are DONE (read only their "Phase summary" blocks).
- **Last finished task:** T3 Secrets hygiene, the last task of phase 2. Template PRs **#1 (CI) and #3 (secret scan, stacked on #1) are open, both green, not merged**. Merging is the user's call (Q4): merge #1 first, then GitHub retargets #3 to `main`.
- **Next task:** E1 engine:workspace (deps F3, F4, T1 all DONE). Per-project checkout dirs, file index, `shroud.yaml` parsing, bootstrap from the template. Accept: creating a project from the template on device produces a valid checkout. Bootstrap from the template's `main` once #1/#3 are merged (otherwise new projects miss CI and the secret scan). Read `topics/template.md` and `topics/secret-scan.md`.
- **Blockers:** Q9: the user still has to send the Play support question (needed before B4). Q1: the user should confirm the v1 subset proposal (needed before E4). Q3 (repo ownership) blocks P1/B2. Q4 (who merges). Firebase/TestFlight uploads are untested until store accounts and secrets exist. GitHub secret scanning + push protection on the template are waiting for the user's OK (`scripts/enable-secret-scanning.sh shroud-labs/shroud-template-hello`).
- **Uncommitted work:** none in Shroud. Template: branches `ci/template-ci` (PR #1) and `security/secret-scan` (PR #3) are pushed. The local checkout is on `security/secret-scan`.
- **Notes for the next session:**
  - Template build: `./gradlew :androidApp:assembleDebug`, iOS Kotlin compile `:composeApp:compileKotlinIosSimulatorArm64` (works without Xcode). Don't set `kotlin.native.ignoreDisabledTargets`. iOS link and app build only in CI.
  - Secret scan: `python3 scripts/secret-scan.py --all|--staged|--range A..B`; self-test `scripts/test-secret-scan.sh`. E2 must bundle `secret-patterns.json` (contract in `topics/secret-scan.md`).
  - CI for Shroud: `.github/workflows/ci.yml`. `main` of Shroud is not branch-protected yet.
  - **Commits and PRs must not list Claude as author or co-author** (user rule). No `Co-Authored-By: Claude` trailer, no "Generated with Claude Code" line.
  - Remote `origin` = `github.com/shroud-labs/Shroud` (SSH, public). Ask before pushing. Shroud `main` is ahead of origin by several commits (not pushed).
  - Build Shroud: `./gradlew :app:assemblePlayDebug :app:assembleDevDebug`. Launch: `adb shell am start -n com.shroudlabs.shroud/.MainActivity`.
  - Toolchain: `topics/toolchain.md`. Template: `topics/template.md`.
  - Bot: GitHub user `shroud-bot`; its PAT lives only at `~/.config/shroud/bot_pat` on the dev Mac. Never print it.
  - Emulator: AVD `Pixel_10_Pro` (API 37). No physical device yet.
  - Never use or bundle the user's SSH keys in app code.
