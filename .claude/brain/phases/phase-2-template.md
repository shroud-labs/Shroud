# Phase 2: Template

**Goal:** Hello World KMP template repo that every generated project starts from.

**Status:** DONE

## Tasks
- [x] T1 Hello World KMP template
- [x] T2 Template CI
- [x] T3 Secrets hygiene

## Journal

Append one entry per finished task:

```
### <ID> <title> (<date>)
- Done: what was built or learned (2–5 bullets)
- Files/modules: main paths touched
- Verified: commands/devices used; what could not be verified
- Gotchas: surprises worth remembering
- Follow-ups: work deferred to later tasks (with task ID)
```

### T1 Hello World KMP template (2026-12-19)
- Done: new public repo `shroud-labs/shroud-template-hello` (local checkout `~/AndroidStudioProjects/shroud-template-hello`, one commit, pushed to `main`). Modules `:composeApp` (KMP library: `android {}` via `com.android.kotlin.multiplatform.library`, `iosArm64`, `iosSimulatorArm64`, static framework `ComposeApp`) and `:androidApp` (`com.android.application`). `iosApp/` is a hand-written Xcode project (SwiftUI host, `embedAndSignAppleFrameworkForXcode` build phase, `Config.xcconfig`).
- Nivali inside `commonMain`: `home/` has `HomeContract` (empty, slot for actions), `HomeUiState` (sealed), `HomeViewModel` (`GreetingRepository.greeting.map.stateIn`), `HomeRoute` + `HomeScreen`, and `HomeContent.kt`, the only interpreted file. Koin `appModule` + `initKoin()` (called from `HelloApplication` and `iOSApp.init` as `KoinInitKt.doInitKoin()`).
- `shroud.yaml` (`version: 1`, `subset: 0`, `preview.file` + `preview.entry: HomePreview`, `api.specs`), `CLAUDE.md` (rules, subset v0, shroudId rules) + `AGENTS.md` pointer, `api/README.md`, `Modifier.shroudId(id) = this` (no-op in every compiled build), pinned catalog mirroring Shroud (AGP 9.5.3, Kotlin 2.4.21, CMP 1.13.0, JetBrains lifecycle 2.11.0, Koin 4.2.2, coroutines 1.11.0, compileSdk 37.1, minSdk 26).
- Spike change for the acceptance check: `spikes/s2` now accepts `--es file <name in filesDir> --es entry <fun>` and treats `Modifier.shroudId("...")` as a no-op.
- Files/modules: template repo (all files); `spikes/s2/app/src/main/kotlin/com/shroud/spike/s2/{MainActivity.kt,interp/Evaluator.kt}`; `topics/template.md`.
- Verified: `./gradlew :androidApp:assembleDebug :androidApp:assembleRelease` (R8 release APK 0.8 MB); installed on emulator `Pixel_10_Pro` API 37 and checked the screenshot ("Hello, World!" below the status bar, no crash). `:composeApp:compileKotlinIosSimulatorArm64` and `compileKotlinIosArm64` produce klibs. S2 hand parser (`com.shroud.spike.s2.hand`, debug) rendered `HomeContent.kt` entry `HomePreview` with no error nodes, and a select-mode tap on the title resolved to `HomeContent.kt:17:9-64` (`Text(... shroudId("home/title"))`). **Not verified:** iOS framework link and the iOS simulator app, because Xcode is not installed (`linkDebugFrameworkIosSimulatorArm64` fails in `xcrun`). The hand-written `project.pbxproj` passed only `plutil -lint` and a reference check. No physical device.
- Gotchas: `kotlin.native.ignoreDisabledTargets=true` silently skips iOS compile tasks without Xcode; don't set it. Kotlin/Native *compiles* klibs with only Command Line Tools; *linking* needs Xcode. The spike's `run-as` copy only works for the debuggable `hand` package. S2's entry function can't take parameters, so the preview entry is a parameterless `HomePreview()` that calls `HomeContent(title = ...)`.
- Follow-ups: T2 (macOS runner: iOS link + `xcodebuild` simulator build, which is the first real test of the pbxproj; push the template first). T3 (harden `.gitignore`, secret scan). E1 (bootstrap renames package `com.shroudlabs.hello`, app name and bundle ID per project; reads `shroud.yaml`). E4 (default parameter values incl. `modifier: Modifier = Modifier` and `private fun` in the subset, `shroudId` as the tracker key, text styles; then bump `subset`). B3 (compiled preview needs its own tap mapping, because `shroudId` is a no-op in compiled code). Navigation 3 in the template once the subset covers it (v1.1).

