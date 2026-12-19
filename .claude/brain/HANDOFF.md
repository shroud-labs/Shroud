# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 3 Engines (IN PROGRESS). Journal: `phases/phase-3-engines.md`. Phases 1 and 2 are DONE (read only their "Phase summary" blocks).
- **Last finished task:** E4 engine:runtime (interpreter v0). `InterpretedPreview` (`PreviewEngine`) renders `*Content.kt` with per-node error boundaries, budgets and a guarded effect scope; 16 unit + 7 instrumented tests (all crash fixtures) pass on the emulator. Subset v1 spec: `topics/interpreter-subset.md`. Details: journal E4 entry, `decisions.md`.
- **Next task:** E5 engine:agent (`AnthropicCodeAgent`). Load the `claude-api` skill before writing code. API key comes from the debug settings only (never in the repo). The agent's `validate` tool calls `PreviewEngine.validate(projectId)` (engine:runtime). Ask the user before adding the Anthropic SDK dependency.
- **Blockers:** Q9: the user still has to send the Play support question (before B4). Q3 (repo ownership) blocks P1/B2. Q4 (who merges). Template PRs #1 (CI) and #3 (secret scan) are still open. GitHub secret scanning + push protection on the template wait for the user's OK. Template branch `preview/subset-1` (local commit 8f4781e in `~/AndroidStudioProjects/shroud-template-hello`, bumps `subset: 1` + CLAUDE.md list) waits for the user's OK to push and open a PR.
- **Uncommitted work:** `gradle.properties` has an unrelated user change (`org.gradle.tooling.parallel=true`); never stage it.
- **Notes for the next session:**
  - **Gradle JDK:** run Gradle with `-Dorg.gradle.java.home="$(/usr/libexec/java_home -v 21)"` (`~/.gradle/gradle.properties` pins Studio's JBR 25).
  - **Disk:** ≈4.9 GB free. `~/.android/avd` 109 GB, `~/Library/Caches/Google` 11 GB: ask before touching.
  - **Emulator:** `emulator-5554` (Pixel_10_Pro API 37). "System UI isn't responding" dialogs are emulator load; tap Wait. If `adb devices` says offline, kill qemu and start `emulator -avd Pixel_10_Pro -no-snapshot-load -no-snapshot-save -no-audio -no-boot-anim`. `adb reboot` fixes a dead system server.
  - Tests: `:engine:workspace:testDebugUnitTest :engine:git:testDebugUnitTest :engine:github:testDebugUnitTest :engine:runtime:testDebugUnitTest`; device: `:engine:git:connectedDebugAndroidTest :engine:runtime:connectedDebugAndroidTest` (results XML in `build/outputs/androidTest-results/connected/debug/`); GitHub scenario: see journal E3 gotchas (token piped via run-as, never in args).
  - The bot PAT (`~/.config/shroud/bot_pat`, never print) covers all shroud-labs repos with Administration RW + Workflows RW.
  - **Commits and PRs carry no AI author or co-author trailer at all** (user rule).
  - Remote `origin` = `github.com/shroud-labs/Shroud`. Ask before pushing; `main` is ahead of origin.
  - Build: `./gradlew :app:assemblePlayDebug :app:assembleDevDebug`. Launch dev: `adb shell am start -n com.shroudlabs.shroud.dev/com.shroudlabs.shroud.MainActivity`.
  - Toolchain `topics/toolchain.md`, template `topics/template.md`.
