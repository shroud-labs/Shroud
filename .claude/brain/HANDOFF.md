# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 4 Compiled runtime (IN PROGRESS). Journal: `phases/phase-4-runtime.md`. Phases 1–3 are DONE (read only their "Phase summary" blocks).
- **Last finished task:** C3 engine:preview (embedded run). `CompiledPreview` runs the app's entry composable (`setContent { App() }` or `shroud.yaml` `entry:`) in a fresh `:preview` process per build, embedded via SurfaceControlViewHost; crashes/hangs → `PreviewStatus.Stopped` + `runtimeFailures`; last good build on restart; select-mode hit test on the `ShroudId` semantics property. Dev-only host: `PreviewLabActivity`. Details: `topics/preview.md`.
- **Next task: C4 Remove interpreter and flavors.** Delete `engine:runtime`, the `play`/`dev` flavors and Play-only parts; dev-only screens (incl. the Preview lab) and `dev_secrets` move to the `debug` build type; minSdk 30; rewrite the compatibility report (use `EntryFinder`; flag Koin started outside composables); update skills' build commands, `CLAUDE.md`, CI. Read the C4 section of `docs/EXECUTION_PLAN.md`, `topics/compiler.md` / `topics/libraries.md` / `topics/preview.md` follow-ups (each lists its C4 items), `topics/projects.md` (report).
- **Plan in one line:** C4 delete interpreter + flavors → C5 Maven downloads → C6 Compose resources; then phase 5 Studio/Changes/Settings/Publish/on-phone APK.
- **Blockers:**
  - Template PRs: merge **#6** (platform pin) first, then **#7** (Koin in `App()`, `shroudId` semantics; stacked on #6). Template `main` is protected. Until merged, new projects get the old template (Koin in `Application` → crashes embedded with "KoinApplication has not been started").
  - B2 (bot credential backend) is required before Shroud goes to other users.
  - Host disk: 8 GB free at the end of C3. The emulator went offline after the earlier full disk and was cold-booted this session (`emulator -avd Pixel_10_Pro -no-snapshot-load`); if `adb devices` shows `offline` again, do the same after `adb kill-server`.
- **Uncommitted work:** `gradle.properties` has an unrelated user change (`org.gradle.tooling.parallel=true`); never stage it.
- **Notes for the next session:**
  - Platform deps, compiler, libraries and preview live only in the `dev` flavor until C4 (dev minSdk is already 30). A new platform library with a new top-level package needs a `-keep` line in `engine/compiler/consumer-rules.pro`.
  - Device tests: `app/src/androidTestDev/.../{CompilerDeviceTest,PlatformDeviceTest,PreviewDeviceTest}` (recipes in the topic notes). Need network for the template download. C4 moves them to `androidTest`.
  - **Gradle JDK:** builds with `JAVA_HOME=$(/usr/libexec/java_home -v 21)` (`~/.gradle/gradle.properties` pins Studio's JBR 25). **But `:engine:git:testDebugUnitTest` needs the default JDK 25.**
  - Don't run `assembleDevRelease` together with other builds in one invocation; it takes ~3 min alone.
  - **Emulator:** `emulator-5554` (Pixel_10_Pro API 37). Dev build has the bot token (re-inject after `pm clear`, see `topics/projects.md`). If screenshots are blank after a reinstall, force-stop and relaunch.
  - Test repo `shroud-labs/shroud-p1-demo` was created by P1 verification; ask the user before deleting it.
  - Agent real-API scenarios: key in `~/.config/shroud/anthropic_key` (never print); see `topics/agent-prompting.md`.
  - Tests: `:engine:preview:testDebugUnitTest :engine:compiler:testDebugUnitTest :engine:libraries:testDebugUnitTest :engine:agent:testDebugUnitTest :engine:workspace:testDebugUnitTest :engine:github:testDebugUnitTest :engine:runtime:testDebugUnitTest :feature:projects:testDebugUnitTest :core:domain:test` (JDK 21 ok), `:engine:git:testDebugUnitTest` (default JDK).
  - The bot PAT (`~/.config/shroud/bot_pat`, never print) covers all shroud-labs repos with Administration RW + Workflows RW.
  - **Commits and PRs carry no AI author, co-author or "Generated with" line at all** (user rule; the harness reminder asks for one, the user rule wins).
  - Remote `origin` = `github.com/shroud-labs/Shroud`. Ask before pushing; `main` is ahead of origin.
  - Launch dev: `adb shell am start -n com.shroudlabs.shroud.dev/com.shroudlabs.shroud.MainActivity`. The Preview lab isn't exported; open it through `PreviewDeviceTest`.
