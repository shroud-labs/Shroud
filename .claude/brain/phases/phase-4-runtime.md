# Phase 4: Compiled runtime

**Goal:** The wrapped app, compiled on the phone, runs embedded in Shroud; a broken app can't take Shroud down. (Was "Features" until the 2026-12-19 plan revision; P1 was done under that name.)

**Status:** IN PROGRESS

## Tasks
- [x] P1 Projects
- [x] C1 engine:compiler
- [x] C2 Platform library set
- [x] C3 engine:preview (embedded run)
- [ ] C4 Remove interpreter and flavors
- [ ] C5 Downloaded libraries
- [ ] C6 Compose resources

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

### P1 Projects (2026-12-19)
- Done: "Your apps" list, "New app" (template → first commit → repo in `shroud-labs` → push → protect `main` → invite signed-in user), "Import from GitHub" (link parse → repo lookup → clone → compatibility report → add/cancel). `ProjectRepository` + `ProjectStatus.SettingUp` so failed GitHub steps can be retried from the list. Q3 answered: Shroud org now, user's account later.
- Files/modules: `feature/projects/**` (list, `create/`, `importing/`, `ProjectCreator`, `ProjectImporter`), `core/data/ProjectRepository.kt`, `core/domain/Project.kt` (`ProjectStatus`), `engine/github` (`find`, `addCollaborator`, `GitHubRepoLink`), `engine/workspace/ProjectShape.kt` + `Workspace.inspect`, `engine/runtime/{PreviewCoverage,CompatibilityChecker}.kt`, `app` nav keys/entries, `app/src/dev/.../DevSecretsImporter.kt`.
- Verified: unit tests (workspace, runtime, github, git on JDK 25, agent, feature:projects); lint on all modules; both flavors assemble. Emulator: created `shroud-labs/shroud-p1-demo` (public, squash only, protection `CI passed` + admins + linear, first commit by `shroud-bot`), project survives restart; imported `JetBrains/compose-multiplatform-ios-android-template` (0%, correct: AnimatedVisibility, resources, `expect fun`), added; invalid link, duplicate and non-KMP (`android/sunflower`, folder deleted on Close) messages. Not verified: collaborator invite (no sign-in UI until P4), resume of a `SettingUp` project, offline paths on device, the Sunflower "Runs on Android" fix (unit test only).
- Gotchas: String text fields through `combine`/`stateIn` scrambled `adb input text` typing; `TextFieldState` in the ViewModel fixed it. `engine:git` unit tests fail on JDK 21 (JGit 8 is class version 69): run them without the JDK 21 override. After `installDevDebug` over a running process, `screencap` returned blank frames while UI dumps were fine; force-stop and relaunch fixes it. Coverage overcounts composables that only use members of unknown objects (the checker is permissive about types).
- Follow-ups: P4 sign-in UI, then invite the user to existing template projects; P4 delete project (local) for stuck `SettingUp` apps; P2/plan rewrite: imported apps without `shroud.yaml` and the subset docs for imports; B2 move repos to user accounts and enable secret scanning + push protection on generated repos; delete test repo `shroud-labs/shroud-p1-demo` when no longer needed (ask user). **Before P2: rewrite the plan for on-device compilation without Play (user decision).**

### Plan revision: on-device compilation, no Play (2026-12-19)
- Done: rewrote `docs/ARCHITECTURE.md` (embedded compiled run, platform + downloaded libraries, same-UID `:preview`, user's own Anthropic key, Publish = Create APK or Publish to GitHub with `shroud-bot` as collaborator in the user's repo, GitHub Releases distribution) and phases 4–7 of `docs/EXECUTION_PLAN.md`. Phase 4 is now "Compiled runtime" (C1–C6), features moved to phase 5 (P2–P6), robustness to 6, backend + release to 7. Old B3 folded into C1/C3, B4 (Play) dropped.
- Files/modules: `docs/ARCHITECTURE.md`, `docs/EXECUTION_PLAN.md`, `docs/OPEN_QUESTIONS.md` (Q2, Q4 resolved, Q3 superseded, Q9 dropped), `CLAUDE.md`, `brain/decisions.md`, journals renamed (`phase-4-runtime`, new `phase-5-features`, `phase-6-robustness`, `phase-7-backend-release`), `topics/compiled-preview.md`.
- Verified: docs only; no code changed.
- Gotchas: the user's publish flow puts `shroud-bot` on user repos, so the bot token must stay off release APKs; until B2 only debug builds with `dev_secrets` can publish to GitHub.
- Follow-ups: C4 updates the skills' build commands (`assemblePlayDebug`/`assembleDevDebug`) and the CI workflow when flavors go away. C2 asks the user before adding platform runtime dependencies. P6 asks before bundling aapt2.

