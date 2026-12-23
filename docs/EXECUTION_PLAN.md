# Shroud execution plan

Source of truth for *what to do next*. Design reasons are in `docs/ARCHITECTURE.md`; history is in `.claude/brain/phases/`.

**Status values:** `TODO`, `IN PROGRESS`, `DONE`, `BLOCKED (reason)`, `DROPPED (reason)`.
**Picking a task:** the first `TODO` in the current phase whose dependencies are all `DONE`.
**Phase end:** write the phase summary in the journal, update `HANDOFF.md`, commit, and ask the user to `/clear`.

## Progress

| Phase | Status | Journal |
|---|---|---|
| 0 Spikes (go/no-go) | DONE | `phases/phase-0-spikes.md` |
| 1 Foundation | DONE | `phases/phase-1-foundation.md` |
| 2 Template | DONE | `phases/phase-2-template.md` |
| 3 Engines | DONE | `phases/phase-3-engines.md` |
| 4 Compiled runtime | DONE | `phases/phase-4-runtime.md` |
| 5 Features | DONE | `phases/phase-5-features.md` |
| 6 Robustness | DONE | `phases/phase-6-robustness.md` |
| 7 Backend + release | DONE | `phases/phase-7-backend-release.md` |
| 8 Agent quality + hardening | IN PROGRESS | `phases/phase-8-agent-quality.md` |

**Plan revised 2026-12-19:** on-device compilation, no Google Play, interpreter removed (see `brain/decisions.md`, ARCHITECTURE §1).

---

## Phase 0: Spikes (go/no-go)

Throwaway code lives in `spikes/<id>/`. Its result decides the design. Record every outcome in `brain/decisions.md`.

### S1 Play policy check: DONE
- **Goal:** confirm that an interpreted preview of LLM-generated Kotlin source is acceptable under Google Play's Device and Network Abuse policy, and that compiled dex loading is not.
- **Deps:** none.
- **Do:** read the current policy text and write findings to `brain/topics/play-policy.md`. Draft the question to Play developer support for the user to send.
- **Accept:** the note exists with quotes + links, the recommendation is confirmed or changed, and the decision is logged.
- **Docs:** ARCHITECTURE §1.

### S2 Interpreter prototype: DONE
- **Goal:** prove that a Kotlin/Compose subset can be parsed and rendered on device, with tap → source range mapping.
- **Deps:** none.
- **Do:** pick the parser (tree-sitter-kotlin JNI vs Kotlin PSI on ART; measure APK size, parse speed, ART compatibility). Render a hardcoded Hello World (`Column`, `Text`, `Button`, `remember { mutableStateOf }`, `onClick` incrementing a counter). Add a node error boundary: one deliberately broken node shows a placeholder and the rest renders. Tapping a node returns file + line range.
- **Accept:** the demo runs on a physical device, a counter click works, the broken node doesn't crash, and taps report correct ranges. The parser choice is logged in decisions.
- **Docs:** ARCHITECTURE §1, §1b-B, §3. Skills: `jetpack-compose-performance`.
- **Result:** hand-written subset parser chosen (see decisions). Verified on an emulator, not a physical device (user-approved); recheck on a phone when available.

### S3 Git + PR on device: DONE
- **Goal:** clone a public repo, commit, push a branch and open a PR from an Android device.
- **Deps:** none.
- **Do:** JGit over HTTPS with a fine-grained PAT of a **test bot account** (entered at runtime, never committed), on a throwaway public repo. Open the PR via the GitHub REST API.
- **Accept:** the PR is visible on GitHub with the bot as author, and the token is not present anywhere in the repo or APK. Gotchas go in `brain/topics/git-on-android.md`.
- **Docs:** ARCHITECTURE §5.

### S4 Compiled preview feasibility (dev flavor): DONE
- **Goal:** find out whether embedded `kotlinc` + Compose compiler plugin + D8 can compile one composable on device and load it in an `isolatedProcess`.
- **Deps:** none. Timebox: 3 days.
- **Accept:** works, or a documented no-go with reasons. If it's a no-go, drop B3 and note that the dev flavor uses the interpreter only.
- **Docs:** ARCHITECTURE §1, §1b-B.
- **Result:** go. Compiles and renders on device, and a crash stays in the preview process. `isolatedProcess` can't create Views, so the preview uses a plain separate `:preview` process (see decisions, `brain/topics/compiled-preview.md`). Emulator only.

