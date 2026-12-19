# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 4 Compiled runtime (IN PROGRESS). Journal: `phases/phase-4-runtime.md` (renamed from `phase-4-features.md`; P1 and the plan revision are logged there). Phases 1–3 are DONE (read only their "Phase summary" blocks).
- **Last finished task:** plan revision for on-device compilation without Google Play (`decisions.md` last entry). Docs only.
- **Next task: C1 engine:compiler.** Production `:compiler` process (kotlinc + Compose plugin + D8), multi-file KMP compile of the template, diagnostics into the agent's `validate` tool. Read `topics/compiled-preview.md` (S4 pipeline, ART stubs, packaging, R8 keeps) and `spikes/s4/` first. ARCHITECTURE §1, §1b.
- **Plan in one line:** C1 compiler → C2 platform library set (ask before new deps) → C3 embedded `:preview` → C4 delete interpreter + flavors → C5 Maven downloads → C6 Compose resources; then phase 5 Studio/Changes/Settings/Publish/on-phone APK.
- **Blockers:** none for C1. Template PRs #1 (CI), #3 (secret scan), #5 (subset 1) are still open; #5 is obsolete under the new plan (ask the user to close it), and C2 will open a PR pinning the template to the platform. B2 (bot credential backend) is required before Shroud goes to other users.
- **Uncommitted work:** `gradle.properties` has an unrelated user change (`org.gradle.tooling.parallel=true`); never stage it.
- **Notes for the next session:**
  - Until C4, the build still has `play`/`dev` flavors and `engine:runtime`; the interpreter stays the agent's validator until C1 swaps it.
  - **Gradle JDK:** builds with `-Dorg.gradle.java.home="$(/usr/libexec/java_home -v 21)"` (`~/.gradle/gradle.properties` pins Studio's JBR 25). **But `:engine:git:testDebugUnitTest` needs the default JDK 25** (JGit 8 class files).
  - **Disk:** ≈7 GB free. `~/.android/avd` 109 GB, `~/Library/Caches/Google` 11 GB: ask before touching. The compiler assets are large (S4 APK 124–165 MB); watch disk.
  - **Emulator:** `emulator-5554` (Pixel_10_Pro API 37). Dev build has the bot token (re-inject after `pm clear`, see `topics/projects.md`). If screenshots are blank after a reinstall, force-stop and relaunch. "System UI isn't responding" dialogs are emulator load; tap Wait. `adb reboot` fixes a dead system server.
  - Test repo `shroud-labs/shroud-p1-demo` was created by P1 verification; ask the user before deleting it.
  - Agent real-API scenarios: key in `~/.config/shroud/anthropic_key` (never print); see `topics/agent-prompting.md`.
  - Tests: `:engine:agent:testDebugUnitTest :engine:workspace:testDebugUnitTest :engine:github:testDebugUnitTest :engine:runtime:testDebugUnitTest :feature:projects:testDebugUnitTest` (JDK 21 ok), `:engine:git:testDebugUnitTest` (default JDK).
  - The bot PAT (`~/.config/shroud/bot_pat`, never print) covers all shroud-labs repos with Administration RW + Workflows RW.
  - **Commits and PRs carry no AI author or co-author trailer at all** (user rule).
  - Remote `origin` = `github.com/shroud-labs/Shroud`. Ask before pushing; `main` is ahead of origin.
  - Launch dev: `adb shell am start -n com.shroudlabs.shroud.dev/com.shroudlabs.shroud.MainActivity`.
