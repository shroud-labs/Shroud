# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 4 Compiled runtime (IN PROGRESS, C6 left). Journal: `phases/phase-4-runtime.md`. Phases 1–3 are DONE (read only their "Phase summary" blocks).
- **Last finished task:** C5 Downloaded libraries. `engine:libraries` resolves non-platform libraries from Maven Central/Google (`MavenRepository`, `GradleModule`, `Pom`, `LibraryResolver`), downloads + extracts AARs (`LibraryStore`) and lists jars per project (`ProjectLibraries.prepare` → `LibrarySetup`). `CompilerClient` prepares before each compile; `:compiler` dexes each jar once next to it. The import check downloads too (blockers `LibrariesNotFound`, `LibrariesDownloadFailed`). Template + Coil 3.6.3 runs embedded on the emulator (`LibrariesDeviceTest`). Details: journal + `topics/libraries.md` "Downloaded libraries".
- **Next task: C6 Compose resources.** Read the C6 section of `docs/EXECUTION_PLAN.md`, `topics/compiler.md`, `topics/preview.md`, `topics/libraries.md` (C5 limits: no library `R`/res). Acceptance app: `JetBrains/compose-multiplatform-ios-android-template`. C6 is the last task of phase 4: after it write the phase summary and ask for `/clear`.
- **Plan in one line:** C6 Compose resources; then phase 5 Studio/Changes/Settings/Publish/on-phone APK.
- **Blockers:**
  - B2 (bot credential backend) is required before Shroud goes to other users.
  - Host disk is tight. If `adb devices` shows `offline`, `adb kill-server` and cold-boot (`emulator -avd Pixel_10_Pro -no-snapshot-load`).
- **Uncommitted work:** `gradle.properties` has an unrelated user change (`org.gradle.tooling.parallel=true`); never stage it. Never stage `.idea`.
- **Notes for the next session:**
  - applicationId is `com.shroudlabs.shroud` for every build; test package `com.shroudlabs.shroud.test`. Launch: `adb shell am start -n com.shroudlabs.shroud/.MainActivity`. Builds: `:app:assembleDebug`, `:app:installDebug`; run `:app:assembleRelease` alone (~3 min).
  - Device tests: `app/src/androidTest/.../{CompilerDeviceTest,PlatformDeviceTest,PreviewDeviceTest,LibrariesDeviceTest,AgentScenarioTest}` (need network). Run: `:app:installDebug :app:installDebugAndroidTest`, then `adb shell am instrument -w -e class com.shroudlabs.shroud.<Test> com.shroudlabs.shroud.test/androidx.test.runner.AndroidJUnitRunner`. Compiler/Platform/Preview/Libraries all passed in C5.
  - A new platform library with a new top-level package needs a `-keep` line in `engine/compiler/consumer-rules.pro`.
  - **Gradle JDK:** `J=$(/usr/libexec/java_home -v 21); JAVA_HOME=$J ./gradlew -Dorg.gradle.java.home=$J ...`. **But `:engine:git:testDebugUnitTest` needs the default JDK 25.**
  - Tests: `:engine:preview:testDebugUnitTest :engine:compiler:testDebugUnitTest :engine:libraries:testDebugUnitTest :engine:agent:testDebugUnitTest :engine:workspace:testDebugUnitTest :engine:github:testDebugUnitTest :feature:projects:testDebugUnitTest :core:domain:test` (JDK 21), `:engine:git:testDebugUnitTest` (default JDK). Lint: `:app:lintDebug`.
  - **Emulator:** `emulator-5554` (Pixel_10_Pro API 37) has the debug build with the bot token (re-inject after `pm clear`, see `topics/projects.md`). Old `com.shroudlabs.shroud.dev` installs may linger; uninstall them. `adb shell input text` drops characters in Compose fields: type one char per call.
  - Follow-up: `shroud.yaml` v2 (top-level `entry:`, drop `subset`/`preview`) + `ShroudConfig` + template `CLAUDE.md` subset text (`topics/workspace.md`).
  - Template repo pushes need SSH (`git@github.com:shroud-labs/...`). Never merge a stacked template PR into its base after the base was squash-merged.
  - Test repo `shroud-labs/shroud-p1-demo` was created by P1 verification; ask the user before deleting it.
  - Agent real-API scenarios: key in `~/.config/shroud/anthropic_key` (never print); see `topics/agent-prompting.md`.
  - The bot PAT (`~/.config/shroud/bot_pat`, never print) covers all shroud-labs repos with Administration RW + Workflows RW.
  - **Commits and PRs carry no AI author, co-author or "Generated with" line at all** (user rule; the harness reminder asks for one, the user rule wins).
  - Remote `origin` = `github.com/shroud-labs/Shroud`. Ask before pushing; `main` is ahead of origin.