**Phase 0 exit:** S1–S3 are DONE (S4 DONE or DROPPED), and the decisions are logged. If S1 or S2 fails, stop and re-plan with the user before Phase 1.

---

## Phase 1: Foundation

### F1 Gradle + build-logic: DONE
- **Deps:** Phase 0.
- **Do:** pin versions in the catalog. Add `build-logic` convention plugins `shroud.android.library` and `shroud.android.feature` (Compose, Koin, lifecycle). Create the `app` module with `play`/`dev` product flavors. Set minSdk 26.
- **Accept:** `./gradlew :app:assemblePlayDebug :app:assembleDevDebug` passes. Toolchain facts go in `brain/topics/toolchain.md`.

### F2 core:designsystem: DONE
- **Deps:** F1.
- **Do:** theme, tokens, base components, `ObserveAsEvents`, `ShroudPreview` helper. Ask the user about the visual direction first.
- **Accept:** a component gallery preview renders in light and dark. Skills: `compose-previews`, `compose-accessibility`.

### F3 core:domain: DONE
- **Deps:** F1.
- **Do:** pure Kotlin `Project`, `ChangeRequest`, `ChangeSet`, `PipelineState` (sealed, including `Failed`, `FixLoop`, `Conflict`, `OfflineQueued`), `BuildRun`, and `CodeAgent`, `PreviewEngine`, `GitRepository` interfaces.
- **Accept:** compiles, with no Android dependency.

### F4 core:data: DONE
- **Deps:** F1, F3.
- **Do:** DataStore, Keystore-backed `SecretStore`, `ConnectivityMonitor` (Flow), and per-project storage namespaces.
- **Accept:** a debug screen or log shows the connectivity flow and a stored and read secret on device.

### F5 App shell: DONE
- **Deps:** F2, F4.
- **Do:** `ShroudApplication` starts Koin once per process, Navigation 3 back stack, empty Projects start screen, `play`/`dev` flavor DI bindings.
- **Accept:** installs and launches; rotation keeps state.

### F6 CI for Shroud: DONE
- **Deps:** F1.
- **Do:** GitHub Actions workflow: assemble both flavors, lint.
- **Accept:** green run (once the Shroud repo has a remote; ask the user which).

---

## Phase 2: Template (separate repo: `shroud-template-hello`)

### T1 Hello World KMP template: DONE
- **Deps:** Phase 1 (toolchain decided).
- **Do:** KMP Android + iOS, Compose Multiplatform, Nivali architecture inside, one Home screen with a title. Add `shroud.yaml` (preview entry, subset version, API spec paths), an in-repo `CLAUDE.md` with rules and the interpreter subset, a `Modifier.shroudId()` (no-op in release), `api/` for OpenAPI specs, pinned versions.
- **Accept:** builds for Android and the iOS simulator, and S2's interpreter renders its Home screen.
- **Result:** `github.com/shroud-labs/shroud-template-hello`. Android debug and release build and run; iOS Kotlin compiles (klib), but the simulator link and app build are unverified (no Xcode on the dev Mac) and move to T2's macOS CI.

### T2 Template CI: DONE
- **Deps:** T1.
- **Do:** workflows for PR checks (compile Android + iOS link), Firebase App Distribution and TestFlight uploads (secrets from CI only), and documented branch-protection setup.
- **Accept:** a PR on the template shows the required check, and merging is blocked when it's red.
- **Result:** `ci.yml` (Android + iOS incl. unsigned `xcodebuild` simulator app build, aggregated into the required `CI passed` check), `distribute.yml` (Firebase/TestFlight, skipped until secrets exist), `scripts/protect-main.sh` + `docs/CI.md`. Branch protection is on for the template's `main`. Uploads are untested until store accounts exist.

### T3 Secrets hygiene: DONE
- **Deps:** T1.
- **Do:** `.gitignore` rules, a secret-scan regex set (shared later with engine:git), and push-protection instructions.
- **Accept:** committing a fake key is caught by the scan.
- **Result:** `scripts/secret-patterns.json` (shared with engine:git) + `scripts/secret-scan.py`, opt-in pre-commit hook, `Secret scan` CI job inside `CI passed`, hardened `.gitignore`, `docs/SECURITY.md`. A fake secret added and removed in a throwaway PR failed CI. Template PR #3 (stacked on #1) is open. Push protection is not enabled yet.

