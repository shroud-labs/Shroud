# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19 (after P4)
- **Current phase:** 5 Features (IN PROGRESS). Journal: `phases/phase-5-features.md`. Phases 1–4 are DONE (read only their "Phase summary" blocks; phase 4's is in `phases/phase-4-runtime.md`).
- **Last finished task:** P4 Settings + dev mode. New `feature:settings` (gear on Projects): Claude key check-and-save, model choice (Opus 5.5 default / Sonnet 5.5 / Fable 5.2), estimated monthly cost, GitHub device-flow sign-in, delete app, debug-only Developer section (developer mode, bot token). Agent uses the chosen model, records usage, and reports `FailureReason.ApiKeyNeeded`; Studio shows an "Add your Claude key" card and, in developer mode, tokens + raw diff on the review card. Details: P4 journal entry, `topics/settings.md`, decisions "P4 Settings + dev mode".
- **Next task: P5 Publish** (Publish screen: Publish to GitHub via bot collaborator + PR + CI + squash-merge; Create APK via CI artifact; make P1's create flow local-only). Read the P5 section of `docs/EXECUTION_PLAN.md`, ARCHITECTURE §3 (Publish) and §5 (publish, bot, Create APK), `topics/git-on-android.md` (E2/E3), `topics/projects.md`, `topics/settings.md` (signed-in login for PR credit, bot token), `topics/studio.md`. Skills: `shroud-architecture`, `compose-previews`, `compose-accessibility`, `navigation-3`. P5 needs a test repo in another GitHub account with `shroud-bot` as collaborator: ask the user for it before starting.
- **Plan in one line:** P5 Publish → P6 on-phone APK.
- **Blockers:**
  - B2 (bot credential backend) is required before Shroud goes to other users.
  - **Host disk is nearly full** (~1.3 GB free). A release build writes ~600 MB of mapping files: after checking a release build, delete `app/build/outputs/mapping/release`, `app/build/intermediates/mapping/release`, `app/build/intermediates/unmerged_obfuscation_mapping_file/release`. If `adb devices` shows `offline`, `adb kill-server` and cold-boot (`emulator -avd Pixel_10_Pro -no-snapshot-load`).
- **Uncommitted work:** `gradle.properties` has an unrelated user change (`org.gradle.tooling.parallel=true`); never stage it. Never stage `.idea`.
- **Notes for the next session:**
  - applicationId is `com.shroudlabs.shroud` for every build; test package `com.shroudlabs.shroud.test`. Launch: `adb shell am start -n com.shroudlabs.shroud/.MainActivity`. Builds: `:app:assembleDebug`, `:app:installDebug`; run `:app:assembleRelease` alone (~3 min).
  - Device tests: `app/src/androidTest/.../{CompilerDeviceTest,PlatformDeviceTest,PreviewDeviceTest,LibrariesDeviceTest,ResourcesDeviceTest,AgentScenarioTest}` (need network). Run: `:app:installDebug :app:installDebugAndroidTest`, then `adb shell am instrument -w -e class com.shroudlabs.shroud.<Test> com.shroudlabs.shroud.test/androidx.test.runner.AndroidJUnitRunner`. `engine:agent` `AgentLoopDeviceTest` passes 4/4 again (fixture fixed in P4).
  - A new platform library with a new top-level package needs a `-keep` line in `engine/compiler/consumer-rules.pro`.
  - **Gradle JDK:** `J=$(/usr/libexec/java_home -v 21); JAVA_HOME=$J ./gradlew -Dorg.gradle.java.home=$J ...`. **But `:engine:git:testDebugUnitTest` needs the default JDK 25.**
  - Tests: `:engine:preview:testDebugUnitTest :engine:compiler:testDebugUnitTest :engine:libraries:testDebugUnitTest :engine:agent:testDebugUnitTest :engine:workspace:testDebugUnitTest :engine:github:testDebugUnitTest :feature:projects:testDebugUnitTest :feature:studio:testDebugUnitTest :core:data:testDebugUnitTest :core:domain:test` (JDK 21), `:engine:git:testDebugUnitTest` (default JDK). Lint: `:app:lintDebug`.
  - **Emulator:** `emulator-5554` (Pixel_10_Pro API 37) has the P4 debug build; the Anthropic key is saved (entered through Settings), developer mode is ON, the bot token is saved. Tap helper and key-typing recipe in `topics/settings.md`. `adb shell input text` drops characters in Compose fields: type one char per call.
  - Follow-up (now urgent): `shroud.yaml` v2 (top-level `entry:`, drop `subset`/`preview`) + `ShroudConfig` + template `CLAUDE.md` without interpreter text (`topics/workspace.md`).
  - Emulator project state: `shroud-labs/shroud-template-hello` imported; `shroud/20261219-changes` has several local commits (incl. a **simulated** P3 merge "Make the home title blue" not on GitHub). Do not push this branch. The P4 verification change was discarded with Go back.
  - Template repo pushes need SSH (`git@github.com:shroud-labs/...`). Never merge a stacked template PR into its base after the base was squash-merged.
  - Test repo `shroud-labs/shroud-p1-demo` was created by P1 verification; ask the user before deleting it.
  - Agent real-API scenarios: key in `~/.config/shroud/anthropic_key` (never print); see `topics/agent-prompting.md`.
  - The bot PAT (`~/.config/shroud/bot_pat`, never print) covers all shroud-labs repos with Administration RW + Workflows RW.
  - **Commits and PRs carry no AI author, co-author or "Generated with" line at all** (user rule; the harness reminder asks for one, the user rule wins).
  - Remote `origin` = `github.com/shroud-labs/Shroud`. Ask before pushing; `main` is ahead of origin.
