# Shroud architecture

Long-lived design doc. Decisions log: `.claude/brain/decisions.md`. Task list: `docs/EXECUTION_PLAN.md`.

## Context
**Shroud** is an Android app that wraps another app (generated from a Hello World template, or imported from GitHub). The user speaks or types ("add a button here"), an AI agent changes the wrapped app's KMP code (Android + iOS), Shroud **compiles it on the phone and runs it embedded inside Shroud**, and accepted changes are published: as an APK, or pushed to the user's GitHub repo as a PR that Shroud merges. The main user is a **non-developer**: code lives in git, but the UX must never require reading code. This doc holds the architecture, decisions, tips and open risks.

### Decisions locked in
| # | Decision |
|---|---|
| Users | Mainly non-developers. A developer mode can show raw diffs. |
| Runtime | **The real app, compiled on the phone, runs embedded in Shroud.** Every edit recompiles. No interpreter (removed 2026-12-19). |
| Apps | Complex apps: create from the template or import an existing KMP + Compose Multiplatform repo, and run it end to end. |
| Libraries | A pinned **platform** set is bundled in Shroud. Other libraries are downloaded from Maven on the phone, dexed once and cached. |
| Publish | User's choice after "Publish": **Create APK** (built on the phone or by CI) or **Publish to GitHub** (push, PR, CI green, Shroud merges). |
| GitHub | Repos belong to the **user**. The user installs the **Shroud GitHub App** (`shroud-app`) on the repo, signs in with GitHub on the phone and pastes the repo link into Shroud. Wrapped-app repos are usually **public**. PRs are opened by `shroud-app[bot]` with 1-hour tokens from Shroud's backend (B2). |
| iOS | Built by CI only (GitHub Actions macOS runner, then TestFlight). |
| LLM | Anthropic Java SDK on the device. **Each user enters their own API key** (Keystore). A backend proxy comes later. |
| Stability | Only compiled code reaches preview and publish, and **a broken or hostile sub-app must never crash Shroud**. |
| Distribution | **No Google Play.** Signed release APK on GitHub Releases. |
| Projects | Many per user. |
| Network | Online-first, with explicit offline states. Compiling and running work offline once libraries are cached. |
| Conflicts | User choice; the default for non-developers is AI-resolved with a preview before accepting. |

---

## 1. Running the wrapped app: on-device compilation

Shroud is distributed outside Google Play, so the Device and Network Abuse rule about loading non-Play code doesn't apply (the Play analysis stays in `brain/topics/play-policy.md` in case Play ever returns). That allows full-fidelity execution:

```
wrapped app sources (commonMain + androidMain, all modules the app needs)
  -> :compiler process: K2JVMCompiler + Compose plugin (-Xmulti-platform, expect/actual)
       classpath = bundled platform jars + downloaded library jars + android.jar stub
  -> D8 -> dex bytes (app code)  +  cached dex of downloaded libraries
  -> binder -> :preview process -> InMemoryDexClassLoader (parent = Shroud's class loader, so the platform is shared)
  -> the app's root composable (App()) inside a ComposeView
  -> SurfaceControlViewHost -> SurfacePackage -> Studio's SurfaceView
```

- **Embedded only.** Shroud hosts the app's root composable, not its Activity. The entry point comes from `shroud.yaml` (`entry:`) or is detected from the `setContent { … }` call in the app's `MainActivity`. A CMP app's Android entry is almost always just `setContent { App() }`, so this covers most apps. Things only a real install provides (own manifest, permissions, `Application` class, extra activities, services) are reported as not supported in preview. The user sees them work through **Create APK**.
- **Platform library set (bundled).** A pinned set of Compose, AndroidX (lifecycle, viewmodel, navigation), kotlinx coroutines, serialization and datetime, DataStore Preferences, Ktor client and Koin ships inside Shroud as runtime code plus compile-only jars. The template pins exactly these versions. Compiled code links against Shroud's copy at runtime, so **the platform's version wins**. Apps compiled against older compatible versions run. Apps that need a newer platform than Shroud has are reported in the compatibility report.
- **Downloaded libraries.** Dependencies outside the platform are read from `gradle/libs.versions.toml` and `build.gradle.kts` (text, no Gradle). They're resolved from Maven Central and Google Maven (POM + Gradle module metadata, KMP `-android` variants), downloaded, dexed once with D8 and cached per coordinate. Each project gets a classpath manifest. Not supported in v1: KSP, kapt and other annotation processors, Gradle plugins that generate code (except Compose resources, see below), native `.so` libraries.
- **Resources.** Compose Multiplatform resources (`composeResources/`) are supported: Shroud generates the `Res` accessors in `:compiler` and serves the files to the preview as assets (`ResourcesLoader`) and class loader resources. Older CMP apps that read Java resources (`painterResource("x.xml")`) work the same way, and the manifest `ContentProvider`s of downloaded libraries are started in `:preview`. Android `res/` (`R`) is needed only for the on-phone APK build (aapt2).
- **Speed.** S4 measured 1–2 s kotlinc + 0.1–0.4 s D8 for one file on the emulator. Multi-file apps need caching: libraries are dexed once, and app modules that didn't change keep their dex. Incremental kotlinc is a later optimisation.
- **Distribution of Shroud itself:** a signed release APK on GitHub Releases. The signing key lives only in CI secrets. minSdk 30 (`SurfaceControlViewHost`). Pushing a `vX.Y.Z` tag on `main` runs `.github/workflows/release.yml` (version from the tag, `versionCode = X·1 000 000 + Y·1 000 + Z`). Shroud checks `releases/latest` anonymously on start (release builds, once per process) and from Settings. It downloads the APK, checks its size and SHA-256 digest, and installs it in place with `PackageInstaller` (`ShroudUpdater` in `engine:apk`).

See `brain/topics/compiled-preview.md` for the S4 pipeline, the ART gotchas and the measurements.

---

## 1b. Compilability and crash isolation

Two separate guarantees: **(A) what gets previewed and published compiles**, and **(B) whatever the sub-app does at runtime can't take Shroud down.**

**A. Compile gates (layered, cheapest first)**
1. Agent `validate` tool = the on-device compiler. kotlinc diagnostics (`file:line:col: error: …`) go back to the agent, which fixes them (max 3 tries). Nothing failing this reaches preview or publish.
2. **Create APK** builds the full app, so the build itself is the check (on the phone or in CI).
3. **Publish to GitHub:** the template's CI runs `./gradlew :composeApp:compileKotlinMetadata :androidApp:assembleDebug` plus an iOS link on the PR. The on-device compile doesn't cover iOS `actual`s, so CI is the source of truth for iOS.
4. **Branch protection on `main`:** require the CI check to pass. Shroud's merge is disabled until it's green. A red check triggers the agent automatically with the CI log ("Shroud is fixing a problem…").

**B. Runtime isolation, so the sub-app never crashes Shroud**
- **A plain `try/catch` can't wrap composables**, and exceptions in composition, layout or draw leave the composition. So the app runs in **separate processes**:
  - **`:compiler` process:** kotlinc + D8. An OOM or compiler crash kills only that process, and the result maps to `PipelineState.Failed`.
  - **`:preview` process:** runs the app's dex. A crash kills only that process. A per-process uncaught-exception handler sends the stack trace over a oneway binder call before the process dies. `linkToDeath` fires, and Studio shows "The app crashed: [Let Shroud fix it] [Go back]". A heartbeat watchdog kills the process and reports hangs (ANR-style). Shroud binds a fresh process, which re-renders the last good dex. Every new build also starts in a fresh process, so static state (the app's Koin context, library singletons) never carries over between builds.
- **Trust boundary (user decision 2026-12-19): same UID.** `isolatedProcess` can't create Views (S4), and the user chose not to ship a separate runner APK. So **preview code runs with Shroud's UID** and could in principle read Shroud's files and use its Keystore keys (the user's Anthropic key, GitHub tokens). Mitigations: `:preview` never initialises Shroud's Koin graph, `SecretStore` or networking. Secrets are decrypted only in the main process and kept in memory there. The import screen warns that imported code runs with Shroud's permissions. A separate runner APK with its own UID stays the upgrade path if this proves to be a problem.
- **Map every failure to `PipelineState.Failed(reason)`** with a non-developer message and one-tap "Fix it" (agent + error context) or "Undo" (revert to the last good commit). The last-good commit and its dex are always kept, so preview can fall back to them automatically.
- Shroud's own code follows Nivali rule 7: always rethrow `CancellationException` and map other failures to `StringResource`.

## 2. Architecture (Nivali rules)

Reuse `.claude/skills/shroud-architecture/SKILL.md` (adapted from Nivali) unchanged: Contract + sealed UiState + UiEvent + ViewModel, one combined `uiState`, Koin constructor injection, Navigation 3, `build-logic` convention plugins. Shroud itself is **Android-only** (no product flavors once the interpreter is gone; dev-only screens are tied to the `debug` build type). The wrapped apps are KMP.

```
app/                     Application, MainActivity, Koin root, Nav3
core/designsystem/       Shroud UI kit, ObserveAsEvents
core/data/               DataStore, Keystore-backed secrets, connectivity monitor
core/domain/             Project, ChangeRequest, ChangeSet, PipelineState, BuildRun (pure Kotlin)

engine/workspace/        per-project checkout dirs, file index, template bootstrap, shroud.yaml
engine/agent/            CodeAgent interface + AnthropicCodeAgent (now) / BackendCodeAgent (later)
engine/compiler/         :compiler process: kotlinc + Compose plugin + D8, diagnostics, dex cache
engine/libraries/        platform manifest, Maven resolver, download + dex cache, per-project classpath
engine/preview/          :preview process host, SurfaceControlViewHost, crash/hang reporting, shroudId hit test
engine/apk/              on-phone APK build (aapt2, manifest, D8, signing) + PackageInstaller   (Create APK)
engine/git/              JGit: clone, branch, commit, push, fetch, merge, revert
engine/github/           OAuth device flow, backend App tokens (AppTokenBroker, RepoCredentials), repos API, Actions runs, PRs, merge
engine/voice/            SpeechRecognizer wrapper, transcript stream

feature/projects/        list, create from template, import repo, compatibility report
feature/studio/          the main screen: wrapped app + overlay (voice, select, changes)
feature/changes/         change history, undo, conflict resolution
feature/publish/         Create APK / Publish to GitHub (connect repo, PR, CI, merge)
feature/settings/        account, Anthropic key, model, developer mode
```

`engine/runtime/` (the interpreter) was removed in C4. The import compatibility check now lives in `engine/libraries/`: it reads the app's version catalog and build files as text, matches every library against the platform manifest, finds the entry composable and lists blockers (Koin started outside the composable, newer Kotlin or libraries, KSP/kapt, native code, libraries that can't be found or downloaded). Since C5 it also resolves and downloads the libraries outside the platform, so the report reflects the real dependency tree.

- **`PipelineState`** is a sealed type in `core:domain`, driven by one `StudioCoordinator`: `Idle → Listening → Understanding → Editing → Compiling → Previewing → AwaitingApproval → Committing → Synced` (plus `FixLoop`, `Conflict`, `OfflineQueued`, `Failed`). Publishing has its own state in `feature:publish` (`Building`, `Pushing`, `WaitingForCi`, `Merging`, `Published`). The Studio ViewModel just `combine`s it.
- `CodeAgent` (direct SDK now, backend later), `PreviewEngine` and `GitRepository` are the only interfaces. `PreviewEngine` keeps a test fake as its second implementation.

---

## 3. UX for non-developers

- **"Shroud" = an overlay on top of the wrapped app.** The app runs full-screen in the embedded surface, with a floating mic and a "select" mode where tapping highlights a component.
- **Deictic "here":** every node the generator writes gets a stable ID (`Modifier.shroudId("home/title")`). `shroudId` sets a semantics property named `ShroudId` (template code), which Shroud matches by name. The `:preview` process hit-tests the semantics tree on a tap and returns the ID, and the source map (`shroudId` → file + range, built from the sources) gives the location. Without an ID, the nearest ancestor with one is used, then the screen's file. The agent prompt includes the selected node, its source and the transcript.
- **The diff replacement is a before/after preview + a plain-language summary**: "Added a blue 'Sign up' button under the title. It opens the Sign up screen." Raw diff only in developer mode.
- **Every change is a card** with Accept / Try again / Undo. Undo is a `git revert` on the local session branch, explained as "go back".
- **Publish** asks: **"Create app file (APK)"** or **"Publish to GitHub"**. The first time the user publishes to GitHub, Shroud explains three steps: create a repo, install the Shroud GitHub App on it, and paste the link. Shroud checks the bot's access before pushing. Then it pushes, opens the PR, waits for CI and merges. Commits stay invisible: the user sees "Saved" and "Published".
- **Conflicts:** "Someone else changed this app. [Let Shroud combine them] [Keep mine] [Keep theirs]". AI merge runs the agent with both sides, then shows a preview and asks for confirmation. Never auto-push a merge without the preview.
- **Voice:** show the live transcript, allow a tap to edit, and confirm destructive intents ("delete the screen") explicitly.

---

## 4. Agent (LLM) design

**Now:** the **Anthropic Java SDK** (`com.anthropic:anthropic-java`; Kotlin uses the Java SDK) called from `engine:agent`.
- Model `claude-opus-5-5` by default; Settings offers Sonnet 5.5 and Fable 5.2 too. Adaptive thinking, `effort` set explicitly (start at `high` for edits, `low` for intent classification and commit messages), streaming, and server-side `fallbacks: "default"` for refusals.
- Use the **Anthropic-defined text editor tool** (`text_editor_20250728`, name `str_replace_based_edit_tool`) for view/str_replace/create, plus `list_files`, `get_selected_node`, `validate` (on-device compiler diagnostics), `read_api_spec`, and a `finish` tool.
- Don't use forced `tool_choice` (`any`/`tool` returns 400 on Opus 5.5). Use `auto` + `strict: true` tools.
- **Prompt caching:** a stable system prompt + template rules + file index first and volatile content (transcript, selection) last. A big cost lever on repeated edits.
- **Project context (A2):** the cached project block holds the repo's own rules (root and module `CLAUDE.md`/`AGENTS.md`, `.claude/skills/*/SKILL.md`; skills over the budget go in as their description only), a scan of its design system (theme, color schemes and tokens, typography, shapes, shared components; small files whole, large ones as an outline), the platform libraries (catalog accessor and coordinates from `platform.json`, with short usage notes for dates and DataStore; the agent may add any of them, never another library), `shroud.yaml` and the file list. Repos with no rules get Shroud's default app patterns, the same text the template ships as `.claude/skills/app-architecture/SKILL.md`. Precedence: project rules > patterns of the existing code > Shroud's default patterns > generic Compose. Files the secret rules forbid are never read, and lines that look like secrets are hidden.
- **API key: the user's own.** Entered once in Settings and stored Keystore-backed. It never goes into the repo, the APK or the `:preview` process. Dev builds can import it from `dev_secrets`.

**Later (your backend):** move the loop server-side behind a `BackendCodeAgent` so users don't need their own key. Options: Claude Agent SDK on your server, or Claude Managed Agents (hosted loop + sandbox that can run real Gradle builds).

**Generated-repo conventions** (the agent is only as good as these):
- `shroud.yaml` (optional, version 2) at the repo root: `entry:` (`file` + `function` of the composable Shroud runs) and API spec paths. Without it, or without `entry:`, Shroud detects the entry from `setContent { … }`. Version 1 is still read; its interpreter keys are ignored.
- `AGENTS.md`/`CLAUDE.md` in the template, containing the Nivali architecture rules and the platform library list ("prefer platform libraries; anything else must be on Maven Central/Google, no KSP"), plus `.claude/skills/app-architecture/SKILL.md` with the full screen/state/DI/navigation pattern.
- **API contracts** live in `api/*.yaml` (OpenAPI). The agent writes the spec first, then the Ktor client and repository from it. Preview can use fakes so it works with no backend.
- **Firebase option:** GitLive `firebase-kotlin-sdk`. Setup needs the user's Firebase project and `google-services` files, which is a guided onboarding step, not something the voice agent can do.

---

## 5. Import, offline, git, publish

- **Import:** clone the public repo, then run a **compatibility report**: is it KMP? Compose Multiplatform? Android + iOS targets? Is there an entry composable? Are all libraries in the platform or resolvable from Maven (and none needs KSP/kapt/native code)? Is the platform new enough? Result: "Shroud can run this app", or a plain list of what blocks it. **Plain Android apps (phase 8, I1–I4):** the report names the app kind (Jetpack Compose or XML Views) and the user picks the output: keep Android-only (Compose apps run in the preview directly, with Android `res/` through aapt2 + `R`) or convert to Compose Multiplatform. Conversions (and Views → Compose) run once, at import, as a GitHub Actions job that builds with real Gradle and opens one PR; Views apps get a cost warning with an estimate.
- **Create:** the template is bootstrapped **locally** (first commit on the device). No GitHub repo is created until the user publishes to GitHub. P1 created repos in `shroud-labs`; that flow is replaced by task P5.
- **Offline:** editing needs the network (agent). Compiling, running, local commits, undo and Create APK (on the phone) work offline once libraries are cached. Pushes are queued in WorkManager with a network constraint. A connectivity monitor in `core:data` feeds every ViewModel's `combine`.
- **Git:** JGit. One local session branch per working session (`shroud/<date>-<slug>`), never a force-push, and fetch before every push.
- **Publish to GitHub (Shroud GitHub App, B2):**
  - The repo is in the user's account. The user installs the `shroud-app` GitHub App on it (all repos or selected ones), signs in once with the OAuth device flow (identity only), and pastes the repo link.
  - **Backend** (`backend/`, Cloudflare Worker): `POST /v1/token {owner, repo}` with the user's sign-in token. It looks up the user (`GET /user`), the App's installation on the repo, and the user's permission there (with a read-only installation token, revoked right after). Only for write/maintain/admin it mints an installation token **for that one repo, 1 hour**, with contents, pull requests, actions, workflows (write) and checks, statuses, metadata (read). The App's private key exists only as a Worker secret.
  - The phone (`AppTokenBroker`) caches the token until 10 minutes before expiry and uses it for JGit pushes (`x-access-token`) and REST calls. Refusals (`not_installed`, `no_write_access`, `signed_out`) become plain Publish messages with an "Install the Shroud app" link.
  - Shroud pushes the session branch, opens the PR, polls CI and squash-merges once it's green, all as `shroud-app[bot]`. The PR body credits the user ("Requested by @user with Shroud.").
  - **No long-lived bot credential ships in the APK or lives on the phone.** Sign-in is required because the backend URL is public: without it, anyone could mint tokens for every repo that installed the App. Debug builds can still override with a dev token in developer settings.
