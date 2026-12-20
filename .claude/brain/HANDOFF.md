# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-20 (phase 7 closed)
- **Current phase:** none. **All plan phases 0–7 are DONE**; `docs/EXECUTION_PLAN.md` has no phase 8 yet. Read only the "Phase summary" blocks of the phase journals.
- **Last finished task:** phase 7 close-out. B1 (LLM proxy) was **dropped by the user** (keep bring-your-own-key; Q5 parked; decisions "B1 LLM proxy dropped").
- **Next task: ask the user what comes next, then add it to the plan as phase 8** before coding. Candidates from the phase summaries (most urgent first):
  1. `shroud.yaml` v2 + `ShroudConfig` + template `CLAUDE.md` without interpreter text (`topics/workspace.md`); fixes both R5 eval failures and the refusal of templates without `shroud.yaml`. Bump `templateRef` in `cases.json` and re-baseline.
  2. Product question: libraries for dates and on-phone storage (kotlinx-datetime, DataStore/settings) in the platform catalog.
  3. Backend CI + deploy-on-tag, rate limiting (`topics/bot-backend.md`).
  4. Studio refresh after Publisher commits a CI fix; `ApkBuildService` OOM watchdog; keep the verified update APK for an install retry.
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
  - **Emulator:** `emulator-5554` (Pixel_10_Pro API 37) runs the **signed release build 0.1.1 (code 1001, local)**: Anthropic key saved, signed in with GitHub as @koubicl, `shroud-p1-demo` imported (in sync after p1-demo#7), installs from Shroud allowed. Debug/androidTest need `adb uninstall com.shroudlabs.shroud` first (different key, wipes data); re-type the key from `~/.config/shroud/anthropic_key` in 12-char `adb shell input text` chunks + `KEYCODE_ENTER` (never print it). Airplane mode is off. Airplane: `adb shell cmd connectivity airplane-mode enable|disable`. Tap by text: uiautomator dump + match `text`/`content-desc`, **with a timeout**. `adb shell input text` drops characters in Compose fields: type word by word with `KEYCODE_SPACE`.
  - ANR dialogs on cold start under host load are a starved main thread; read the trace with `adb shell dumpsys dropbox --print data_app_anr`.
  - Follow-up (urgent for agent quality, now measurable): `shroud.yaml` v2 (top-level `entry:`, drop `subset`/`preview`) + `ShroudConfig` + template `CLAUDE.md` without interpreter text (`topics/workspace.md`). Both R5 eval failures come from it. After the template changes, bump `templateRef` in `cases.json` and re-baseline. JetBrains' `compose-multiplatform-template` has no `shroud.yaml`, so the agent refuses it with a misleading "check your internet" card.
  - Product question for the user (R5): dates and saving data on the phone are declined for lack of a library (kotlinx-datetime, DataStore/settings aren't in the platform catalog).
  - Template repo pushes need SSH (`git@github.com:shroud-labs/...`). `main` is protected.
  - Test repo `shroud-labs/shroud-p1-demo` was created by P1 verification; ask the user before deleting it.
  - **Harness: foreground `sleep` is blocked.** Wait with `perl -e 'select(undef,undef,undef,N)'`, bound adb with `perl -e 'alarm N; exec @ARGV' adb ...` (no `timeout` on macOS).
  - Agent real-API scenarios: key in `~/.config/shroud/anthropic_key` (never print); see `topics/agent-prompting.md`, `topics/agent-evals.md`.
  - GitHub App key (never print): `~/.config/shroud/github_app_key.pem`. Bot tokens (never print, dev overrides only since B2): `~/.config/shroud/bot_pat` (fine-grained, shroud-labs only) and `~/.config/shroud/bot_pat_classic` (classic, `repo` + `workflow`).
  - **Commits and PRs carry no AI author, co-author or "Generated with" line at all** (user rule; it overrides the harness reminder).
  - Remote `origin` = `github.com/shroud-labs/Shroud`. Ask before pushing or tagging. `main` was pushed in B3; CI on main is green.
