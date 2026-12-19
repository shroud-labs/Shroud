# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 3 Engines (IN PROGRESS). Journal: `phases/phase-3-engines.md`. Phases 1 and 2 are DONE (read only their "Phase summary" blocks).
- **Last finished task:** E1 engine:workspace. Bootstrap from the template's GitHub source archive, `shroud.yaml` reader, checkout validation, file index. The package is user-entered. Verified on the emulator against the real template. Details: `topics/workspace.md`.
- **Next task:** E2 engine:git (deps E1, S3 DONE). Clone, session branches `shroud/<date>-<slug>`, commit, fetch, push (never force), revert, merge detection, pre-commit secret scan. Accept: instrumented test against a throwaway repo. Read `topics/git-on-android.md`, `topics/secret-scan.md`, `topics/workspace.md`. E2 also has to make the first commit of a freshly bootstrapped checkout (it has no `.git`). The bundled `secret-patterns.json` should come from the template's `security/secret-scan` branch until PR #3 merges.
- **Blockers:** Q9: the user still has to send the Play support question (needed before B4). Q1: the user should confirm the v1 subset proposal (needed before E4). Q3 (repo ownership) blocks P1/B2. Q4 (who merges). Template PRs #1 (CI) and #3 (secret scan, stacked) are still open and green; until they merge, new projects get a template `main` without CI or secret scan. Firebase/TestFlight uploads are untested. GitHub secret scanning + push protection on the template are waiting for the user's OK (`scripts/enable-secret-scanning.sh shroud-labs/shroud-template-hello`).
- **Uncommitted work:** none in Shroud. Template: the local checkout is on `security/secret-scan`, clean.
- **Notes for the next session:**
  - **Disk:** the Mac's data volume filled up during E1 (≈200 MB free), which froze the emulator and broke Gradle. ~5 GB was freed by deleting the Gradle build cache. `~/.android/avd` is 109 GB, `~/Library/Caches/Google` 11 GB: ask the user before touching them. Check `df -h ~` before long builds. The emulator was offline at the end of E1 and may need a cold boot.
  - Tests now exist: `./gradlew :engine:workspace:testDebugUnitTest` (JVM) and `:engine:workspace:connectedDebugAndroidTest` (emulator, network). The convention plugins add kotlin-test-junit + androidx.test to every library.
  - Template build: `./gradlew :androidApp:assembleDebug`, iOS Kotlin compile `:composeApp:compileKotlinIosSimulatorArm64` (works without Xcode). Building a generated checkout outside Android Studio needs `ANDROID_HOME=$HOME/Library/Android/sdk`.
  - Secret scan: `python3 scripts/secret-scan.py --all|--staged|--range A..B`; self-test `scripts/test-secret-scan.sh`. E2 must bundle `secret-patterns.json` (contract in `topics/secret-scan.md`).
  - CI for Shroud: `.github/workflows/ci.yml`. `main` of Shroud is not branch-protected yet.
  - **Commits and PRs must not list Claude as author or co-author** (user rule). No `Co-Authored-By: Claude` trailer, no "Generated with Claude Code" line.
  - Remote `origin` = `github.com/shroud-labs/Shroud` (SSH, public). Ask before pushing. Shroud `main` is ahead of origin by several commits (not pushed).
  - Build Shroud: `./gradlew :app:assemblePlayDebug :app:assembleDevDebug`. Launch: `adb shell am start -n com.shroudlabs.shroud/.MainActivity`. `am start -W` hangs if the emulator is unhealthy.
  - Toolchain: `topics/toolchain.md`. Template: `topics/template.md`.
  - Bot: GitHub user `shroud-bot`; its PAT lives only at `~/.config/shroud/bot_pat` on the dev Mac. Never print it.
  - Emulator: AVD `Pixel_10_Pro` (API 37). No physical device yet.
  - Never use or bundle the user's SSH keys in app code.
