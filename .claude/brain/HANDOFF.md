# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 4 Compiled runtime (IN PROGRESS). Journal: `phases/phase-4-runtime.md`. Phases 1–3 are DONE (read only their "Phase summary" blocks).
- **Last finished task:** C2 Platform library set. `gradle/platform.versions.toml` (catalog `shroudPlatform`) is the platform; the dev flavor depends on it, the toolchain ships only its resolved closure plus the Compose and serialization kotlinc plugins and `platform.json`; `engine:libraries` reads the manifest. Sample app (Ktor + Koin + ViewModel + Nav3 + `@Serializable`) compiles on the emulator. Details: `topics/libraries.md`.
- **Next task: C3 engine:preview (embedded run).** `CompiledPreview` as `PreviewEngine`, `:preview` process + `SurfaceControlViewHost`, entry composable, crash report + heartbeat, last-good dex, `shroudId` hit test. Read `topics/compiled-preview.md` (S4 pipeline, ART gotchas), `topics/compiler.md` (dex as file paths: read the bytes before the next compile), `topics/libraries.md`. ARCHITECTURE §1b-B, §3. Skills: `edge-to-edge`, `jetpack-compose-performance`. The C2 sample in `app/src/androidTestDev/assets/platform-sample` is a good second fixture (Ktor, Koin, Nav3).
- **Plan in one line:** C3 embedded `:preview` → C4 delete interpreter + flavors → C5 Maven downloads → C6 Compose resources; then phase 5 Studio/Changes/Settings/Publish/on-phone APK.
- **Blockers:**
  - **Host disk nearly full** (≈4 GB free after cleanup; it hit 138 MB during the C2 release build). A dev release build plus debug builds needs several GB. **The emulator/adb hung while the disk was full and `adb reboot` did not come back**: the user has to restart the emulator (cold boot) before device work. Ask before touching `~/.android/avd` (109 GB) or `~/Library/Caches/Google` (11 GB).
  - Template PR #6 (pin platform) is open; merge it (template `main` is protected). Template PR #3 (secret scan) state unknown: it no longer shows as open.
  - B2 (bot credential backend) is required before Shroud goes to other users.
- **Uncommitted work:** `gradle.properties` has an unrelated user change (`org.gradle.tooling.parallel=true`); never stage it.
- **Notes for the next session:**
  - Platform deps, compiler and libraries live only in the `dev` flavor until C4 (the toolchain plugin adds `shroudPlatform` to `devImplementation`). A new platform library with a new top-level package needs a `-keep` line in `engine/compiler/consumer-rules.pro`, or the toolchain task fails the build.
  - Device tests: `app/src/androidTestDev/.../{CompilerDeviceTest,PlatformDeviceTest}` (recipes in `topics/compiler.md`, `topics/libraries.md`). Need network for the template download.
  - **Gradle JDK:** builds with `JAVA_HOME=$(/usr/libexec/java_home -v 21)` (`~/.gradle/gradle.properties` pins Studio's JBR 25). **But `:engine:git:testDebugUnitTest` needs the default JDK 25** (JGit 8 class files).
  - Don't run `assembleDevRelease` together with other builds in one invocation (R8 failed once, likely memory/disk); it takes ~3 min alone.
  - **Emulator:** `emulator-5554` (Pixel_10_Pro API 37). Dev build has the bot token (re-inject after `pm clear`, see `topics/projects.md`). If screenshots are blank after a reinstall, force-stop and relaunch. "System UI isn't responding" dialogs are emulator load; tap Wait.
  - Test repo `shroud-labs/shroud-p1-demo` was created by P1 verification; ask the user before deleting it.
  - Agent real-API scenarios: key in `~/.config/shroud/anthropic_key` (never print); see `topics/agent-prompting.md`.
  - Tests: `:engine:compiler:testDebugUnitTest :engine:libraries:testDebugUnitTest :engine:agent:testDebugUnitTest :engine:workspace:testDebugUnitTest :engine:github:testDebugUnitTest :engine:runtime:testDebugUnitTest :feature:projects:testDebugUnitTest :core:domain:test` (JDK 21 ok), `:engine:git:testDebugUnitTest` (default JDK).
  - The bot PAT (`~/.config/shroud/bot_pat`, never print) covers all shroud-labs repos with Administration RW + Workflows RW.
  - **Commits and PRs carry no AI author or co-author trailer at all** (user rule).
  - Remote `origin` = `github.com/shroud-labs/Shroud`. Ask before pushing; `main` is ahead of origin.
  - Launch dev: `adb shell am start -n com.shroudlabs.shroud.dev/com.shroudlabs.shroud.MainActivity`.