- **Create APK:** two builders behind one choice. **On the phone** (`engine:apk`: aapt2 for `res/` and the manifest, kotlinc + D8 for all code including downloaded libraries, apksigner with a per-project debug key, installed with `PackageInstaller`, which needs `REQUEST_INSTALL_PACKAGES`; fine outside Play). **CI** (only for projects connected to GitHub): the template's workflow builds it and Shroud shows the artifact link. Nothing builds automatically.
- **About your `~/.ssh` keys:** fine **only on your own dev machine** for local git work. Never bundle an SSH private key (yours or a bot's) in the APK.
- **Public repos = secrets hygiene:** the template's `.gitignore` covers `local.properties`, `google-services.json`, `GoogleService-Info.plist`, `*.keystore`, and `.env`. The agent's system prompt forbids writing secrets. A pre-commit secret scan in `engine:git` blocks the commit. Enable GitHub secret scanning + push protection where possible. Firebase config and API keys come from CI secrets, never from the repo.
- **CI template:** the Hello World repo ships `.github/workflows/` for an Android APK (Ubuntu) and iOS (macOS). Shroud polls the run through the GitHub API and shows "Building for iPhone…".

---

## 6. Expert tips (short list)

1. **Pin every version in the template** (Kotlin, CMP, AGP) to Shroud's platform. Bumping the platform is a deliberate Shroud release, not an agent decision.
2. **Validate before preview:** compile errors go back to the agent (max 2–3 retries) before the user ever sees a broken state.
3. **Keep an eval set:** 30–50 recorded voice requests against fixed repo snapshots, re-run when you change prompts or models.
4. **Budget per request:** show the cost/usage in dev mode. It's the user's own key, so also show a simple usage summary in Settings.
5. **Isolate the generated app's state:** each wrapped project gets its own files/DataStore namespace in the `:preview` process (its own `Context` wrapper with a per-project `filesDir`), so one project can't read another's data and none can read Shroud's by accident.
6. **Watch memory:** kotlinc needs ~120–180 MB. Keep it out of the main process and release it when idle.

---

## 7. Milestones
1. Shroud skeleton, engines, template, projects (done).
2. On-device compiler for the whole template app, platform library set, embedded preview with crash isolation, interpreter removed.
3. Downloaded libraries + Compose resources, so real imported apps run.
4. Studio: voice/text → agent → compile → preview → accept, change cards, undo.
5. Publish: Create APK (phone, CI) and Publish to GitHub (PR, CI, merge).
6. Robustness: crash fixtures, offline, conflicts, CI auto-fix, eval set.
7. Backend for the bot credential (GitHub App tokens, required before other users), optional LLM proxy, GitHub Releases distribution.

## Verification
- Compiler: the template and a set of imported sample apps compile on the device. A type error returns a correct `file:line` diagnostic. Killing `:compiler` mid-compile leaves Shroud alive.
- Agent: the eval set run against fixed snapshots. Pass means the edit compiles, the preview contains the expected `shroudId`, and the diff touches only expected files.
- Git/GitHub: publish from the device with the App installed on a test repo and no dev token. Check with `gh pr view` (author = `app/shroud-app`) and that the required CI check ran.
- Crash isolation: fixture sub-apps that throw in composition, in `onClick`, in a coroutine, loop forever, and allocate until OOM. Shroud must stay alive, show the error card and offer Fix/Undo (an instrumented test per fixture).
- End to end on device: create from Hello World, say "add a Sign up button under the title", accept, see the embedded app updated, then Publish → Create APK installs and runs it, and Publish to GitHub merges a green PR.
