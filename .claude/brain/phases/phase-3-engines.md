# Phase 3: Engines

**Goal:** Non-UI engines: workspace, git, GitHub, interpreter runtime, agent, voice.

**Status:** IN PROGRESS

## Tasks
- [x] E1 engine:workspace
- [ ] E2 engine:git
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

## Phase summary

_Written when the phase ends. The next phase reads only this block._

- Outcome:
- What the next phase inherits:
- Open risks:
