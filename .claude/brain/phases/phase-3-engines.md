# Phase 3: Engines

**Goal:** Non-UI engines: workspace, git, GitHub, interpreter runtime, agent, voice.

**Status:** IN PROGRESS

## Tasks
- [x] E1 engine:workspace
- [x] E2 engine:git
- [ ] E3 engine:github
- [ ] E4 engine:runtime (interpreter v0)
- [ ] E5 engine:agent
- [ ] E6 engine:voice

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

### E1 engine:workspace (2026-12-19)
- Done: new `engine:workspace` module. `Workspace` creates a project from the template (GitHub source archive → staging → rename package + display name → leftover check → validation → rename into place), reads `shroud.yaml` with a strict YAML-subset reader, validates a checkout and builds a file index. The package/bundle ID is user-entered (`NewProjectSpec`, validated for Android + iOS). Details in `topics/workspace.md`.
- Done: test setup in the conventions (kotlin-test-junit, androidx.test runner + ext-junit, user-approved). `INTERNET` permission comes from the engine's manifest (Shroud had none before).
- Files/modules: `engine/workspace/**`, `settings.gradle.kts`, `gradle/libs.versions.toml`, `build-logic/.../AndroidLibraryConventionPlugin.kt`, `KotlinLibraryConventionPlugin.kt`, `app/build.gradle.kts`, `ShroudApplication.kt`.
- Verified: 19 unit tests. Device test on emulator Pixel_10_Pro (API 37) downloads the real template and passes for `main` (commit 55407d1, 37 files) and for the stacked PR branch `refs/heads/security/secret-scan` (48 files, includes CI + secret scan). A checkout pulled from the device builds on the host (`:androidApp:assembleDebug` → package `cz.example.appka`, label "Moje Appka"; `:composeApp:compileKotlinIosSimulatorArm64` passes). `assemblePlayDebug assembleDevDebug` and `:engine:workspace:lintDebug` (no issues) pass. Not verified: launching the generated app (the emulator went offline because the Mac's disk was full), the iOS app build (no Xcode), the secret scan on the checkout (needs a git repo, E2).
- Gotchas: Mac data volume ran out of space (≈200 MB free) mid-task, which froze the emulator and broke Gradle. The user allowed deleting `~/.gradle/caches/build-cache-1` and daemon logs (back to 5 GB). `~/.android/avd` is 109 GB. `java.util.zip` hides Unix modes, so they are read from the central directory. A new package nested in the old one (`com.shroudlabs.hello.mine`) needs masking in the leftover check. `am start -W` hangs when the emulator is unhealthy; use plain `am start`.
- Follow-ups: E2 makes the first commit of a fresh checkout, bundles `secret-patterns.json`, and records `templateCommit`. P1 needs inputs for app name, package (user-entered, no default yet) and repo name, maps `SpecProblem`/`BootstrapResult` to string resources, and persists `Project` (including `templateCommit`). E1/P1/B2: enable GitHub secret scanning on generated repos. Bootstrap uses template `main`, which has no CI/secret scan until template PRs #1/#3 merge. E4: bump `subset` in the template and keep `ShroudConfig.SUPPORTED_VERSION` in mind if the file format changes.

### E2 engine:git (2026-12-19)
- Done: new `engine:git` module. `JGitRepository` (Koin `gitModule`) implements the reshaped `GitRepository`: clone, initialize (first commit of a bootstrapped checkout, sets `origin`), session branches `shroud/<yyyyMMdd>-<slug>`, commit, discard, fetch with ahead/behind/diverged status, push (fetch first, never force, moved branch = `Rejected`), revert, merge detection (ancestry or squash by content). Remote errors map to `RemoteFailure` Offline/Unauthorized/NotFound.
- Done: Kotlin port of `secret-scan.py --staged` (`SecretRules`, `SecretScanner`) on the bundled `secret-patterns.json` (copied from template branch `security/secret-scan`, commit 312954e). Blocks commits and reverts; findings carry path, line and rule id only.
- Files/modules: `engine/git/**` (shared scenario test in `src/sharedTest`, used by both `test` and `androidTest`), `core/domain/.../GitRepository.kt` (+ `GitHubTokenSource`, `SecretFinding`, result types), `app/build.gradle.kts` (desugaring, dependency), `ShroudApplication.kt`, `gradle/libs.versions.toml` (`desugar_jdk_libs` 2.1.5, as used in S3), `settings.gradle.kts`.
- Verified: `:engine:git:testDebugUnitTest` 12 tests (rules: every rule matches a runtime-built sample, globs, added-lines-only, binary; branch naming; scenario). `:engine:git:connectedDebugAndroidTest` on emulator Pixel_10_Pro (API 37): the 4 scenario tests pass against a local bare repo (init + first push to an empty remote, session branch, nothing-to-commit, blocked commit with AWS key + `.jks`, second clone moves the branch so the first push is rejected and the remote stays put, diverged status, revert, ff merge and squash merge detection, offline and not-found clones, revert that would restore a token is blocked). `assemblePlayDebug assembleDevDebug assemblePlayRelease` pass; the R8 release APK (2.2 MB) contains `JGitText.properties` and `secret-patterns.json`. Dev debug installs and starts on the emulator with `gitModule` loaded ("Your apps" shown, no crash). Not verified: JGit below API 37 (no older emulator image; disk has ≈6 GB free), real GitHub push/auth errors (S3 covered transport; E3 runs against GitHub), physical device.
- Gotchas: AGP 9 needs `sourceSets["test"].kotlin.directories += ...`; `java.srcDir` is silently ignored for Kotlin files. A `val token = "ghp_..."` line matches both `github-token` and `generic-secret-assignment`. Lint flags JGit's internal `TrustAllX509TrustManager` (used only with `http.sslVerify=false`, which Shroud never sets); Play's pre-launch/security scan may flag it too (B4). After the instrumented run the emulator's system server died (`Can't find service: package`); `adb reboot` fixed it, then System UI showed an ANR dialog (emulator load, not Shroud).
- Follow-ups: E3 binds the real token flow and creates the GitHub repo before the first `push` of an initialized project; E3 should prefer the PR `merged` flag over `mergeState`. P1 calls `initialize(project, "Create <app> from Shroud template <templateCommit>")` after `createFromTemplate`. E5: the agent must never write inside `.git/`. R-phase: rebase/merge flow after `PushResult.Rejected`, shallow clone + progress for large imports, narrower JGit keep rules (full keep today). Verify JGit on API 26–33 before beta. Update the bundled rules when template PR #3 merges or `version` changes.

## Phase summary

_Written when the phase ends. The next phase reads only this block._

- Outcome:
- What the next phase inherits:
- Open risks:
