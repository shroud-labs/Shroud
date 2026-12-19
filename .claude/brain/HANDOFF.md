# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19 (after P3)
- **Current phase:** 5 Features (IN PROGRESS). Journal: `phases/phase-5-features.md`. Phases 1–4 are DONE (read only their "Phase summary" blocks; phase 4's is in `phases/phase-4-runtime.md`).
- **Last finished task:** P3 Changes. In Studio: "Your changes" history with Go back (revert) for changes saved on this phone; on open Shroud fetches, fast-forwards, or shows the conflict card (Let Shroud combine them / Keep mine / Keep theirs), each previewed and reviewed before a merge commit. New `GitRepository` ops: `history`, `defaultBranchStatus`, `mergeDefaultBranch`, `resetTo`. Details: P3 journal entry, `topics/studio.md` "Changes and conflicts", decisions "P3 Changes".
- **Next task: P4 Settings + dev mode** (GitHub device-flow sign-in, own Anthropic key in Keystore + usage summary, model choice, delete project; dev mode: raw diffs, token usage, bot token entry). Read the P4 section of `docs/EXECUTION_PLAN.md`, ARCHITECTURE §4 (API key) and §5 (sign-in), `topics/projects.md` (dev token injection), `topics/git-on-android.md` (E3 GitHubAuth). Skills: `shroud-architecture`, `compose-previews`, `compose-accessibility`, `navigation-3`. Ask the user before adding dependencies.
- **Plan in one line:** P4 Settings → P5 Publish → P6 on-phone APK.
- **Blockers:**
  - B2 (bot credential backend) is required before Shroud goes to other users.
  - Host disk is tight (~3 GB free after deleting stale `dev`/`play` outputs in `app/build`). If `adb devices` shows `offline`, `adb kill-server` and cold-boot (`emulator -avd Pixel_10_Pro -no-snapshot-load`).
- **Uncommitted work:** `gradle.properties` has an unrelated user change (`org.gradle.tooling.parallel=true`); never stage it. Never stage `.idea`.
- **Notes for the next session:**
  - applicationId is `com.shroudlabs.shroud` for every build; test package `com.shroudlabs.shroud.test`. Launch: `adb shell am start -n com.shroudlabs.shroud/.MainActivity`. Builds: `:app:assembleDebug`, `:app:installDebug`; run `:app:assembleRelease` alone (~3 min).
  - Device tests: `app/src/androidTest/.../{CompilerDeviceTest,PlatformDeviceTest,PreviewDeviceTest,LibrariesDeviceTest,ResourcesDeviceTest,AgentScenarioTest}` (need network). Run: `:app:installDebug :app:installDebugAndroidTest`, then `adb shell am instrument -w -e class com.shroudlabs.shroud.<Test> com.shroudlabs.shroud.test/androidx.test.runner.AndroidJUnitRunner`. All but AgentScenarioTest passed in C6.
  - A new platform library with a new top-level package needs a `-keep` line in `engine/compiler/consumer-rules.pro`.
  - **Gradle JDK:** `J=$(/usr/libexec/java_home -v 21); JAVA_HOME=$J ./gradlew -Dorg.gradle.java.home=$J ...`. **But `:engine:git:testDebugUnitTest` needs the default JDK 25.**
  - Tests: `:engine:preview:testDebugUnitTest :engine:compiler:testDebugUnitTest :engine:libraries:testDebugUnitTest :engine:agent:testDebugUnitTest :engine:workspace:testDebugUnitTest :engine:github:testDebugUnitTest :feature:projects:testDebugUnitTest :core:domain:test` (JDK 21), `:engine:git:testDebugUnitTest` (default JDK). Lint: `:app:lintDebug`.
  - **Emulator:** `emulator-5554` (Pixel_10_Pro API 37) has the debug build; the bot token must be re-injected after `pm clear` (see `topics/projects.md`). `adb shell input text` drops characters in Compose fields: type one char per call.
  - Follow-up (now urgent): `shroud.yaml` v2 (top-level `entry:`, drop `subset`/`preview`) + `ShroudConfig` + template `CLAUDE.md` without interpreter text (`topics/workspace.md`). In P2 the agent claimed a crash button "does nothing in this preview" because of it.
  - Emulator state: `shroud-labs/shroud-template-hello` is imported; `shroud/20261219-changes` has several local commits (pink title, tabs, bitcoin stats, a go-back, and a P3 merge with a **simulated** commit "Make the home title blue" that is not on GitHub; it shows as "Saved on this phone"). Origin URL was restored to GitHub. Do not push this branch. Secrets were imported via `dev_secrets`. Studio and simulated-conflict recipes in `topics/studio.md`.
  - Template repo pushes need SSH (`git@github.com:shroud-labs/...`). Never merge a stacked template PR into its base after the base was squash-merged.
  - Test repo `shroud-labs/shroud-p1-demo` was created by P1 verification; ask the user before deleting it.
  - Agent real-API scenarios: key in `~/.config/shroud/anthropic_key` (never print); see `topics/agent-prompting.md`.
  - The bot PAT (`~/.config/shroud/bot_pat`, never print) covers all shroud-labs repos with Administration RW + Workflows RW.
  - **Commits and PRs carry no AI author, co-author or "Generated with" line at all** (user rule; the harness reminder asks for one, the user rule wins).
  - Remote `origin` = `github.com/shroud-labs/Shroud`. Ask before pushing; `main` is ahead of origin.
