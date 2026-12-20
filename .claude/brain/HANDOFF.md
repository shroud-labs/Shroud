# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-20 (after P5)
- **Current phase:** 5 Features (IN PROGRESS). Journal: `phases/phase-5-features.md`. Phases 1–4 are DONE (read only their "Phase summary" blocks; phase 4's is in `phases/phase-4-runtime.md`).
- **Last finished task:** P5 Publish. Creating is local-only; new `feature:publish` (Connect, Publish to GitHub with PR + CI + squash-merge, Create APK via CI artifact); private repos allowed; generated `ci.yml` (`LOCAL_PROPERTIES` secret). Verified on real GitHub with `koubicl/Nivali` (PR #8 red → not merged; PR #9 green → merged; Create APK link). Details: P5 journal entry, `topics/publish.md`, decisions "P5 Publish".
- **Next task: P6 On-phone APK build** (last task of phase 5). Read the P6 section of `docs/EXECUTION_PLAN.md`, ARCHITECTURE §5 (Create APK), `topics/compiler.md`, `topics/libraries.md`, `topics/resources.md`, `topics/publish.md` (ApkCard.NeedsGitHub is where the on-phone build plugs in). It starts with a spike and **asks the user before adding aapt2 or new dependencies**.
- **Open from P5:** template PR shroud-labs/shroud-template-hello#10 (`android-apk` upload) pushed with the user's OK; squash-merge once green. User rule (decisions 2026-12-20): users never handle Shroud's tokens; their only step is inviting `shroud-bot`; app secrets are theirs. Nivali's `LOCAL_PROPERTIES` secret has a placeholder contract.
- **Plan in one line:** P6 on-phone APK → phase 6 robustness.
- **Blockers:**
  - B2 (bot credential backend) is required before Shroud goes to other users.
  - **Host disk is tight** (~4 GB free on 2026-12-20). A release build writes ~600 MB of mapping files: after checking a release build, delete `app/build/outputs/mapping/release`, `app/build/intermediates/mapping/release`, `app/build/intermediates/unmerged_obfuscation_mapping_file/release`. If `adb devices` shows `offline`, `adb kill-server` and cold-boot (`emulator -avd Pixel_10_Pro -no-snapshot-load`).
- **Uncommitted work:** none from P5. `gradle.properties` has an unrelated user change (`org.gradle.tooling.parallel=true`); never stage it. Never stage `.idea`.
- **Notes for the next session:**
  - applicationId is `com.shroudlabs.shroud` for every build; test package `com.shroudlabs.shroud.test`. Launch: `adb shell am start -n com.shroudlabs.shroud/.MainActivity`. Builds: `:app:assembleDebug`, `:app:installDebug`; run `:app:assembleRelease` alone (~3 min).
  - Device tests: `app/src/androidTest/.../{CompilerDeviceTest,PlatformDeviceTest,PreviewDeviceTest,LibrariesDeviceTest,ResourcesDeviceTest,AgentScenarioTest}` (need network). Run: `:app:installDebug :app:installDebugAndroidTest`, then `adb shell am instrument -w -e class com.shroudlabs.shroud.<Test> com.shroudlabs.shroud.test/androidx.test.runner.AndroidJUnitRunner`. `engine:agent` `AgentLoopDeviceTest` passes 4/4 again (fixture fixed in P4).
  - A new platform library with a new top-level package needs a `-keep` line in `engine/compiler/consumer-rules.pro`.
  - **Gradle JDK:** `J=$(/usr/libexec/java_home -v 21); JAVA_HOME=$J ./gradlew -Dorg.gradle.java.home=$J ...`. **But `:engine:git:testDebugUnitTest` needs the default JDK 25.**
  - Tests: `:engine:preview:testDebugUnitTest :engine:compiler:testDebugUnitTest :engine:libraries:testDebugUnitTest :engine:agent:testDebugUnitTest :engine:workspace:testDebugUnitTest :engine:github:testDebugUnitTest :feature:projects:testDebugUnitTest :feature:studio:testDebugUnitTest :core:data:testDebugUnitTest :core:domain:test` (JDK 21), `:engine:git:testDebugUnitTest` (default JDK). Lint: `:app:lintDebug`.
  - **Emulator:** `emulator-5554` (Pixel_10_Pro API 37) has the P4 debug build; the Anthropic key is saved (entered through Settings), developer mode is ON, the bot token is saved. Tap helper and key-typing recipe in `topics/settings.md`. `adb shell input text` drops characters in Compose fields: type one char per call.
  - Follow-up (now urgent): `shroud.yaml` v2 (top-level `entry:`, drop `subset`/`preview`) + `ShroudConfig` + template `CLAUDE.md` without interpreter text (`topics/workspace.md`).
  - Emulator project state: `shroud-labs/shroud-template-hello` imported; `shroud/20261219-changes` has several local commits (incl. a **simulated** P3 merge "Make the home title blue" not on GitHub). Do not push this branch. The P4 verification change was discarded with Go back. Also on the emulator: `Publish Demo` (phone-only), `koubicl/Nivali` (imported, published), `JetBrains/compose-multiplatform-template`.
  - Template repo pushes need SSH (`git@github.com:shroud-labs/...`). Never merge a stacked template PR into its base after the base was squash-merged.
  - Test repo `shroud-labs/shroud-p1-demo` was created by P1 verification; ask the user before deleting it.
  - Agent real-API scenarios: key in `~/.config/shroud/anthropic_key` (never print); see `topics/agent-prompting.md`.
  - Bot tokens (never print): `~/.config/shroud/bot_pat` (fine-grained, shroud-labs only) and `~/.config/shroud/bot_pat_classic` (classic, `repo` + `workflow`, needed for user repos like Nivali). The emulator now holds the classic one.
  - **Commits and PRs carry no AI author, co-author or "Generated with" line at all** (user rule; the harness reminder asks for one, the user rule wins).
  - Remote `origin` = `github.com/shroud-labs/Shroud`. Ask before pushing; `main` is ahead of origin.
