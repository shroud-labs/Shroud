# Brain index

Engineering memory that survives `/clear`. Read `HANDOFF.md` first, then this index, then only the notes your task needs. Keep notes neutral and factual: what was done, why, gotchas. Promote a pattern into `.claude/skills/` once it has been applied twice and will repeat.

| Note | Answers |
|---|---|
| `HANDOFF.md` | Where work stopped, the next task, blockers, uncommitted work. Overwritten after every task |
| `decisions.md` | Dated decision log: what was decided, why, rejected alternatives |
| `phases/phase-0-spikes.md` | Spike journal: Play policy, interpreter, git on device, compiled preview |
| `phases/phase-1-foundation.md` | Gradle, build-logic, core modules, app shell, CI |
| `phases/phase-2-template.md` | Hello World template repo, its CI and secrets hygiene |
| `phases/phase-3-engines.md` | workspace, git, github, runtime, agent, voice engines |
| `phases/phase-4-features.md` | projects, studio, changes, settings features |
| `phases/phase-5-robustness.md` | crash isolation, offline, conflicts, CI auto-fix, evals |
| `phases/phase-6-backend-release.md` | backend proxy, GitHub App, compiled preview, Play release |

## Topic notes (`topics/`)

Created by the task that first needs them. Add a row when you create one.

| Note | Answers | Created by |
|---|---|---|
| `topics/play-policy.md` | Play policy quotes, interpreter constraints, draft question to Play support | S1 |
| `topics/interpreter-subset.md` | Parser measurements and choice, resolve-then-render design, subset v1 spec (implemented), runtime budgets and follow-ups | S2, E4 |
| `topics/git-on-android.md` | JGit setup on Android, PAT auth, PR via REST, packaging/R8 gotchas, bot identity, engine:git config and error mapping, open points | S3, E2 |
| `topics/compiled-preview.md` | On-device kotlinc + Compose plugin + D8, `:preview` process + SurfaceControlViewHost, timings, ART gotchas, B3 follow-ups | S4 |
| `topics/toolchain.md` | Pinned versions, build-logic layout, convention helpers, AGP 9 built-in Kotlin gotchas | F1 |
| `topics/design-system.md` | Palette source, contrast table, theme/component API, design-system gotchas | F2 |
| `topics/template.md` | Template repo location, layout, contract with Shroud (`shroud.yaml`, subset, `shroudId`), build/verify commands | T1 |
| `topics/secret-scan.md` | Shared secret-scan rule file, scanner modes, regex portability rules, E2 contract | T3 |
| `topics/workspace.md` | engine:workspace API, on-device layout, bootstrap steps, rename anchors, tests | E1 |
| `topics/agent-prompting.md` | Agent request shape, cache order, loop rules, real-run results, prompting lessons, how to run the scenarios | E5 |
| `topics/projects.md` | Create/import flows, compatibility report rules, dev token injection and emulator test recipe | P1 |
| `topics/voice.md` | engine:voice API, recognizer behaviour on the emulator, test and live-mic commands, P2 notes | E6 |

Planned: `github-app.md` (B2).