### C1 engine:compiler (2026-12-19)
- Done: `engine:compiler` with the `:compiler` bound service (AIDL, Bundle protocol, dex returned as file paths), `ProjectLayout` (modules from settings, deps, topo order, app modules skipped), K2 fragments for `commonMain`/`androidMain` expect/actual, D8, per-module cache keyed by source hash, `CompilerClient` (death/timeout → `CompileOutcome.Failed`), `CompilerValidator`. New `CodeValidator` in core:domain (`PreviewEngine` extends it): the agent depends on it; dev binds the compiler, play the interpreter. Koin now starts only in the main process. Toolchain assets come from the new build-logic plugin `shroud.android.compiler.toolchain`.
- Files/modules: `engine/compiler/**` (JDK stubs moved from `spikes/s4`), `build-logic/.../CompilerToolchainConventionPlugin.kt` + `CopyCompilerToolchain.kt`, `core/domain/CodeValidator.kt`, `PreviewEngine.kt`, `engine/agent` (`validator`, tool text, `ValidatorUnavailableException` → `Failed(reason)`), `app` (dev flavor dep + plugin, `FlavorModule`s, `ShroudApplication`, `androidTestDev/CompilerDeviceTest`), catalog (kotlin-compiler-embeddable, compose plugin embeddable, r8, stax-api).
- Verified: 9 host tests (real kotlinc + D8 on JVM). Emulator `CompilerDeviceTest` 4/4: template compiles (cold 3.2–3.8 s, warm 1.5–1.8 s, cache hit ≤6 ms), type error → `HomeContent.kt` right line, `killProcess` of `:compiler` mid-compile → `Failed`, test process alive, restarted compiler compiles; real agent run "add a button under the title" validated by the compiler (2 compiles) and completed. Other module tests, lint (no new findings), play + dev debug assemble, dev app launches with its project list. Not verified: physical device, dev R8 release build, `engine:git` tests (untouched).
- Gotchas: the runtime-classpath `android-classes-jar` transform drops `META-INF/*.kotlin_module` → "Unresolved reference" for top-level functions only; use raw AAR `classes.jar`. `/*` inside KDoc (`META-INF/*.kotlin_module`) opens a nested comment and breaks build-logic. On the JVM test, `-no-jdk` needs the SDK `android.jar` for `java.*`. K2 reports an initializer mismatch at the `=` column. A changed module replaces its cache entry, so earlier `Compiled` dex paths become invalid.
- Follow-ups: C3 reads dex bytes immediately and keeps the last good bytes itself; C3 entry detection. C2 replaces the "everything in Shroud's runtime classpath" set with the pinned platform and shrinks `android.jar` (assets ~100 MB). C4 drops the flavor selector in the toolchain plugin and the `PreviewEngine : CodeValidator` link, and moves `CompilerDeviceTest` to `androidTest`. P2: unbind `CompilerClient` when Studio closes; cancel in-flight compiles. C5: intermediate source sets, Java sources in `androidMain`.

### C2 Platform library set (2026-12-19)
- Done: platform catalog `gradle/platform.versions.toml` (`shroudPlatform`, wrapped-app coordinates: CMP 1.13, icons, lifecycle 2.11, nav3 1.2, Koin 4.2.2 compose, coroutines, serialization, datetime 0.8.0, Ktor 3.6.2 + logging), added to the dev flavor by the toolchain plugin. Toolchain = resolved platform closure only, jars stripped, `android.jar` classes only, Compose + serialization kotlinc plugins, `platform.json` manifest. New `engine:libraries` (`PlatformManifest`, `MavenVersion`, `PlatformManifestSource`, Koin module in dev). R8 keeps for all platform packages + build-time coverage check. Template PR #6 pins the template to the catalog. User decisions: Nav3 only, extras icons/datetime/ktor-logging, dev only until C4, bundle the serialization plugin.
- Files/modules: `gradle/platform.versions.toml`, `settings.gradle.kts`, `gradle/libs.versions.toml`, build-logic `CompilerToolchainConventionPlugin.kt`, `CopyCompilerToolchain.kt`, `ProjectExtensions.kt`, `engine/libraries/**`, `engine/compiler` (`Toolchain.plugins`, `ToolchainInstaller`, `consumer-rules.pro`, serialization plugin dep), `app` (dev deps, dev `FlavorModule`, `androidTestDev/PlatformDeviceTest` + `assets/platform-sample`).
- Verified: emulator `PlatformDeviceTest` 2/2 (manifest; sample app with Ktor + Koin + ViewModel + Nav3 + `@Serializable` + datetime + icons compiles, cold 4.6 s, dex 67 KB); `CompilerDeviceTest` 4/4 on the new classpath (template cold 3.2 s, warm 1.8 s; agent test skipped, no key); unit tests of all modules except engine:git; lint (only pinned-version warnings); play + dev debug and dev **release** (R8) assemble; release dex contains the platform classes by name (HttpClient, NavDisplayKt, KoinApplicationKt, TimeZone, RefreshKt, serialization plugin registrar). Sizes: dev debug 128.6 → 111.8 MB, assets 74 → 44 MB, dev release 76.9 MB, play unchanged 36.6 MB. Not verified: running the R8 release build on a device, the sample app *running* (C3), physical device.
- Gotchas: the serialization plugin needs kotlinx-serialization-core's `MANIFEST.MF` ("core version is unknown"). CMP Android artifacts are empty redirects to AndroidX (no duplicate classes). Catalog named `platform` would clash with Gradle's `platform()`. AGP 9 variant API has no `proguardFiles`. **The host disk filled up** (138 MB free) during the release build: installs failed and the emulator/adb hung, `adb reboot` didn't come back. Deleting release intermediates freed 1.2 GB (4.1 GB later).
- Follow-ups: C3 runs the sample app embedded (good crash/library fixture). C4 makes the platform deps app-wide and drops the flavor selector. C5 uses `PlatformManifest.match` for resolution; Navigation Compose 2.x apps go through downloads. Possible: ABI-only compile jars to shrink assets further.

