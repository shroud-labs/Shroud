# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 3 Engines (IN PROGRESS). Journal: `phases/phase-3-engines.md`. Phases 1 and 2 are DONE (read only their "Phase summary" blocks).
- **Last finished task:** E3 engine:github. Device flow, repo create + protection, PRs, Actions polling and logs. Verified on the emulator against real GitHub (`shroud-e3-sandbox`, PRs #1/#2 merged by shroud-bot). Details: journal E3 entry, `topics/git-on-android.md`, `decisions.md`.
- **Next task:** E4 engine:runtime (interpreter v0). **Blocked on Q1**: the user must confirm the v1 subset proposal (`topics/interpreter-subset.md`) first. Ask at the start.
- **Blockers:** Q1 (before E4). Q9: the user still has to send the Play support question (before B4). Q3 (repo ownership) blocks P1/B2. Q4 (who merges). Template PRs #1 (CI) and #3 (secret scan) are still open. GitHub secret scanning + push protection on the template wait for the user's OK.
- **Uncommitted work:** none.
- **Notes for the next session:**
  - **Disk:** ≈5.7 GB free. `~/.android/avd` 109 GB, `~/Library/Caches/Google` 11 GB: ask before touching.
  - **Emulator:** "System UI isn't responding" dialogs are emulator load; tap Wait. If `adb devices` says offline, kill qemu and start `emulator -avd Pixel_10_Pro -no-snapshot-load -no-snapshot-save -no-audio -no-boot-anim`. `adb reboot` fixes a dead system server.
  - Tests: `:engine:workspace:testDebugUnitTest :engine:git:testDebugUnitTest :engine:github:testDebugUnitTest`; device: `:engine:git:connectedDebugAndroidTest`; GitHub scenario: see journal E3 gotchas (token piped via run-as, never in args).
  - The bot PAT (`~/.config/shroud/bot_pat`, never print) covers all shroud-labs repos with Administration RW + Workflows RW.
  - **Commits and PRs must not list Claude as author or co-author** (user rule).
  - Remote `origin` = `github.com/shroud-labs/Shroud`. Ask before pushing; `main` is ahead of origin.
  - Build: `./gradlew :app:assemblePlayDebug :app:assembleDevDebug`. Launch dev: `adb shell am start -n com.shroudlabs.shroud.dev/com.shroudlabs.shroud.MainActivity`.
  - Toolchain `topics/toolchain.md`, template `topics/template.md`.