---

## Phase 3: Engines

### E1 engine:workspace: DONE
- **Deps:** F3, F4, T1.
- **Do:** per-project checkout dirs, file index, `shroud.yaml` parsing, bootstrap from the template.
- **Accept:** creating a project from the template on device produces a valid checkout.

### E2 engine:git: DONE
- **Deps:** E1, S3.
- **Do:** clone, session branches `shroud/<date>-<slug>`, commit, fetch, push (never force), revert, merge detection, pre-commit secret scan.
- **Accept:** instrumented test against a throwaway repo.

### E3 engine:github: DONE
- **Deps:** E2.
- **Do:** OAuth device-flow sign-in (user identity), PR create/update/merge, Actions run polling, logs fetch. Token source is an interface: debug PAT now, backend-minted GitHub App token later (B2).
- **Accept:** opens a PR and reports CI status on device.

### E4 engine:runtime (interpreter v0): DONE
- **Deps:** S2, T1, F3.
- **Do:** production version of S2. Add a versioned subset spec (`brain/topics/interpreter-subset.md`), per-node error boundaries, a guarded dispatcher with `CoroutineExceptionHandler` for lambdas and effects, execution budgets (instruction count + timeout), and a node-ID → source map. `validate()` returns diagnostics for the agent.
- **Accept:** renders the template, and each crash fixture (throw in composition, in onClick, in a coroutine, infinite loop) leaves Shroud alive with an error placeholder.

### E5 engine:agent: DONE
- **Deps:** E1, E4.
- **Do:** `AnthropicCodeAgent` on the Anthropic Java SDK. Model `claude-opus-5-5`, adaptive thinking, explicit effort, streaming, `fallbacks: "default"`. Text editor tool `text_editor_20250728` plus `list_files`, `get_selected_node`, `validate`, `read_api_spec`. Fix loop of at most 3. Prompt caching (stable prefix first). API key from the debug settings only. Load the `claude-api` skill before writing code.
- **Accept:** "add a button under the title" on the template produces a validated edit and a plain-language summary. Prompting notes go in `brain/topics/agent-prompting.md`.

### E6 engine:voice: DONE
- **Deps:** F3.
- **Do:** `SpeechRecognizer` wrapper exposing a Flow of partial and final transcripts, with permission handling. Skills: `android-permissions-security`.
- **Accept:** live Czech and English transcripts on device.
- **Result:** cs/en transcripts verified on the emulator from recorded speech; live-mic check by a person is still pending (`topics/voice.md`).

---

## Phase 4: Compiled runtime

Goal: the wrapped app, compiled on the phone, runs embedded in Shroud, and a broken app can't take Shroud down. Read `brain/topics/compiled-preview.md` (S4) before any C task.

### P1 Projects: DONE
- **Deps:** E1–E3.
- **Do:** list projects, create from template (public repo; ownership per OPEN_QUESTIONS), import repo, compatibility report ("Shroud can preview X% of this app").
- **Accept:** both flows work end to end on device.
- **Result:** create (repo in `shroud-labs`, protected `main`) and import (report, add, cancel, errors) verified on the emulator. Collaborator invite needs sign-in UI (P4); resume after a failed GitHub step not exercised on device. The create flow becomes local-only and the report is rewritten under the revised plan (C4, P5).

### C1 engine:compiler: DONE
- **Deps:** S4, E1.
- **Do:** production version of the S4 compiler in a `:compiler` process (bound service, binder API, request/response by project and source set). Multi-file, multi-module KMP compile: `commonMain` + `androidMain` source roots, `-Xmulti-platform`, `expect`/`actual`, module order from `settings.gradle.kts`. D8 to dex bytes. Diagnostics parsed into `file:line:col` + message. Per-module dex cache keyed by source hash. Swap the agent's `validate` tool from the interpreter to the compiler. Spike JDK stubs and packaging move from `spikes/s4` into the module.
- **Accept:** the template app compiles on the emulator (timings logged in the topic note). A type error returns the right file and line to the agent. Killing `:compiler` mid-compile gives `Failed` and Shroud stays alive. The agent's "add a button under the title" run validates through the compiler.
- **Docs:** ARCHITECTURE §1, §1b. Skills: `shroud-architecture`.
- **Result:** template compiles in `:compiler` on the emulator (cold 3.2–3.8 s, warm edit 1.5–1.8 s, cache hit <10 ms; `brain/topics/compiler.md`). Type error returns file + line; killing `:compiler` mid-compile gives `Failed` and the compiler restarts; the agent's "add a button under the title" run validated through the compiler. Dev flavor only until C4. Not verified: physical device, dev R8 release rebuild.

