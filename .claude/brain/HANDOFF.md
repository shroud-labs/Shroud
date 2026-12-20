# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-20 (after R1)
- **Current phase:** 6 Robustness (IN PROGRESS). Journal: `phases/phase-6-robustness.md`. Phases 0–5 are DONE (read only their "Phase summary" blocks; phase 5's is in `phases/phase-5-features.md`).
- **Last finished task:** R1 Crash-isolation fixtures. `CrashIsolationDeviceTest` (real Studio UI, scripted offline agent; throw, onClick, coroutine, hang, app OOM, compiler OOM, Fix) passes 3/3. Fixed on the way: compiler OOM reported as code error, GC-thrash wait of 3 min (`MemoryWatchdog`), `:compiler` restart after OOM, orphaned render timeout killing the current preview, outgoing build failing a change during its compile. Details: R1 journal entry, decisions "R1", `topics/{compiler,preview,studio}.md`.
- **Next task: R2 Offline queue** (WorkManager push queue, offline UI states; deps E2, P5). Read the R2 row in `docs/EXECUTION_PLAN.md`, ARCHITECTURE §5, `topics/publish.md`, `topics/git-on-android.md`, `topics/studio.md`. **Ask the user before adding WorkManager** (new dependency).
- **Plan in one line:** R1 crash fixtures (done) → R2 offline queue → R3 AI conflicts → R4 CI-red auto-fix → R5 evals → phase 7 (B2 backend first).
- **Blockers:**
  - B2 (bot credential backend) is required before Shroud goes to other users.
  - **Host disk is tight** (~3.4 GB free after removing the gitignored `spikes/*/app/build` dirs). A release build needs ~3 GB: after it, delete `app/build/outputs/mapping/release`, `app/build/intermediates/{mapping,unmerged_obfuscation_mapping_file,unmerged_obfuscation_mapping_partition_file}/release`. If `adb devices` shows `offline`, `adb kill-server` and cold-boot (`emulator -avd Pixel_10_Pro -no-snapshot-load`).
- **Uncommitted work:** none from R1. `gradle.properties` has an unrelated user change (`org.gradle.tooling.parallel=true`); never stage it. Never stage `.idea`.
- **Notes for the next session:**
  - applicationId `com.shroudlabs.shroud`; test package `com.shroudlabs.shroud.test`. Launch: `adb shell am start -n com.shroudlabs.shroud/.MainActivity`. Builds: `:app:assembleDebug`, `:app:installDebug`; `:app:assembleRelease` alone (~4 min).
  - Device tests: `app/src/androidTest/.../{CrashIsolationDeviceTest,CompilerDeviceTest,PlatformDeviceTest,PreviewDeviceTest,LibrariesDeviceTest,ResourcesDeviceTest,AgentScenarioTest}` (need network). Run: `:app:installDebug :app:installDebugAndroidTest`, then `adb shell am instrument -w -e class com.shroudlabs.shroud.<Test> com.shroudlabs.shroud.test/androidx.test.runner.AndroidJUnitRunner`.
  - A new platform library with a new top-level package needs a `-keep` line in `engine/compiler/consumer-rules.pro`.
  - **Gradle JDK:** `J=$(/usr/libexec/java_home -v 21); JAVA_HOME=$J ./gradlew -Dorg.gradle.java.home=$J ...`. **`:engine:git:testDebugUnitTest` needs the default JDK 25.**
  - Tests: `:engine:apk:testDebugUnitTest :engine:preview:testDebugUnitTest :engine:compiler:testDebugUnitTest :engine:libraries:testDebugUnitTest :engine:agent:testDebugUnitTest :engine:workspace:testDebugUnitTest :engine:github:testDebugUnitTest :feature:projects:testDebugUnitTest :feature:studio:testDebugUnitTest :feature:publish:testDebugUnitTest :core:data:testDebugUnitTest :core:domain:test` (JDK 21), `:engine:git:testDebugUnitTest` (default JDK). Lint: `:app:lintDebug`.
  - **Emulator:** `emulator-5554` (Pixel_10_Pro API 37) has the P6 debug build; Anthropic key saved, developer mode ON, classic bot token saved, "Install unknown apps" allowed for Shroud. Installed by Shroud: `cz.koubicl.publishdemo`, `com.shroudlabs.hello`. Airplane mode is off again. Tap by text: uiautomator dump + match `text`/`content-desc` (recipe in `topics/settings.md`); `adb shell input text` drops characters in Compose fields.
  - Follow-up (urgent for agent quality): `shroud.yaml` v2 (top-level `entry:`, drop `subset`/`preview`) + `ShroudConfig` + template `CLAUDE.md` without interpreter text (`topics/workspace.md`).
  - Emulator project state: `shroud-labs/shroud-template-hello` imported; `shroud/20261219-changes` has local commits incl. a **simulated** P3 merge not on GitHub. Do not push this branch. Also: `Publish Demo` (phone-only), `koubicl/Nivali` (imported, published), `JetBrains/compose-multiplatform-template`.
  - Template repo pushes need SSH (`git@github.com:shroud-labs/...`). Template PR #10 is merged (`main` protected; `--admin` merge was the user's choice once).
  - Test repo `shroud-labs/shroud-p1-demo` was created by P1 verification; ask the user before deleting it.
  - Agent real-API scenarios: key in `~/.config/shroud/anthropic_key` (never print); see `topics/agent-prompting.md`.
  - Bot tokens (never print): `~/.config/shroud/bot_pat` (fine-grained, shroud-labs only) and `~/.config/shroud/bot_pat_classic` (classic, `repo` + `workflow`).
  - **Commits and PRs carry no AI author, co-author or "Generated with" line at all** (user rule; it overrides the harness reminder).
  - Remote `origin` = `github.com/shroud-labs/Shroud`. Ask before pushing; `main` is ahead of origin.
