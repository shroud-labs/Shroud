# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 4 Features (IN PROGRESS). Journal: `phases/phase-4-features.md`. Phases 1–3 are DONE (read only their "Phase summary" blocks).
- **Last finished task:** P1 Projects (list, create from template into `shroud-labs`, import with compatibility report). Verified on the emulator; see the journal entry.
- **Next task: plan revision, not P2.** The user changed direction (2026-12-19, `decisions.md` last entry): Shroud must create complex apps and run imported apps end to end inside Shroud, recompiling after voice/text edits, using **on-device compilation, without Google Play**. Rewrite `docs/ARCHITECTURE.md` (§1, §1b, §2 modules, §5) and `docs/EXECUTION_PLAN.md` (phases 4–6: P2 Studio on the compiled app, B3 compiled preview moves earlier, B4 Play release dropped or reframed) with the user before writing more feature code. Read `topics/compiled-preview.md` (S4) first. Open points are listed in that decision.
- **Blockers:** the plan revision itself (needs the user). Q4 (who merges). Template PRs #1 (CI), #3 (secret scan), #5 (subset 1) are open, so generated repos have a required check `CI passed` that never runs until #1 merges. GitHub secret scanning + push protection on generated repos wait for the user's OK. Q9 (Play) is on hold.
- **Uncommitted work:** `gradle.properties` has an unrelated user change (`org.gradle.tooling.parallel=true`); never stage it.
- **Notes for the next session:**
  - **Gradle JDK:** builds with `-Dorg.gradle.java.home="$(/usr/libexec/java_home -v 21)"` (`~/.gradle/gradle.properties` pins Studio's JBR 25). **But `:engine:git:testDebugUnitTest` needs the default JDK 25** (JGit 8 class files).
  - **Disk:** ≈7 GB free. `~/.android/avd` 109 GB, `~/Library/Caches/Google` 11 GB: ask before touching.
  - **Emulator:** `emulator-5554` (Pixel_10_Pro API 37). Dev build has the bot token (re-inject after `pm clear`, see `topics/projects.md`). If screenshots are blank after a reinstall, force-stop and relaunch. "System UI isn't responding" dialogs are emulator load; tap Wait. `adb reboot` fixes a dead system server.
  - Test repo `shroud-labs/shroud-p1-demo` was created by P1 verification; ask the user before deleting it.
  - Agent real-API scenarios: key in `~/.config/shroud/anthropic_key` (never print); see `topics/agent-prompting.md`.
  - Tests: `:engine:agent:testDebugUnitTest :engine:workspace:testDebugUnitTest :engine:github:testDebugUnitTest :engine:runtime:testDebugUnitTest :feature:projects:testDebugUnitTest` (JDK 21 ok), `:engine:git:testDebugUnitTest` (default JDK). Device tests as before (journal phase 3).
  - The bot PAT (`~/.config/shroud/bot_pat`, never print) covers all shroud-labs repos with Administration RW + Workflows RW.
  - **Commits and PRs carry no AI author or co-author trailer at all** (user rule).
  - Remote `origin` = `github.com/shroud-labs/Shroud`. Ask before pushing; `main` is ahead of origin.
  - Launch dev: `adb shell am start -n com.shroudlabs.shroud.dev/com.shroudlabs.shroud.MainActivity`.