### T2 Template CI (2026-12-19)
- Done: template `.github/workflows/ci.yml`: `Android` (ubuntu: debug + release assemble, `:androidApp:lintDebug`), `iOS` (`macos-26`, Xcode 26.6: `linkDebugFrameworkIosSimulatorArm64` + unsigned `xcodebuild -target iosApp -sdk iphonesimulator ARCHS=arm64`), and the aggregator `CI passed`, which is the only required check. `distribute.yml` (push to `main` + manual): `secrets-check` job, then Firebase App Distribution (signed release APK, `npx firebase-tools@16.0.1`) and TestFlight (archive + export with `destination=upload`, cloud signing through an ASC API key). Each runs only when its secrets are complete.
- `androidApp/build.gradle.kts` reads release signing (`ANDROID_KEYSTORE_PATH` etc.) and `versionCode` (`BUILD_NUMBER`) from env only. `scripts/protect-main.sh` + `docs/CI.md` (secret list, manual steps). Branch protection is applied to the template's `main`: strict `CI passed`, PRs only (0 approvals), `enforce_admins`, linear history, no force push/deletion.
- Files/modules: template repo branch `ci/template-ci` (PR #1, open): `.github/workflows/{ci,distribute}.yml`, `androidApp/build.gradle.kts`, `docs/CI.md`, `scripts/protect-main.sh`, `README.md`. Shroud: `topics/template.md`, `decisions.md`.
- Verified: PR #1 CI green (Android 4m39s, iOS 8m46s). **The hand-written `project.pbxproj` builds the iOS app** (`BUILD SUCCEEDED`), and `xcodebuild -list` shows an auto-created `iosApp` scheme, which the TestFlight archive uses. With protection on, PR #1 is `CLEAN` and shows the required `CI passed` check. Throwaway PR #2 with a type error: all three checks failed, `mergeStateStatus: BLOCKED`, and `gh pr merge` was refused ("base branch policy prohibits the merge"). PR #2 closed and its branch deleted. Locally: signed release with a throwaway keystore + `BUILD_NUMBER=42` gave a V2-signed APK with `versionCode 42`. **Not verified:** actual Firebase/TestFlight uploads (no accounts/secrets yet; the jobs are skipped). The iOS app was built, not launched in a simulator. `distribute.yml` has only been parsed by GitHub (it runs on `main` only).
- Gotchas: `runner.*` context in job-level `env` makes the workflow fail to parse (the run shows only the file path as its name); use step-level `env`. macOS arm64 runners can queue for minutes ("capacity constraints" annotation). `enforce_admins` means template changes, including T3, must go through PRs.
- Follow-ups: merge PR #1 (user's call, see Q4). T3 (secret scan job can join `ci.yml` under `CI passed`). E1/P1/B2: apply the same protection to generated repos via the GitHub API with the `CI passed` context; `protect-main.sh` holds the payload. When store accounts exist: set the secrets on one repo and run `distribute.yml` manually to test the uploads for real. Running the app in a simulator in CI (screenshot) could come with the iOS work in phase 5.

### T3 Secrets hygiene (2026-12-19)
- Done: shared rule file `scripts/secret-patterns.json` (15 value regexes, 26 forbidden-file globs, `.env.example` allowed) and stdlib Python scanner `scripts/secret-scan.py` (`--staged`, `--range`, `--all`, files; redacted output). Opt-in pre-commit hook (`.githooks/pre-commit`, `scripts/install-hooks.sh`), self-test `scripts/test-secret-scan.sh` (fake keys built at runtime), `scripts/enable-secret-scanning.sh`, `docs/SECURITY.md` (layers, push protection, rotate-first after a leak). Hardened `.gitignore` to mirror the globs. New `Secret scan` CI job feeds `CI passed`. Template `CLAUDE.md` forbids weakening the scan.
- Files/modules: template branch `security/secret-scan` (PR #3, stacked on PR #1): `.gitignore`, `.githooks/`, `scripts/{secret-patterns.json,secret-scan.py,test-secret-scan.sh,install-hooks.sh,enable-secret-scanning.sh}`, `.github/workflows/ci.yml`, `docs/{SECURITY,CI}.md`, `CLAUDE.md`, `README.md`. Shroud: `topics/secret-scan.md` (new), `topics/template.md`, `decisions.md`.
- Verified: self-test passes locally (every mode catches fake AWS/GitHub/Anthropic/Google keys, generic assignment, URL password, private key block and forced-in `keystore.properties`/`google-services.json`/`*.jks`; clean look-alikes pass; values are redacted). The real hook blocked a commit in a throwaway clone. All rules give identical results in Python `re` and `java.util.regex` on 10 samples. `--all` on the template is clean. **CI:** throwaway PR #4 added a fake secret and removed it in the next commit: `Secret scan` failed on the history commit and `CI passed` failed (PR closed, branch deleted). PR #3: all four checks green. **Not done:** GitHub secret scanning/push protection is not enabled on the template (waits for the user's OK).
- Gotchas: under `set -o pipefail`, `scan | grep -q` fails when the scanner exits 1, so capture output first. The OpenAI `sk-` rule also matched Anthropic keys until it got `(?!ant-)`. Fake-key fixtures must not be committed literally (push protection + self-scan).
- Follow-ups: merge PR #1 then #3 (user's call, Q4). Enable push protection on the template, and on generated repos in E1/P1/B2. E2 bundles `secret-patterns.json` into `engine:git` and scans before each JGit commit (contract in `topics/secret-scan.md`).

## Phase summary

_Written when the phase ends. The next phase reads only this block._

- Outcome: public template `shroud-labs/shroud-template-hello` (two-module KMP: `:composeApp` + `:androidApp`, hand-written `iosApp`, Nivali screen pattern, `shroud.yaml`, subset 0, `shroudId`). CI `CI passed` = Secret scan + Android build/lint + iOS link and simulator build, required on a branch-protected `main` (PRs only, `enforce_admins`). `distribute.yml` uploads to Firebase/TestFlight once secrets exist. Shared secret-scan rules plus scanner, hook and docs.
- What the next phase inherits: template facts in `topics/template.md`; the required check name `CI passed` and `scripts/protect-main.sh` (E3/B2 apply them to generated repos); `scripts/secret-patterns.json` and the E2 contract in `topics/secret-scan.md`; E1 renames `com.shroudlabs.hello` and reads `shroud.yaml`; E4 bumps `subset` together with the template's `CLAUDE.md`.
- Open risks: template PRs #1 (CI) and #3 (secrets, stacked) are **open, not merged**, so `main` still has only the T1 commit. E1 should bootstrap from `main` after they merge. Push protection is not enabled yet. Firebase/TestFlight uploads are untested. The iOS app has been built in CI but never launched in a simulator. Xcode isn't installed locally.