### C2 Platform library set: DONE
- **Deps:** C1.
- **Do:** define the pinned platform (Compose, AndroidX lifecycle/viewmodel/navigation, coroutines, serialization, Ktor client, Koin; CMP ↔ AndroidX version map) as a version catalog shared by Shroud and the template. Ship compile-only jars as assets (shrink `android.jar` to a stub, drop unused jars) and keep R8 rules so the runtime classes stay. Write the platform manifest (`engine:libraries`) the resolver and the report use. Pin the template to it (template repo PR).
- **Accept:** a sample app using Ktor + Koin + ViewModel + Navigation compiles on the device against the platform. APK size before/after logged.
- **Docs:** ARCHITECTURE §1. **Ask the user** before adding the new runtime dependencies to Shroud.
- **Result:** `gradle/platform.versions.toml` (catalog `shroudPlatform`) is the platform; the dev flavor depends on it and the toolchain ships only its resolved closure (`brain/topics/libraries.md`). Sample app (Ktor + Koin + ViewModel + Nav3 + `@Serializable`) compiles on the emulator in 4.6 s. Dev debug APK 128.6 → 111.8 MB, toolchain assets 74 → 44 MB, dev release 76.9 MB. Template PR #6. Nav Compose 2.x left to C5 (user decision). Not verified: the R8 release build running on a device.

### C3 engine:preview (embedded run): DONE
- **Deps:** C1, C2.
- **Do:** `CompiledPreview` as the `PreviewEngine`. `:preview` process + `SurfaceControlViewHost` + Studio-side `SurfaceView` (Z order on top). Entry composable from `shroud.yaml` or detected from `MainActivity`'s `setContent`. Crash report via uncaught handler + `linkToDeath`, heartbeat watchdog for hangs, last-good dex fallback, per-project `Context` wrapper (own `filesDir`). `:preview` never touches `SecretStore` or the Koin graph. `Modifier.shroudId` as a semantics tag + tap hit test returning the ID.
- **Accept:** the template runs embedded and its counter works. Crash fixtures (throw in composition, in `onClick`, in a coroutine, infinite loop) each show the crash card and Shroud's pid is unchanged. A tap in select mode returns the right `shroudId`.
- **Docs:** ARCHITECTURE §1b-B, §3. Skills: `edge-to-edge`, `jetpack-compose-performance`.
- **Result:** `engine:preview` (`CompiledPreview`, `:preview` `PreviewService`, `EntryFinder`, last-good dex snapshots, per-project `Context`, semantics hit test) plus a dev-only Preview lab (`brain/topics/preview.md`). Emulator `PreviewDeviceTest` 4/4: the template plus a counter (test fixture; the template has no counter) runs embedded and counts. Composition, `onClick` and coroutine throws give `PreviewCrashed` with the stack trace, the infinite loop gives `PreviewHung`, Shroud's pid is unchanged and restart runs the last good build in a fresh process. Select mode returns `home/title`, `home/add` and the nearest ancestor `home/root`. The C2 sample (Koin, Nav3, Ktor, ViewModel) runs too. Template PR #7: Koin starts in `App()`, `shroudId` sets a semantics property. Each build runs in a fresh process. Not verified: physical device, R8 release build.

