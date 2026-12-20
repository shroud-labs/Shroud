# Shroud

Android app (distributed outside Google Play, as a GitHub Releases APK) that wraps another Compose Multiplatform app (Android + iOS), generated from a Hello World template or imported from a public GitHub repo. The user speaks or types a change ("add a button here"). An AI agent edits the wrapped app's code, Shroud compiles it on the phone and runs it embedded, and on Publish the user chooses: build an APK, or push to their GitHub repo (with `shroud-bot` as a collaborator) as a pull request that Shroud merges once CI is green. Target users are non-developers.

Work follows `docs/EXECUTION_PLAN.md` phase by phase.

## Before you start (every session, especially after `/clear`)

1. Read `.claude/brain/HANDOFF.md`. It says where work stopped and what is next.
2. Read `.claude/brain/INDEX.md`, then the **current** phase journal in `.claude/brain/phases/`. For earlier phases read only their "Phase summary" block.
3. Read the task's section in `docs/EXECUTION_PLAN.md`, and only the `docs/ARCHITECTURE.md` sections and brain topic notes the task lists.
4. Load skills: `shroud-architecture` (always), plus the ones the task lists. `/shroud-next-task` runs the next task end to end.

## Phase protocol

- **One task at a time:** implement, verify, append the task entry to the phase journal, overwrite `HANDOFF.md`, add to `brain/decisions.md` if something was decided, then commit.
- **End of a phase:** write the journal's "Phase summary" block, mark the phase DONE in `EXECUTION_PLAN.md`, and point `HANDOFF.md` at the next phase's first task. Commit, then **stop and ask the user to run `/clear`.** Never start the next phase in the same context.
- You may suggest `/clear` after any task. `HANDOFF.md` must always be good enough to resume from cold.

## Rules that matter most

- Architecture and code style: `shroud-architecture` skill (Nivali MVVM pattern: Contract + sealed UiState + UiEvent + ViewModel, one `combine` + `stateIn`, Koin constructor injection, Navigation 3).
- **A wrapped app must never crash Shroud.** kotlinc + D8 run in a `:compiler` process and the app runs in a `:preview` process (same UID: never load secrets, Koin or networking there). Every failure maps to `PipelineState.Failed` with Fix/Undo.
- **Only compilable code gets published:** the on-device compiler validates before preview, CI on the PR is required, and `main` is branch-protected.
- **No secrets in any repo or APK.** No API keys, SSH keys, bot tokens, `google-services.json` or keystores. Personal SSH keys may be used only from the dev machine for local git work, never bundled.
- Wrapped-app repos may be public (private ones work once `shroud-bot` is a collaborator): the template ships secret-safe `.gitignore` rules, and commits pass a secret scan.
- Stay inside the task's scope. Note later work in the relevant brain note instead of doing it.
- Ask the user before adding a dependency or changing user-visible behaviour that the plan doesn't cover.

## Docs map

| File | Purpose |
|---|---|
| `docs/ARCHITECTURE.md` | Design: on-device compilation, crash isolation, modules, UX, agent, git/GitHub/publish |
| `docs/EXECUTION_PLAN.md` | Phases, tasks, dependencies, acceptance criteria, status |
| `docs/OPEN_QUESTIONS.md` | Unresolved product/tech questions |
| `.claude/brain/` | Memory across context resets: handoff, decisions, phase journals, topic notes |
| `.claude/skills/` | Project skills + vendored Android skills (`VENDORED.md`) |

## Commits

One commit per finished task on the current branch. Short imperative subject (`Add engine:git clone and push`). Stage only the task's files.
