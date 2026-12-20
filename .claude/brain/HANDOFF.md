# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-20 (after R2)
- **Current phase:** 6 Robustness (IN PROGRESS). Journal: `phases/phase-6-robustness.md`. Phases 0–5 are DONE (read only their "Phase summary" blocks; phase 5's is in `phases/phase-5-features.md`).
- **Last finished task:** R2 Offline queue. Offline/GitHub-busy publishes are queued in WorkManager (`PublishQueue`, `PublishWorker`, Koin `workerOf`) and run by themselves when online, also after process death; Publish card "Waiting for the internet…" + "Don't publish"; Studio offline states (Send/mic/Fix/Try again/Combine hidden, explanatory line). Details: R2 journal entry, decisions "R2", `topics/{publish,studio}.md`.
- **Next task: R3 AI conflict resolution** (preview + confirm; deps P3, E5). Read the R3 row in `docs/EXECUTION_PLAN.md`, ARCHITECTURE §4–5, `topics/studio.md` (Changes and conflicts), `topics/git-on-android.md` (Sync ops), `topics/agent-prompting.md`. Note: P3 already built a Combine flow with the agent; R3 should start by checking what is missing against the acceptance criterion.
- **Plan in one line:** R1 crash fixtures (done) → R2 offline queue (done) → R3 AI conflicts → R4 CI-red auto-fix → R5 evals → phase 7 (B2 backend first).
- **Blockers:**
  - B2 (bot credential backend) is required before Shroud goes to other users.
  - **Host disk is tight** (~4 GB free). A release build needs ~3 GB: after it, delete `app/build/outputs/mapping/release`, `app/build/intermediates/{mapping,unmerged_obfuscation_mapping_file,unmerged_obfuscation_mapping_partition_file}/release`. If `adb devices` shows `offline`, `adb kill-server` and cold-boot (`emulator -avd Pixel_10_Pro -no-snapshot-load`).
- **Uncommitted work:** none from R2. `gradle.properties` has an unrelated user change (`org.gradle.tooling.parallel=true`); never stage it. Never stage `.idea`.
- **Notes for the next session:**
  - applicationId `com.shroudlabs.shroud`; test package `com.shroudlabs.shroud.test`. Launch: `adb shell am start -n com.shroudlabs.shroud/.MainActivity`. Builds: `:app:assembleDebug`, `:app:installDebug`; `:app:assembleRelease` alone (~4 min). R8 release with WorkManager not yet built.
  - Device tests: `app/src/androidTest/.../{CrashIsolationDeviceTest,CompilerDeviceTest,PlatformDeviceTest,PreviewDeviceTest,LibrariesDeviceTest,ResourcesDeviceTest,AgentScenarioTest}` (need network). Run: `:app:installDebug :app:installDebugAndroidTest`, then `adb shell am instrument -w -e class com.shroudlabs.shroud.<Test> com.shroudlabs.shroud.test/androidx.test.runner.AndroidJUnitRunner`. Force-stop `com.shroudlabs.shroud.test` afterwards (a stale one was found alive).
  - A new platform library with a new top-level package needs a `-keep` line in `engine/compiler/consumer-rules.pro`.
  - **Gradle JDK:** `J=$(/usr/libexec/java_home -v 21); JAVA_HOME=$J ./gradlew -Dorg.gradle.java.home=$J ...`. **`:engine:git:testDebugUnitTest` needs the default JDK 25.**
  - Tests: `:engine:apk:testDebugUnitTest :engine:preview:testDebugUnitTest :engine:compiler:testDebugUnitTest :engine:libraries:testDebugUnitTest :engine:agent:testDebugUnitTest :engine:workspace:testDebugUnitTest :engine:github:testDebugUnitTest :feature:projects:testDebugUnitTest :feature:studio:testDebugUnitTest :feature:publish:testDebugUnitTest :core:data:testDebugUnitTest :core:domain:test` (JDK 21), `:engine:git:testDebugUnitTest` (default JDK). Lint: `:app:lintDebug`.
  - **Emulator:** `emulator-5554` (Pixel_10_Pro API 37) has the R2 debug build; Anthropic key saved, developer mode ON, classic bot token saved, "Install unknown apps" allowed. Airplane mode is **off**. Airplane: `adb shell cmd connectivity airplane-mode enable|disable`. Tap by text: uiautomator dump + match `text`/`content-desc`, **with a timeout** (dump hangs in Studio sometimes). Studio cloud icon at (892,252), history at (783,252). `adb shell input text` drops characters in Compose fields: type word by word with `KEYCODE_SPACE`.
  - ANR dialogs on cold start under host load are a starved main thread; read the trace with `adb shell dumpsys dropbox --print data_app_anr`.
  - Follow-up (urgent for agent quality): `shroud.yaml` v2 (top-level `entry:`, drop `subset`/`preview`) + `ShroudConfig` + template `CLAUDE.md` without interpreter text (`topics/workspace.md`). JetBrains' `compose-multiplatform-template` has no `shroud.yaml`, so the agent refuses it with a misleading "check your internet" card.
  - Emulator project state: `shroud-labs/shroud-template-hello` imported, session `shroud/20261219-changes-2` has two R2 local commits (blue greeting + its revert, net no change); `shroud/20261219-changes` has a **simulated** P3 merge. Do not push these branches. Also: `Publish Demo` (phone-only), `koubicl/Nivali` (published, nothing new), `JetBrains/compose-multiplatform-template`.
  - Template repo pushes need SSH (`git@github.com:shroud-labs/...`). `main` is protected.
  - Test repo `shroud-labs/shroud-p1-demo` was created by P1 verification; ask the user before deleting it.
  - Agent real-API scenarios: key in `~/.config/shroud/anthropic_key` (never print); see `topics/agent-prompting.md`.
  - Bot tokens (never print): `~/.config/shroud/bot_pat` (fine-grained, shroud-labs only) and `~/.config/shroud/bot_pat_classic` (classic, `repo` + `workflow`).
  - **Commits and PRs carry no AI author, co-author or "Generated with" line at all** (user rule; it overrides the harness reminder).
  - Remote `origin` = `github.com/shroud-labs/Shroud`. Ask before pushing; `main` is ahead of origin.
