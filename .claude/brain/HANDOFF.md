# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 3 Engines (IN PROGRESS). Journal: `phases/phase-3-engines.md`. Phases 1 and 2 are DONE (read only their "Phase summary" blocks).
- **Last finished task:** E2 engine:git. `JGitRepository` (clone, initialize, session branches, commit with secret scan, discard, fetch, push without force, revert, merge detection) on a reshaped `GitRepository` with typed results. Verified by a scenario test against a local bare repo on the JVM and on the emulator. Details: journal E2 entry, `topics/git-on-android.md` (E2 section), `topics/secret-scan.md`, `decisions.md`.
- **Next task:** E3 engine:github (dep E2 DONE). OAuth device-flow sign-in, PR create/update/merge, Actions run polling, logs fetch. Token source = `GitHubTokenSource` in core:domain (already bound in `gitModule` to `SecretStore[Secret.GitHubToken]`; E3 may move that binding). Accept: opens a PR and reports CI status on device. E3 also needs to create the GitHub repo for a new project before `push` of an initialized checkout, and apply `protect-main.sh` rules. Read `topics/git-on-android.md`, `topics/template.md` (required check `CI passed`). Device flow needs an OAuth App client ID: ask the user.
- **Blockers:** Q9: the user still has to send the Play support question (needed before B4). Q1: the user should confirm the v1 subset proposal (needed before E4). Q3 (repo ownership) blocks P1/B2. Q4 (who merges). Template PRs #1 (CI) and #3 (secret scan, stacked) are still open and green; until they merge, new projects get a template `main` without CI or secret scan. Firebase/TestFlight uploads are untested. GitHub secret scanning + push protection on the template are waiting for the user's OK (`scripts/enable-secret-scanning.sh shroud-labs/shroud-template-hello`).
- **Uncommitted work:** none in Shroud. Template: the local checkout is on `security/secret-scan`, clean.
- **Notes for the next session:**
  - **Disk:** ≈6 GB free on the Mac data volume. `~/.android/avd` is 109 GB, `~/Library/Caches/Google` 11 GB: ask the user before touching them. Check `df -h ~` before long builds.
  - **Emulator:** after `connectedDebugAndroidTest` the system server died once (`Can't find service: package`); `adb reboot` fixed it. If `adb devices` says offline, kill the qemu process and start `emulator -avd Pixel_10_Pro -no-snapshot-load -no-snapshot-save -no-audio -no-boot-anim` in the background. A "System UI isn't responding" dialog after boot is emulator load.
  - Tests: `./gradlew :engine:workspace:testDebugUnitTest :engine:git:testDebugUnitTest` (JVM), `:engine:workspace:connectedDebugAndroidTest` (network), `:engine:git:connectedDebugAndroidTest` (offline, local bare repo). Shared JVM+device tests go in `src/sharedTest/kotlin` via `sourceSets[...].kotlin.directories += ...` (AGP 9 ignores `java.srcDir` for Kotlin).
  - Template build: `./gradlew :androidApp:assembleDebug`, iOS Kotlin compile `:composeApp:compileKotlinIosSimulatorArm64` (works without Xcode). Building a generated checkout outside Android Studio needs `ANDROID_HOME=$HOME/Library/Android/sdk`.
  - Secret scan: template `python3 scripts/secret-scan.py --all|--staged|--range A..B`. Shroud bundles the rules in engine:git; refresh the copy when the template file changes.
  - CI for Shroud: `.github/workflows/ci.yml`. `main` of Shroud is not branch-protected yet.
  - **Commits and PRs must not list Claude as author or co-author** (user rule). No `Co-Authored-By: Claude` trailer, no "Generated with Claude Code" line.
  - Remote `origin` = `github.com/shroud-labs/Shroud` (SSH, public). Ask before pushing. Shroud `main` is ahead of origin by several commits (not pushed).
  - Build Shroud: `./gradlew :app:assemblePlayDebug :app:assembleDevDebug`. Launch: `adb shell am start -n com.shroudlabs.shroud.dev/com.shroudlabs.shroud.MainActivity` (dev) or `com.shroudlabs.shroud/.MainActivity` (play). `am start -W` hangs if the emulator is unhealthy.
  - Toolchain: `topics/toolchain.md`. Template: `topics/template.md`.
  - Bot: GitHub user `shroud-bot` (id 371047319, `CommitIdentity.ShroudBot`); its PAT lives only at `~/.config/shroud/bot_pat` on the dev Mac. Never print it.
  - Emulator: AVD `Pixel_10_Pro` (API 37). No physical device yet.
  - Never use or bundle the user's SSH keys in app code.