### C4 Remove interpreter and flavors: DONE
- **Deps:** C1, C3.
- **Do:** delete `engine:runtime` (interpreter, subset checker, `InterpretedPreview`), the `play`/`dev` flavors and the Play-only parts. Dev-only screens and the `dev_secrets` importer move to the `debug` build type. minSdk 30. Rewrite the compatibility report: KMP / CMP / Android / iOS, entry composable found, every library in the platform or resolvable (resolution itself lands in C5; until then "needs download"), platform new enough, no KSP/kapt/native. Update the skills' build commands (`shroud-next-task`, `shroud-architecture`), `CLAUDE.md` and the CI workflow.
- **Accept:** `./gradlew :app:assembleDebug :app:assembleRelease` builds with no flavors. Tests and lint pass. The import report for the template says "Shroud can run this app".
- **Result:** `engine:runtime`, flavors and `AppFlavor` gone; debug-only parts in `app/src/debug`; minSdk 30. New import check in `engine:libraries` (catalog + build files as text, platform match, entry, blockers incl. Koin outside the composable). Debug + release (R8) build, unit tests and lint pass. On the emulator the template report says "Shroud can run this app" after template PR #8 (re-landed #7 on `main`). Not verified: device test suites after the move, physical device.

### C5 Downloaded libraries: DONE
- **Deps:** C2, C4.
- **Do:** read dependencies from `libs.versions.toml` + `build.gradle.kts` (text). Resolve from Maven Central + Google Maven (POM + Gradle module metadata, KMP `-android` variants, transitive deps; the platform wins on conflicts). Download, D8 once, cache per coordinate (`noBackupFilesDir`), per-project classpath manifest fed to C1 and C3. Offline uses the cache. Unsupported cases (KSP, kapt, native `.so`, newer platform) go to the report.
- **Accept:** an imported app using a non-platform library (e.g. Coil) compiles and runs embedded. A second compile is offline-capable. A KSP-based app is reported, not crashed.
- **Result:** `engine:libraries` resolves (Gradle module metadata + POM with parents/properties/BOMs, KMP `-android` redirects, highest version wins, platform wins), downloads into `noBackupFilesDir/libraries/maven`, extracts AARs and writes `<project>/build/libraries.json`; `:compiler` dexes each jar once next to it. Template + Coil 3.6.3 (6 jars) compiles and shows its image embedded on the emulator; offline re-resolve and recompile reuse the cache; KSP and unknown libraries are reported. Not verified: physical device, a library that needs its Android resources (`R`).

### C6 Compose resources: DONE
- **Deps:** C3.
- **Do:** generate `Res` accessors for `composeResources/` (strings, drawables incl. vector XML, fonts) the way the CMP Gradle plugin does, compile them with the app, and serve the resource files to the `:preview` process.
- **Accept:** `JetBrains/compose-multiplatform-ios-android-template` (0% with the interpreter) runs embedded, including its image and `AnimatedVisibility`.
- **Result:** the acceptance repo turned out to be archived (2023, CMP 1.5.11, pre-1.6 `painterResource(String)`), so both APIs are supported (user decision): `:compiler` generates `Res` + `.cvr` strings for `composeResources/` and merges Java resources/assets into one folder; `:preview` serves it via `ResourcesLoader`/`AssetsProvider` and a resource class loader, and starts downloaded libraries' `ContentProvider`s (components-resources is downloaded, not bundled). Emulator: the JetBrains template (as a test fixture) and a `composeResources` app (drawable, strings, plurals, font, files) both show their image after the `AnimatedVisibility` toggle (`brain/topics/resources.md`). Not verified: physical device, R8 release build.

**Phase 4 exit:** the template and the JetBrains template both run embedded; the agent validates through the compiler; no interpreter code remains.

---

## Phase 5: Features

### P2 Studio: DONE
- **Deps:** C3, E5, E6, P1.
- **Do:** full-screen embedded app, overlay with mic and text input, select mode, `StudioCoordinator` driving `PipelineState` (agent → compile → preview → approval → local commit), change cards (summary, before/after, Accept / Try again / Undo), crash card with Fix it / Go back. No publishing here.
- **Accept:** say a change, see the recompiled app with it, accept, and find a local commit on the session branch.
- **Result:** `feature:studio` + `StudioCoordinator` (`brain/topics/studio.md`). On the emulator, a typed change on the selected title ran through agent, compiler and preview to a review card with before/after pictures; Keep it made a local commit on `shroud/20261219-changes`; a crash card and Go back worked with Shroud's pid unchanged. The overlay is a bottom panel because the embedded surface draws above Shroud (decisions.md). `load()` now completes on the first frame. Not verified: a spoken request end to end (no emulator mic input; the mic flow up to listening was), Fix it / Try again on device (unit tests), physical device, R8 release.

### P3 Changes: DONE
- **Deps:** P2.
- **Do:** change history, Undo (revert) shown as "go back", conflict screen (combine with AI / keep mine / keep theirs).
- **Accept:** undo and a simulated conflict both work.
- **Result:** history, Go back and the conflict screen live in Studio (`brain/topics/studio.md`). On the emulator Go back reverted the newest change; a simulated conflict (local `file://` remote) went through Keep theirs → Go back → Let Shroud combine them (real agent) → Keep it, ending in a merge commit. Not verified: a conflict with a real GitHub repo, physical device, R8 release.

### P4 Settings + dev mode: DONE
- **Deps:** F5.
- **Do:** GitHub sign-in (device flow), **own Anthropic API key** entry (Keystore) with a usage summary, model choice, delete project. Dev mode (debug builds only): raw diffs, token usage, bot token entry.
- **Accept:** a user with no `dev_secrets` can enter a key and run the agent. Dev-only fields are absent from the release build.
- **Result:** `feature:settings` (`brain/topics/settings.md`). On the emulator, with the key removed, Studio showed "Add your Claude key"; the key typed in Settings was checked and saved, and Try again ran the real agent to a review card. Settings showed the estimated cost ($0.07). Models: Opus 5.5 (default), Sonnet 5.5, Fable 5.2. The release APK contains no developer strings or test tags. Not verified: completing GitHub sign-in (needs a browser approval), deleting a project on device, physical device.

### P5 Publish: DONE
- **Deps:** P2, P4.
- **Do:** Publish screen with two choices. **Publish to GitHub:** connect a repo (paste link, explain "add `shroud-bot` as a collaborator", check and accept the invitation as the bot), push the session branch, open the PR, poll CI, squash-merge when green. **Create APK:** CI artifact for connected projects (workflow dispatch + artifact link), on-phone build once P6 lands. Make P1's create flow local-only (no `shroud-labs` repo).
- **Accept:** a local project is published to a test repo in another account with the bot as collaborator, and the PR merges after green CI. A connected project gets an APK link from CI.
- **Note:** publishing to GitHub uses the bot token from `dev_secrets` until B2. Release builds show it as unavailable.

### P6 On-phone APK build: DONE
- **Deps:** C5, C6, P5.
- **Do:** spike first (aapt2 for Android arm64 in the APK as a native executable, or a pure-Java resource compiler; manifest merge). Then `engine:apk`: resources + manifest, all code dexed (app + platform + libraries, multidex), apksigner with a per-project key stored on the device, install via `PackageInstaller` (`REQUEST_INSTALL_PACKAGES`, update without prompt where Android allows).
- **Accept:** Create APK on the phone, offline, installs the template app as its own app and it starts.
- **Ask the user** before adding the aapt2 binary or new dependencies.

---

## Phase 6: Robustness

| ID | Task | Deps | Accept |
|---|---|---|---|
| R1 | Crash-isolation fixtures as instrumented tests (throw, onClick, coroutine, hang, OOM, compiler OOM). **DONE** | C3, P2 | All fixtures pass; Fix/Undo offered |
| R2 | Offline queue: WorkManager push queue, offline UI states. **DONE** | E2, P5 | Airplane-mode flow compiles, commits locally and pushes later |
| R3 | AI conflict resolution with preview + confirm. **DONE** | P3, E5 | Conflicting remote change merged via agent, previewed, confirmed |
| R4 | CI-red auto-fix loop (CI log → agent → new commit). **DONE** | E3, E5, P5 | A deliberately broken PR turns green without user code edits |
| R5 | Agent eval set: 30–50 recorded requests on fixed snapshots. **DONE** | E5, C1 | Script reports pass rate; baseline logged in decisions |

## Phase 7: Backend + release

| ID | Task | Deps | Accept |
|---|---|---|---|
| B2 | Bot credential backend (DONE 2026-12-20; release-build publish verified in B3): Cloudflare Worker that mints 1-hour, single-repo GitHub App installation tokens for users signed in with the GitHub device flow, after checking the App is installed and the user can write. Device pushes, opens PRs, merges and dispatches workflows with that token. Onboarding becomes "install the Shroud app on your repo" (decisions 2026-12-20 B2). **Required before Shroud goes to other users.** | E3, P5 | Release build publishes to GitHub; no long-lived bot credential on the device |
| B3 | Release distribution (DONE 2026-12-20; v0.1.0 published): signed release APK on GitHub Releases per tag (key in CI secrets), in-app update check | C4 | A tagged release produces an installable signed APK |
| B1 | LLM proxy backend + `BackendCodeAgent` (optional; users keep their own key until then). **DROPPED 2026-12-20** (user: keep bring-your-own-key for now; revisit together with Q5) | E5, R5 | Eval pass rate ≥ the direct-SDK baseline; no key needed on the device |

Dropped 2026-12-19: old B3 "dev-flavor compiled preview" (now C1/C3), B4 "Play release checklist" (no Google Play).

---

## Phase 8: Agent quality + hardening

Added 2026-12-20 from the user's choices (decisions "Phase 8 scope"). A1–A3 change the agent's prompt or the template, so each ends with an eval run against the R5 baseline (`topics/agent-evals.md`, ~$4 per full run). H1 and H2 do not depend on the A tasks. I1–I4 (Android import) were inserted on 2026-12-20 from the user's choices (decisions "Android import"); they run after A3 and before H1. Open questions Q10–Q12 must be answered before I3 (Q10, Q11) and I2 (Q12).

| ID | Task | Deps | Accept |
|---|---|---|---|
| A1 | **DONE 2026-12-20** (evals 40/40, template `63a75c2`). `shroud.yaml` v2 + `ShroudConfig`: top-level `entry:` (file + function), drop `subset`/`preview`, still read v1. A repo without `shroud.yaml` falls back to `EntryFinder` instead of being refused (no "check your internet" card). Template `CLAUDE.md`/README lose the interpreter text and describe on-device compilation. Bump `templateRef` in `cases.json`, re-baseline. Topics: `workspace.md`, `template.md`, `preview.md`, `agent-evals.md` | R5 | `dark-mode-switch` and `loading-spinner` pass; JetBrains `compose-multiplatform-template` imports and runs; eval pass rate ≥ 38/40 |
| A2 | **DONE 2026-12-20** (evals 46/46, template `22bd00e`). Project conventions + design system in the agent context. The agent reads the wrapped repo's own rules (root and module `CLAUDE.md`, `AGENTS.md`, `.claude/skills/*/SKILL.md`) and a scan of its design system (theme/`MaterialTheme` setup, color schemes and tokens, typography, shapes, shared components such as `*Button`/`*Card` under a designsystem/ui/theme package), and gets them in the cached project block. Precedence, stated in `AgentPrompt.ROLE`: **project rules > Shroud default app patterns > generic Compose**. ROLE asks for expert-level Android/CMP code (state hoisting, stable params, `Modifier` first optional param, theme tokens, accessibility). Shroud's default app patterns (Contract + sealed UiState + UiEvent + ViewModel, one `combine` + `stateIn`, Koin constructor injection, Nav3; adapted from `shroud-architecture` to wrapped apps) ship in the template as `.claude/skills/app-architecture/SKILL.md` and are injected for imported repos that have no rules of their own. Size budget for the block; no secrets read (respect the secret scan rules). New eval cases | A1 | New eval cases: a snapshot with its own theme + components → the agent uses `MaterialTheme.colorScheme`/the project's components, no new hardcoded `Color(0x…)`; a snapshot whose skill contradicts the default pattern → the project's skill wins; a new screen in the template follows Contract/UiState/ViewModel. Pass rate ≥ baseline |
| A3 | **IN PROGRESS** (implemented, template `e5a0501`; full eval run pending: API credit ran out). Platform catalog: add DataStore Preferences KMP (`androidx.datastore:datastore-preferences` + `datastore-preferences-core`, user choice 2026-12-20) with its closure (okio), `-keep` in `engine/compiler/consumer-rules.pro`, platform sample + `PlatformDeviceTest`. Tell the agent which libraries the platform provides (kotlinx-datetime is already there but the agent declines dates), e.g. a generated list in the project block or via `read_api_spec`. Update the eval cases "today's date" and "remember the count" from declined to expected changes. Topic: `libraries.md` | A2 | The sample app saves and reads a value with DataStore and shows today's date on the device; both eval cases pass with a change; pass rate ≥ baseline |
| I1 | **Import any Android app + output choice.** `ProjectShape` also recognises plain Android apps (`com.android.application` without KMP): UI kind Compose (`setContent`, `@Composable` in `src/main`) or Views (XML layouts, `setContentView`, Fragments), Kotlin vs Java sources. The compatibility report gets the app kind instead of "not KMP" refusals. Import asks the output: **Keep Android-only** or **Convert to Compose Multiplatform (Android + iPhone)**; for Views apps both mean a conversion (to Compose) and the screen warns that it costs more, with an estimate from file/line counts. The choice is stored on the project (`Project.output`, `core:domain` + DataStore). No conversion runs yet: the project is ready for I2/I3. Topics: `projects.md`, `libraries.md` | A3 | Importing a Compose Android sample, a Views sample and the template shows three different correct reports; the output choice survives a restart; the Views cost warning shows an estimate; existing CMP imports are unchanged |
| I2 | **Run Android-only Compose apps in the preview + agent.** Compile `src/main/kotlin` (and `java` dirs that hold `.kt`) of the app module and its Android library modules; Android `res/` gets aapt2-compiled resources + generated `R` classes (reuse `engine:apk`'s aapt2/R pieces) served to `:preview` through the app's `Resources`; entry from `setContent` in the launcher Activity. Agent: for Android-only projects the project block says "Android only, Jetpack Compose" (no commonMain rule; platform list as AndroidX coordinates) and ROLE's commonMain rule becomes shape-dependent. Topics: `compiler.md`, `resources.md`, `preview.md`, `agent-prompting.md` | I1 | A public Jetpack Compose sample using `R.string`/`R.drawable` imports with "Keep Android-only", runs embedded, and an agent change ("make the title red") previews and publishes as a PR with green CI; new eval snapshot `android-compose` with ≥ 3 cases passing |
| I3 | **One-time conversion on GitHub Actions.** For "Convert to CMP" (Compose or Views) and "Keep Android-only" on a Views app: Shroud pushes `.github/workflows/shroud-convert.yml` + a conversion skill on a `shroud/convert` branch, stores the user's Anthropic key as an Actions secret of that repo (App permission `secrets: write`, Worker mints it only for this call), and dispatches the workflow with inputs `output` (`android`/`cmp`) and `ui` (`compose`/`views`). The job runs the conversion agent (runner per Q10) with real Gradle (`assembleDebug`; for CMP also `compileKotlinIosSimulatorArm64` on macOS and the template's `iosApp`), iterates until it builds, writes `shroud.yaml` v2 and opens a PR. The phone shows progress, cost so far and a Cancel button; when CI is green Shroud merges, re-imports the checkout and the project runs like any CMP (or I2 Android) project. Turn and dollar caps per run. Topics: new `topics/conversion.md`, `publish.md`, `bot-backend.md` | I1, I2, Q10, Q11 | The Compose sample converts to CMP (Android + iOS build green, runs embedded in Shroud); the Views sample converts to Android-only Compose and runs embedded; a cancelled run leaves `main` untouched; the key never appears in the repo, logs or the APK |
| I4 | **Conversion evals + cost calibration.** A small set of public sample apps (Compose: 2 sizes; Views: 2 sizes) run through I3 on a test org; record success, wall time, dollars and fix rounds; calibrate I1's estimate from the results; write the baseline. Topic: `agent-evals.md`, `conversion.md` | I3 | ≥ 3 of 4 samples convert with green CI; I1's estimate within ±50 % of the measured cost on each |
| H1 | Backend CI + deploy on tag + rate limiting: a `backend` job in Shroud CI (`npm ci && npm test && npm run typecheck`), a deploy workflow on `backend-vX.Y.Z` tags (Cloudflare API token as an Actions secret, entered by the user), per-user token-mint rate limit in the Worker. Topic: `bot-backend.md` | B2 | CI runs the backend tests on PRs; a tag deploys; over-limit requests get 429 and the phone shows a friendly retry message |
| H2 | Robustness follow-ups: Studio reloads the checkout after Publisher commits a CI fix; `ApkBuildService` OOM/hang watchdog mapped to a failure with Retry; keep the verified update APK in the cache so a failed or cancelled install can be retried without downloading it again. Topics: `studio.md`, `apk.md`, `release.md` | P5, P6, B3 | Each case reproduced on the emulator before and after the fix |

