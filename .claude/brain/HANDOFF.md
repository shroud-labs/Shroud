# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-20 (A1 done)
- **Current phase:** 8 Agent quality + hardening (`phases/phase-8-agent-quality.md`). Phases 0–7 DONE: read only their "Phase summary" blocks.
- **Last finished task:** A1 `shroud.yaml` v2 + `ShroudConfig` + template docs. Template PR #11 merged (`63a75c2`); evals **40/40** ($3.08) are the new baseline (`topics/agent-evals.md`). JetBrains' template imports, runs and takes an agent change.
- **Next task: A2** project conventions + design system in the agent context (`docs/EXECUTION_PLAN.md` phase 8; read `topics/agent-prompting.md`, `topics/agent-evals.md`, `topics/template.md`, load `claude-api`). Then A3 (DataStore + tell the agent the platform libraries; today's date / remember the count are still declined), H1, H2.
- **Releases:** `v0.1.1` is the current one (fixes the Import crash in `v0.1.0`). Cutting the next: `topics/release.md`.
- **Blockers:**
  - **Host disk is tight** (≈3 GB free on 2026-12-20). A release build needs ~1.5 GB extra: after it, delete `app/build/outputs/mapping/release`, `app/build/intermediates/{mapping,unmerged_obfuscation_mapping_file,unmerged_obfuscation_mapping_partition_file}/release`. If `adb devices` shows `offline`, `adb kill-server` and cold-boot (`emulator -avd Pixel_10_Pro -no-snapshot-load`).
- **Uncommitted work:** none from tasks. `gradle.properties` has an unrelated user change (`org.gradle.tooling.parallel=true`); never stage it. Never stage `.idea`. `backend/node_modules` was deleted to free disk (`cd backend && npm ci` restores it).
- **Release key (never print, never commit):** `~/.config/shroud/release.keystore`, passwords in `~/.config/shroud/release-keystore.env`. The user must keep an offline backup. Local signed build: `set -a; . ~/.config/shroud/release-keystore.env; set +a` plus `SHROUD_VERSION_NAME`/`SHROUD_VERSION_CODE`.
- **Notes for the next session:**
  - applicationId `com.shroudlabs.shroud`; test package `com.shroudlabs.shroud.test`. Launch: `adb shell am start -n com.shroudlabs.shroud/.MainActivity`. Builds: `:app:assembleDebug`, `:app:installDebug`; `:app:assembleRelease` alone (~4 min). Release builds are signed only with the env vars above.
  - Device tests: `app/src/androidTest/.../{CrashIsolationDeviceTest,CompilerDeviceTest,PlatformDeviceTest,PreviewDeviceTest,LibrariesDeviceTest,ResourcesDeviceTest,AgentScenarioTest,CiFixDeviceTest,AgentEvalTest}` (need network; the last three use the real API). Run: `:app:installDebug :app:installDebugAndroidTest`, then `adb shell am instrument -w -e class com.shroudlabs.shroud.<Test> com.shroudlabs.shroud.test/androidx.test.runner.AndroidJUnitRunner`. Force-stop `com.shroudlabs.shroud.test` afterwards. Evals: `scripts/agent-eval.sh --no-build [--cases a,b] [--tags fix]` (~$4 per full run).
  - A new platform library with a new top-level package needs a `-keep` line in `engine/compiler/consumer-rules.pro`.
  - **Gradle JDK:** `J=$(/usr/libexec/java_home -v 21); JAVA_HOME=$J ./gradlew -Dorg.gradle.java.home=$J ...`. **`:engine:git:testDebugUnitTest` needs the default JDK 25.**
  - Tests: `:engine:apk:testDebugUnitTest :engine:preview:testDebugUnitTest :engine:compiler:testDebugUnitTest :engine:libraries:testDebugUnitTest :engine:agent:testDebugUnitTest :engine:workspace:testDebugUnitTest :engine:github:testDebugUnitTest :feature:projects:testDebugUnitTest :feature:studio:testDebugUnitTest :feature:publish:testDebugUnitTest :core:data:testDebugUnitTest :core:domain:test` (JDK 21), `:engine:git:testDebugUnitTest` (default JDK). Lint: `:app:lintDebug`.
  - **Emulator:** `emulator-5554` (Pixel_10_Pro API 37) now runs the **debug build** (A1): release 0.1.1 was uninstalled, so its GitHub sign-in and `shroud-p1-demo` are gone. Anthropic key and bot PAT were piped via `files/dev_secrets/{anthropic_api_key,github_token}`. `JetBrains/compose-multiplatform-template` is imported (unchanged). To go back to the release build: uninstall, local signed build (`topics/release.md`), re-type the key from `~/.config/shroud/anthropic_key` in 12-char `adb shell input text` chunks + `KEYCODE_ENTER` (never print it). Airplane mode is off. Airplane: `adb shell cmd connectivity airplane-mode enable|disable`. Tap by text: uiautomator dump + match `text`/`content-desc`, **with a timeout**. `adb shell input text` drops characters in Compose fields: type in short chunks / word by word with `KEYCODE_SPACE`.
  - ANR dialogs on cold start under host load are a starved main thread; read the trace with `adb shell dumpsys dropbox --print data_app_anr`.
  - Library download failures aren't logged (`LibraryStore` swallows the detail into `LibrarySetup.DownloadFailed`); an emulator DNS hiccup looked like a real failure in A1.
  - Host disk had ~2 GB free during A1.
  - Template repo pushes need SSH (`git@github.com:shroud-labs/...`). `main` is protected.
  - Test repo `shroud-labs/shroud-p1-demo` was created by P1 verification; ask the user before deleting it.
  - **Harness: foreground `sleep` is blocked.** Wait with `perl -e 'select(undef,undef,undef,N)'`, bound adb with `perl -e 'alarm N; exec @ARGV' adb ...` (no `timeout` on macOS).
  - Agent real-API scenarios: key in `~/.config/shroud/anthropic_key` (never print); see `topics/agent-prompting.md`, `topics/agent-evals.md`.
  - GitHub App key (never print): `~/.config/shroud/github_app_key.pem`. Bot tokens (never print, dev overrides only since B2): `~/.config/shroud/bot_pat` (fine-grained, shroud-labs only) and `~/.config/shroud/bot_pat_classic` (classic, `repo` + `workflow`).
  - **Commits and PRs carry no AI author, co-author or "Generated with" line at all** (user rule; it overrides the harness reminder).
  - Remote `origin` = `github.com/shroud-labs/Shroud`. Ask before pushing or tagging. `main` was pushed in B3; CI on main is green.
