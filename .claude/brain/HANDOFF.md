# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 2 Template (IN PROGRESS). Journal: `phases/phase-2-template.md`. Phase 1 is DONE (read only its "Phase summary").
- **Last finished task:** T1 Hello World KMP template. Repo `shroud-labs/shroud-template-hello` was created on GitHub (empty). Local checkout `~/AndroidStudioProjects/shroud-template-hello` has one commit that is **not pushed**; push it once the user OKs it (needed before T2). Facts in `topics/template.md`.
- **Next task:** T2 Template CI (deps: T1 DONE). Workflows in the template repo: PR check (Android assemble + iOS link on a macOS runner, plus an `xcodebuild` simulator build, the first real test of the hand-written `project.pbxproj`), Firebase App Distribution / TestFlight upload jobs with secrets from CI only, and documented branch protection. Ask the user before pushing and before changing repo settings (branch protection). Firebase/TestFlight need accounts that don't exist yet, so ask how far to go (likely: workflows gated on secrets being present).
- **Blockers:** Q9: the user still has to send the Play support question (needed before B4). Q1: the user should confirm the v1 subset proposal (needed before E4). Q3 (repo ownership) blocks P1/B2. Xcode is not installed on the dev Mac, so all iOS link/simulator checks happen in CI (T2).
- **Uncommitted work:** none in Shroud. Template: committed locally, not pushed.
- **Notes for the next session:**
  - Template build: `./gradlew :androidApp:assembleDebug`, iOS Kotlin compile `:composeApp:compileKotlinIosSimulatorArm64` (works without Xcode). Don't set `kotlin.native.ignoreDisabledTargets`: it silently skips iOS tasks.
  - CI for Shroud: `.github/workflows/ci.yml` (setup-java v6, setup-gradle v6, checkout v7). Reuse that shape for the template. `main` of Shroud is not branch-protected yet.
  - **Commits and PRs must not list Claude as author or co-author** (user rule). No `Co-Authored-By: Claude` trailer, no "Generated with Claude Code" line.
  - Remote `origin` = `github.com/shroud-labs/Shroud` (SSH, public). Ask before pushing.
  - Build Shroud: `./gradlew :app:assemblePlayDebug :app:assembleDevDebug`. Launch: `adb shell am start -n com.shroudlabs.shroud/.MainActivity`.
  - Toolchain: `topics/toolchain.md`. Template: `topics/template.md`.
  - Bot: GitHub user `shroud-bot`; its PAT lives only at `~/.config/shroud/bot_pat` on the dev Mac. Never print it.
  - Emulator: AVD `Pixel_10_Pro` (API 37). No physical device yet.
  - Never use or bundle the user's SSH keys in app code.
