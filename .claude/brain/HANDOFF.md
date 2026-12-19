# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 4 Compiled runtime (IN PROGRESS). Journal: `phases/phase-4-runtime.md`. Phases 1–3 are DONE (read only their "Phase summary" blocks).
- **Last finished task:** C1 engine:compiler. `:compiler` process compiles the template on the emulator (cold ~3.5 s, warm edit ~1.7 s); the agent's `validate` uses it in the dev flavor. Details: `topics/compiler.md`.
- **Next task: C2 Platform library set.** Pinned platform catalog shared by Shroud and the template, compile-only jars as assets (shrink `android.jar`), R8 keeps, `engine:libraries` platform manifest, template PR pinning it. **Ask the user before adding the new runtime dependencies** (serialization runtime is there, but Ktor client in the app runtime, navigation, Koin compose viewmodel versions etc. need a decision). Read `topics/compiler.md` (toolchain plugin, classpath filter) and `topics/compiled-preview.md`. ARCHITECTURE §1.
- **Plan in one line:** C2 platform → C3 embedded `:preview` → C4 delete interpreter + flavors → C5 Maven downloads → C6 Compose resources; then phase 5 Studio/Changes/Settings/Publish/on-phone APK.
- **Blockers:** none for C2 except the dependency question above. Template PRs #1 (CI), #3 (secret scan), #5 (subset 1) are still open; #5 is obsolete under the new plan (ask the user to close it). B2 (bot credential backend) is required before Shroud goes to other users.
- **Uncommitted work:** `gradle.properties` has an unrelated user change (`org.gradle.tooling.parallel=true`); never stage it.
- **Notes for the next session:**
  - The compiler lives only in the `dev` flavor until C4 (`"devImplementation"(projects.engine.compiler)`, toolchain plugin selects flavor `dev`). Dev debug APK 124 MB, play 37 MB.
  - Device compiler tests: `app/src/androidTestDev/.../CompilerDeviceTest` (recipe in `topics/compiler.md`). Needs network for the template download.
  - **Gradle JDK:** builds with `-Dorg.gradle.java.home="$(/usr/libexec/java_home -v 21)"` or `JAVA_HOME=$(/usr/libexec/java_home -v 21)` (`~/.gradle/gradle.properties` pins Studio's JBR 25). **But `:engine:git:testDebugUnitTest` needs the default JDK 25** (JGit 8 class files).
  - **Disk:** ≈7 GB free. `~/.android/avd` 109 GB, `~/Library/Caches/Google` 11 GB: ask before touching.
  - **Emulator:** `emulator-5554` (Pixel_10_Pro API 37). Dev build has the bot token (re-inject after `pm clear`, see `topics/projects.md`). If screenshots are blank after a reinstall, force-stop and relaunch. "System UI isn't responding" dialogs are emulator load; tap Wait. `adb reboot` fixes a dead system server.
  - Test repo `shroud-labs/shroud-p1-demo` was created by P1 verification; ask the user before deleting it.
  - Agent real-API scenarios: key in `~/.config/shroud/anthropic_key` (never print); see `topics/agent-prompting.md`.
  - Tests: `:engine:compiler:testDebugUnitTest :engine:agent:testDebugUnitTest :engine:workspace:testDebugUnitTest :engine:github:testDebugUnitTest :engine:runtime:testDebugUnitTest :feature:projects:testDebugUnitTest :core:domain:test` (JDK 21 ok), `:engine:git:testDebugUnitTest` (default JDK).
  - The bot PAT (`~/.config/shroud/bot_pat`, never print) covers all shroud-labs repos with Administration RW + Workflows RW.
  - **Commits and PRs carry no AI author or co-author trailer at all** (user rule).
  - Remote `origin` = `github.com/shroud-labs/Shroud`. Ask before pushing; `main` is ahead of origin.
  - Launch dev: `adb shell am start -n com.shroudlabs.shroud.dev/com.shroudlabs.shroud.MainActivity`.