### C3 engine:preview (embedded run) (2026-12-19)
- Done: `engine:preview`. `CompiledPreview` is the dev `PreviewEngine` (compile → entry → staged dex → render, restart, attach/detach, select mode, hit test, describe). `PreviewService` in `:preview` (InMemoryDexClassLoader, ComposeView in SurfaceControlViewHost, own crash handler, pong heartbeat). `EntryFinder` (`shroud.yaml` `entry:` or `setContent { X() }`), `DexSnapshots` (staged/good), `ProjectContext`, `PreviewOwner` (incl. Nav3's NavigationEventDispatcher) and `SemanticsProbe`. Dev-only Preview lab activity. Template PR #7: Koin starts in `App()`, `shroudId` sets a semantics property. User decisions: template Koin in `App()`, semantics key, counter only in a test fixture, dev lab as host.
- Files/modules: `engine/preview/**`, `core/domain/PreviewEngine.kt` (`PreviewLoadResult.Failed`), `settings.gradle.kts`, `app/build.gradle.kts` (dev minSdk 30, dev dep), `app/src/dev/{AndroidManifest.xml,res/values/strings.xml,kotlin/.../lab/*,kotlin/.../di/FlavorModule.kt}`, `app/src/androidTestDev/{kotlin/.../PreviewDeviceTest.kt,assets/preview-template/**,assets/platform-sample/.../MainActivity.kt + JokeViewModel println}`, `docs/ARCHITECTURE.md` §1b/§3 wording.
- Verified: `PreviewDeviceTest` 4/4, twice in a row, on the emulator (Pixel_10_Pro API 37, cold-booted this session). Template + counter runs and counts. Composition/onClick/coroutine crashes → `PreviewCrashed` with the stack trace, infinite loop → `PreviewHung`; same Shroud pid; restart runs the last good build in a new pid. Select mode: `home/title`, `home/add`, ancestor `home/root`. Platform sample runs (its joke API was returning 503). `PlatformDeviceTest` 2/2, `CompilerDeviceTest` 4/4 (agent test skipped, no key). Unit tests of all modules except engine:git. Lint on engine:preview and dev app: clean apart from `ObsoleteSdkInt` in shared main code, which shows only because of dev minSdk 30. play + dev debug assemble. Template: Android assemble + iOS Kotlin compile + app launched. Not verified: physical device, R8 release build running the preview, rotation and resize, the screenshots' crash card in Studio (P2).
- Gotchas: same-process re-render → `HomeViewModel cannot be cast to HomeViewModel` (Koin global context of the old class loader), hence a fresh process per build. Android's default crash handler blocked `:preview`'s main thread, so a crash looked like a hang. A SurfaceView re-added by Compose after a crash never got a surface, while toggling visibility works. ART regex needs `\}`. The lab's selection line appearing moved the surface mid-test (now always shown). `setSelectMode` is oneway, so a tap can overtake it.
- Follow-ups: P2 Studio (crash card + Fix/Undo from `PreviewStatus.Stopped`, back gesture into `:preview`, highlight selection bounds, unbind on close, insets). C4 report: entry found via `EntryFinder`, Koin started outside composables, minSdk 30 app-wide, drop `PreviewEngine : CodeValidator`. C6 resources via `ProjectContext`. Merge template PR #6 then #7.

## Phase summary

_Written when the phase ends. The next phase reads only this block._

- Outcome:
- What the next phase inherits:
- Open risks:
