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
| 4 Features | IN PROGRESS | `phases/phase-4-features.md` |
| 5 Robustness | TODO | `phases/phase-5-robustness.md` |
| 6 Backend + release | TODO | `phases/phase-6-backend-release.md` |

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

## Phase 4: Features

### P1 Projects: DONE
- **Deps:** E1–E3.
- **Do:** list projects, create from template (public repo; ownership per OPEN_QUESTIONS), import repo, compatibility report ("Shroud can preview X% of this app").
- **Accept:** both flows work end to end on device.
- **Result:** create (repo in `shroud-labs`, protected `main`) and import (report, add, cancel, errors) verified on the emulator. Collaborator invite needs sign-in UI (P4); resume after a failed GitHub step not exercised on device.

> **Plan revision pending (user, 2026-12-19):** Shroud must create complex apps and run imported apps end to end inside Shroud, editing and recompiling by voice/text. Chosen direction: **on-device compilation, no Google Play**. Rewrite this plan and `ARCHITECTURE.md` before P2 (see `brain/decisions.md`).

### P2 Studio: TODO
- **Deps:** E4–E6, P1.
- **Do:** full-screen wrapped app, overlay with mic, select mode, `StudioCoordinator` driving `PipelineState`, change cards (summary, before/after, Accept / Try again / Undo), and Publish (enabled only when CI is green).
- **Accept:** say a change, accept it, and see a PR opened by the bot with a green check.

### P3 Changes: TODO
- **Deps:** P2.
- **Do:** change history, Undo (revert) shown as "go back", conflict screen (combine with AI / keep mine / keep theirs).
- **Accept:** undo and a simulated conflict both work.

### P4 Settings + dev mode: TODO
- **Deps:** F5.
- **Do:** account, model choice, dev mode (raw diffs, token usage, debug PAT and API key entry; dev builds only).
- **Accept:** dev-only fields are absent from the play release build.

---

## Phase 5: Robustness

| ID | Task | Deps | Accept |
|---|---|---|---|
| R1 | Crash-isolation fixtures as instrumented tests | E4, P2 | All fixtures pass; Fix/Undo offered |
| R2 | Offline queue: WorkManager push queue, offline UI states | E2, P2 | Airplane-mode flow commits locally and pushes later |
| R3 | AI conflict resolution with preview + confirm | P3, E5 | Conflicting remote change merged via agent, previewed, confirmed |
| R4 | CI-red auto-fix loop (CI log → agent → new commit) | E3, E5 | A deliberately broken PR turns green without user code edits |
| R5 | Agent eval set: 30–50 recorded requests on fixed snapshots | E5 | Script reports pass rate; baseline logged in decisions |

## Phase 6: Backend + release

| ID | Task | Deps | Accept |
|---|---|---|---|
| B1 | LLM proxy backend + `BackendCodeAgent` (Agent SDK or Managed Agents; decide in the task) | E5, R5 | Eval pass rate ≥ the direct-SDK baseline; no API key in APK |
| B2 | GitHub App "Shroud" + backend token minting; fork-PR fallback | E3 | PRs show as `shroud[bot]`; no long-lived credentials on device |
| B3 | Dev-flavor compiled preview (S4 was go; see `brain/topics/compiled-preview.md`) | S4, E4 | A crash in the `:preview` process shows a card and Shroud survives; kotlinc runs outside Shroud's main process |
| B4 | Play release checklist: policy, data safety form, permissions review, release build checks | all | Internal testing track build accepted |
