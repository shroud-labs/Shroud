# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 3 Engines (IN PROGRESS). Journal: `phases/phase-3-engines.md`. Phases 1 and 2 are DONE (read only their "Phase summary" blocks).
- **Last finished task:** E5 engine:agent. `AnthropicCodeAgent` (`anthropic-java` 3.17.0, Opus 5.5, streaming, cached prefix, manual tool loop, `finish` tool, 3-attempt fix loop). 13 unit + 4 scripted device tests; 7 real-API scenarios pass on the emulator (3 of them need template PR #5). Details: journal E5 entry, `topics/agent-prompting.md`, `decisions.md`.
- **Next task:** E6 engine:voice (`SpeechRecognizer` wrapper, Flow of partial/final transcripts, permission handling; skill `android-permissions-security`; accept: live Czech and English transcripts on device). Last task of phase 3: after it, write the phase summary and ask the user to `/clear`.
- **Blockers:** Q9: the user still has to send the Play support question (before B4). Q3 (repo ownership) blocks P1/B2. Q4 (who merges). Template PRs #1 (CI), #3 (secret scan) and #5 (preview subset 1, needed so the agent styles text and uses text fields in previewed files) are open. GitHub secret scanning + push protection on the template wait for the user's OK.
- **Uncommitted work:** `gradle.properties` has an unrelated user change (`org.gradle.tooling.parallel=true`); never stage it.
- **Notes for the next session:**
  - **Gradle JDK:** run Gradle with `-Dorg.gradle.java.home="$(/usr/libexec/java_home -v 21)"` (`~/.gradle/gradle.properties` pins Studio's JBR 25).
  - **Disk:** ≈4.9 GB free. `~/.android/avd` 109 GB, `~/Library/Caches/Google` 11 GB: ask before touching.
  - **Emulator:** `emulator-5554` (Pixel_10_Pro API 37). "System UI isn't responding" dialogs are emulator load; tap Wait. If `adb devices` says offline, kill qemu and start `emulator -avd Pixel_10_Pro -no-snapshot-load -no-snapshot-save -no-audio -no-boot-anim`. `adb reboot` fixes a dead system server.
  - Agent real-API scenarios: key in `~/.config/shroud/anthropic_key` (never print); see `topics/agent-prompting.md` "Running the real scenarios".
  - Tests: `:engine:agent:testDebugUnitTest :engine:workspace:testDebugUnitTest :engine:git:testDebugUnitTest :engine:github:testDebugUnitTest :engine:runtime:testDebugUnitTest`; device: `:engine:agent:connectedDebugAndroidTest` (scripted; real scenarios skip without a key), `:engine:git:connectedDebugAndroidTest :engine:runtime:connectedDebugAndroidTest` (results XML in `build/outputs/androidTest-results/connected/debug/`); GitHub scenario: see journal E3 gotchas (token piped via run-as, never in args).
  - The bot PAT (`~/.config/shroud/bot_pat`, never print) covers all shroud-labs repos with Administration RW + Workflows RW.
  - **Commits and PRs carry no AI author or co-author trailer at all** (user rule).
  - Remote `origin` = `github.com/shroud-labs/Shroud`. Ask before pushing; `main` is ahead of origin.
  - Build: `./gradlew :app:assemblePlayDebug :app:assembleDevDebug`. Launch dev: `adb shell am start -n com.shroudlabs.shroud.dev/com.shroudlabs.shroud.MainActivity`.
  - Toolchain `topics/toolchain.md`, template `topics/template.md`.
