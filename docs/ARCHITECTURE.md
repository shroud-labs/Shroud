# Shroud architecture

Long-lived design doc. Decisions log: `.claude/brain/decisions.md`. Task list: `docs/EXECUTION_PLAN.md`.

## Context
**Shroud** is an Android app that wraps another app (generated from a Hello World template, or imported from GitHub). The user speaks or types ("add a button here"), an AI agent changes the wrapped app's KMP code (Android + iOS), Shroud shows the result live, and accepted changes are committed and pushed to GitHub. The main user is a **non-developer**: code lives in git, but the UX must never require reading code. This doc holds the architecture, decisions, tips and open risks.

### Decisions locked in (2026-12-19)
| # | Decision |
|---|---|
| Users | Mainly non-developers. A developer mode can show raw diffs. |
| Runtime | **Live preview inside Shroud is the default.** Building and installing a real APK is optional. |
| iOS | Built by CI (GitHub Actions macOS runner, then TestFlight). |
| LLM | Own backend later. **For now, the Anthropic Java SDK directly** (details in §4). |
| Scope | Everything (UI, logic, data). API contracts must be explicit; optional Firebase-backed backend. |
| Remote | GitHub only. Wrapped-app repos are **public**. Shroud opens **PRs under its own bot identity**. |
| Stability | Code that reaches the user must compile, and **a broken sub-app must never crash Shroud**. Errors are caught and handled. |
| Distribution | **Google Play.** This shapes the preview design, see §1. |
| Projects | Many per user. Import existing repos or generate from Hello World. |
| Network | Online-first, with explicit offline states. |
| Conflicts | User choice; the default for non-developers is AI-resolved with a preview before accepting. |

---

## 1. The big constraint: Play Store + "run generated code"

Play's Device and Network Abuse policy forbids apps from **downloading executable code (dex/jar/.so) from outside Play**. Code produced by a cloud LLM, compiled to dex on the phone and loaded with `DexClassLoader` is very likely to be treated as exactly that. The policy does tolerate code running in an **interpreter or VM with limited access to Android APIs** (the JavaScript-in-WebView argument).

**Recommendation: interpreted preview for the Play build, compiled preview only for a sideload/dev flavor.**

- **`play` flavor: the Shroud Runtime (interpreter).** It renders the wrapped app by interpreting a **restricted Kotlin/Compose subset** straight from the source files, so git stays the single source of truth with no second IR to drift:
  - Parse with Shroud's own pure-Kotlin parser for the subset (decided in S2: tree-sitter's prebuilt JNI isn't 16 KB aligned and adds ~5 MB/ABI; Kotlin PSI works on ART but adds 16 MB of internal API). Every AST node carries its source range.
  - Map a whitelist of composables (`Column`, `Row`, `Box`, `Text`, `Button`, `TextField`, `LazyColumn`, `Image`, `Scaffold`, design-system components), `remember`/`mutableStateOf`, simple ViewModel state flows and navigation keys onto real Compose calls.
  - Unsupported constructs render as a labelled placeholder ("Shroud can't preview this part; build the full app to see it") instead of crashing.
  - **The template and the agent's system prompt keep generated code inside the supported subset.** This is the key design trick: you control both the generator and the interpreter.
- **`dev` flavor (sideload): the compiled preview.** Embedded `kotlinc` + Compose plugin, then D8 to dex, loaded from memory (`InMemoryDexClassLoader`, no dex files on disk) in a separate **`:preview` process** and shown in Shroud through `SurfaceControlViewHost`. This gives full fidelity. S4 proved it on an emulator; `kotlinc` on ART needs a few JDK stubs. An `android:isolatedProcess` can't be used: it has no window manager access and can't create Views, so the preview process shares Shroud's UID (see `brain/topics/compiled-preview.md`).
- **Full build, the optional path:** a push triggers CI, which produces an APK artifact. Installing it from a Play app needs `REQUEST_INSTALL_PACKAGES`, which Play restricts. **Prefer Firebase App Distribution** (CI uploads, the user installs via the tester app or link) for Android, and TestFlight for iOS. No install permission is needed in Shroud.

> Verify the current policy text before committing to this. It is the riskiest assumption in the project, so send a policy question to Play support early.

---

## 1b. Compilability and crash isolation

Two separate guarantees: **(A) what gets committed compiles**, and **(B) whatever the sub-app does at runtime can't take Shroud down.**

**A. Compile gates (layered, cheapest first)**
1. Agent `validate` tool: the interpreter parser + subset checker (play), or `kotlinc` (dev). Errors go back to the agent, which fixes them (max 3 tries). Nothing failing this reaches preview or commit.
2. **Real compile on the PR:** the template's CI runs `./gradlew :composeApp:compileKotlinMetadata :androidApp:assembleDebug` plus an iOS link on every push to the session branch. The interpreter can't prove Kotlin compiles, so CI is the source of truth.
3. **Branch protection on `main`:** require the CI check to pass. "Publish" is disabled in the UI until it's green. A red check triggers the agent automatically with the CI log ("Shroud is fixing a problem…").
4. Later, with Managed Agents or your backend: compile in the sandbox *before* pushing, so a red CI becomes rare.

**B. Runtime isolation, so the sub-app never crashes Shroud**
- **A plain `try/catch` can't wrap composables.** The Kotlin Compose compiler rejects try/catch around `@Composable` calls, and exceptions thrown during composition, layout or draw propagate out of the composition. So you need these instead:
  - **Interpreter (play):** you own the evaluator, so each node evaluation runs inside a Kotlin `try/catch` in the *interpreter's* code (not the user's code). A failing node renders an `ErrorNode` placeholder (an error boundary per component). Interpreted lambdas (`onClick`, `LaunchedEffect` bodies, coroutines) run through a guarded dispatcher with a `CoroutineExceptionHandler`. Add **execution budgets** (instruction count/timeouts) against infinite loops or recursion.
  - **Compiled preview (dev):** the sub-app runs in a **separate `:preview` process**. A crash kills only that process. Shroud's binder connection gets `binderDied`, shows "The app crashed: [Let Shroud fix it] [Go back]", and sends the stack trace to the agent. A per-process `Thread.setDefaultUncaughtExceptionHandler` reports the stack trace before the process dies. Same for ANR-style hangs: a watchdog with a heartbeat kills and reports it.
- **Map every failure to `PipelineState.Failed(reason)`** with a non-developer message and one-tap "Fix it" (agent + error context) or "Undo" (revert to the last good commit). The last-known-good commit is always recorded, so preview can fall back to it automatically.
- Shroud's own code follows Nivali rule 7: always rethrow `CancellationException` and map other failures to `StringResource`.

## 2. Architecture (Nivali rules)

Reuse ``.claude/skills/shroud-architecture/SKILL.md` (adapted from Nivali)` unchanged: Contract + sealed UiState + UiEvent + ViewModel, one combined `uiState`, Koin constructor injection, Navigation 3, `build-logic` convention plugins . Shroud itself is **Android-only**. The wrapped apps are KMP.

```
app/                     Application, MainActivity, Koin root, Nav3, flavors play/dev
core/designsystem/       Shroud UI kit, ObserveAsEvents
core/data/               DataStore, Keystore-backed secrets, connectivity monitor
core/domain/             Project, ChangeRequest, ChangeSet, PipelineState, BuildRun (pure Kotlin)

engine/workspace/        per-project checkout dirs, file index, template bootstrap, shroud.yaml
engine/agent/            CodeAgent interface + AnthropicCodeAgent (now) / BackendCodeAgent (later)
engine/runtime/          interpreter: parser, Compose mapper, node->source map   (play)
engine/compiler/         kotlinc + D8 + :preview process host                      (dev only)
engine/git/              JGit: clone, branch, commit, push, fetch, merge, revert
engine/github/           OAuth device flow, repos API, Actions runs, PRs
engine/voice/            SpeechRecognizer wrapper, transcript stream

feature/projects/        list, create from template, import repo, compatibility report
feature/studio/          the main screen: wrapped app + overlay (voice, select, changes)
feature/changes/         change history, undo, conflict resolution
feature/settings/        account, model, developer mode
```

- **`PipelineState`** is a sealed type in `core:domain`, driven by one `StudioCoordinator`: `Idle → Listening → Understanding → Editing → Validating → Previewing → AwaitingApproval → Committing → Pushing → Synced` (plus `FixLoop`, `Conflict`, `OfflineQueued`, `Failed`). The Studio ViewModel just `combine`s it.
- `CodeAgent`, `PreviewEngine` (`InterpretedPreview` | `CompiledPreview`), and `GitRepository` are the only interfaces. Each has a real second implementation or a flavor boundary, so they pass Nivali's "no speculative abstraction" rule.

---

## 3. UX for non-developers

- **"Shroud" = an overlay on top of the wrapped app.** The app runs full-screen, with a floating mic and a "select" mode where tapping highlights a component.
- **Deictic "here":** every node the generator writes gets a stable ID (`Modifier.shroudId("home/title")`, a no-op in release builds). The interpreter maps taps to source ranges for free. The agent prompt then includes the selected node, its source and the transcript.
- **The diff replacement is a before/after preview + a plain-language summary**: "Added a blue 'Sign up' button under the title. It opens the Sign up screen." Raw diff only in developer mode.
- **Every change is a card** with Accept / Try again / Undo. Undo is a `git revert` on the session branch, explained as "go back".
- **Commits are invisible plumbing**: the agent writes the commit message; the user sees "Saved". "Publish" = merge the session branch into `main` (via a PR the user doesn't need to understand).
- **Conflicts:** "Someone else changed this app. [Let Shroud combine them] [Keep mine] [Keep theirs]". AI merge runs the agent with both sides, then shows a preview and asks for confirmation. Never auto-push a merge without the preview.
- **Voice:** show the live transcript, allow a tap to edit, and confirm destructive intents ("delete the screen") explicitly.

---

## 4. Agent (LLM) design

**Now:** the **Anthropic Java SDK** (`com.anthropic:anthropic-java`; Kotlin uses the Java SDK) called from `engine:agent`.
- Model `claude-opus-5-5`, adaptive thinking, `effort` set explicitly (start at `high` for edits, `low` for intent classification and commit messages), streaming, and server-side `fallbacks: "default"` for refusals.
- Use the **Anthropic-defined text editor tool** (`text_editor_20250728`, name `str_replace_based_edit_tool`) for view/str_replace/create. Claude is trained on it, so it's better than custom `read_file`/`write_file`. Add your own tools: `list_files`, `get_selected_node`, `validate` (interpreter/compiler diagnostics), `read_api_spec`.
- Don't use forced `tool_choice` (`any`/`tool` returns 400 on Opus 5.5). Use `auto` + `strict: true` tools.
- **Prompt caching:** a stable system prompt + template rules + file index first and volatile content (transcript, selection) last. A big cost lever on repeated edits.
- **API key:** fine for your own testing only. **Do not ship a Play build with an embedded key.** Ship to users only once the backend proxy exists.

**Later (your backend):** move the loop server-side behind a `BackendCodeAgent`. Two good options:
- **Claude Agent SDK** (TS/Python) on your server, with a repo checkout per session. Batteries included (edit/grep/bash).
- **Claude Managed Agents**: Anthropic hosts the loop *and* a per-session sandbox container. The sandbox can also run **real Gradle/kotlinc builds** for validation, which is a strong reason to pick it.
- GitHub Copilot SDKs drive a CLI process and can't run on-device either, so treat them as backend-only alternatives behind the same `CodeAgent` interface.

**Generated-repo conventions** (the agent is only as good as these):
- `shroud.yaml` at the repo root: preview entry point, supported-subset version, API spec paths.
- `AGENTS.md`/`CLAUDE.md` in the template, containing the Nivali architecture rules and the interpreter's supported subset.
- **API contracts** live in `api/*.yaml` (OpenAPI). The agent writes the spec first, then the Ktor client and repository from it. Preview uses fakes generated from the spec, so it works with no backend.
- **Firebase option:** `core/data` gets a `FirebaseBackend` (GitLive `firebase-kotlin-sdk` for KMP). Setup needs the user's Firebase project and `google-services` files, which is a guided onboarding step, not something the voice agent can do.

---

## 5. Import, offline, git

- **Import:** clone, then run a **compatibility report**: is it KMP? Compose Multiplatform? Android + iOS targets? How much of it is inside the interpreter subset? Show "Shroud can preview 70% of this app". Non-KMP repos: read-only or refuse in v1.
- **Offline:** local commits and preview of the current state work offline. Voice → agent is disabled with a clear state. Pushes are queued in WorkManager with a network constraint. A connectivity monitor in `core:data` feeds every ViewModel's `combine`.
- **Git:** JGit (minSdk 26+). One session branch per working session (`shroud/<date>-<slug>`), never a force-push, and fetch before every push.
- **Bot identity + PRs: use a GitHub App ("Shroud"), not a machine user with SSH keys.**
  - The user installs the Shroud GitHub App on their public repo, which grants contents:write + pull_requests:write on that repo only.
  - Your backend holds the App's private key and mints **short-lived installation tokens** (1 h). Shroud pushes over HTTPS with that token and opens the PR via the REST API. Commits and PRs show as `shroud[bot]`.
  - The user still signs in (OAuth device flow) so Shroud knows *who* asked. The PR body credits them ("Requested by @user via voice: …").
  - Users who don't install the App: the bot forks the public repo, pushes to the fork and opens a cross-repo PR. This works for any public repo.
- **About using your `~/.ssh` keys:** fine **only on your own dev machine/device for local testing** (e.g. pushing the template repo). **Never bundle an SSH private key (yours or a bot's) in the APK.** Anything in a Play-distributed APK is extractable by anyone, who then gets push access to every repo that key can reach. Before beta, bot credentials must live only on the backend. For the pre-backend phase, use a fine-grained PAT of a test bot account, scoped to throwaway repos, entered at runtime in a debug-only settings screen.
- **Public repos = secrets hygiene:** the template's `.gitignore` covers `local.properties`, `google-services.json`, `GoogleService-Info.plist`, `*.keystore`, and `.env`. The agent's system prompt forbids writing secrets. Run a pre-commit secret scan (regex for keys/tokens) in `engine:git` that blocks the commit. Enable GitHub secret scanning + push protection on generated repos. Firebase config and API keys come from CI secrets, never from the repo.
- **CI template:** the Hello World repo ships `.github/workflows/` for an Android APK (Ubuntu), iOS (macOS) and Firebase App Distribution/TestFlight upload. Shroud polls the run through the GitHub API and shows "Building for iPhone…".

---

## 6. Expert tips (short list)

1. **Spike the two unknowns first:** (a) an interpreter rendering the Hello World template plus a tapped-ID mapping; (b) Play policy confirmation. Everything else is known engineering.
2. **Pin every version in the template** (Kotlin, CMP, AGP) and make the interpreter subset versioned. Upgrades become a deliberate migration, not an agent decision.
3. **Validate before preview:** parse errors and unsupported constructs go back to the agent (max 2–3 retries) before the user ever sees a broken state.
4. **Keep an eval set:** 30–50 recorded voice requests against fixed repo snapshots, re-run when you change prompts or models.
5. **Budget per request:** show the cost/usage to yourself in dev mode. Agentic edits on big repos get expensive, which is why prompt caching and file-index summaries matter.
6. **Isolate the generated app's state:** each wrapped project gets its own DataStore/files namespace inside Shroud, so one project can't read another.

---

## 7. Milestones
1. Shroud skeleton (Nivali modules, Nav3, Koin) + GitHub device-flow login + JGit clone/commit/push + PR via the REST API (test bot PAT, debug-only).
2. Hello World template repo + `shroud.yaml` + CI workflows.
3. Interpreter v0 (Text/Button/Column/Row/state) + node IDs + tap selection.
4. Agent loop (Java SDK, text editor tool, validate tool) with text input → preview → accept → commit/push.
5. Voice + non-developer change cards + undo.
6. Import + compatibility report; offline queue; AI conflict resolution.
7. Optional full builds (App Distribution/TestFlight) and the `dev` compiled-preview flavor.
8. Backend: LLM proxy (`BackendCodeAgent`) + GitHub App token minting, before the first public Play release.

## Verification
- Interpreter: golden screenshot tests (Roborazzi) of template screens rendered by the interpreter vs compiled Compose.
- Agent: the eval set run against fixed snapshots. Pass means the edit validates, the preview contains the expected node ID, and the diff touches only expected files.
- Git: an instrumented test pushes to a throwaway repo and opens a PR; check it with `gh pr view` (author = bot) and that the required CI check ran.
- Crash isolation: fixture sub-apps that throw in composition, in `onClick`, in a coroutine, and loop forever. Shroud must stay alive, show the error card and offer Fix/Undo (an instrumented test per fixture).
- End to end on device: create from Hello World, say "add a Sign up button under the title", tap Accept, then see the preview updated, a commit on the session branch, and CI green for Android + iOS.

