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
| `phases/phase-4-runtime.md` | P1 projects, on-device compiler, platform libraries, embedded preview, interpreter removal, downloaded libraries, Compose resources |
| `phases/phase-5-features.md` | studio, changes, settings, publish, on-phone APK |
| `phases/phase-6-robustness.md` | crash isolation, offline, conflicts, CI auto-fix, evals |
| `phases/phase-7-backend-release.md` | bot credential backend, GitHub Releases, optional LLM proxy |
| `phases/phase-8-agent-quality.md` | shroud.yaml v2, project conventions + design system for the agent, DataStore, backend CI, robustness follow-ups |

## Topic notes (`topics/`)

Created by the task that first needs them. Add a row when you create one.

| Note | Answers | Created by |
|---|---|---|
| `topics/play-policy.md` | Play policy quotes, interpreter constraints, draft question to Play support (historical: no Play since 2026-12-19) | S1 |
| `topics/interpreter-subset.md` | Parser measurements and choice, subset v1 spec, runtime budgets (historical: interpreter removed by C4) | S2, E4 |
| `topics/git-on-android.md` | JGit setup on Android, PAT auth, PR via REST, packaging/R8 gotchas, bot identity, engine:git config and error mapping, open points | S3, E2 |
| `topics/compiled-preview.md` | On-device kotlinc + Compose plugin + D8, `:preview` process + SurfaceControlViewHost, timings, ART gotchas, follow-ups for C1/C3 | S4 |
| `topics/toolchain.md` | Pinned versions, build-logic layout, convention helpers, AGP 9 built-in Kotlin gotchas | F1 |
| `topics/design-system.md` | Palette source, contrast table, theme/component API, design-system gotchas | F2 |
| `topics/template.md` | Template repo location, layout, contract with Shroud (`shroud.yaml`, subset, `shroudId`), build/verify commands | T1 |
| `topics/secret-scan.md` | Shared secret-scan rule file, scanner modes, regex portability rules, E2 contract | T3 |
| `topics/workspace.md` | engine:workspace API, on-device layout, bootstrap steps, rename anchors, tests | E1 |
| `topics/agent-prompting.md` | Agent request shape, cache order, loop rules, real-run results, prompting lessons, how to run the scenarios | E5 |
| `topics/projects.md` | Create/import flows, compatibility report rules, dev token injection and emulator test recipe | P1 |
| `topics/voice.md` | engine:voice API, recognizer behaviour on the emulator, test and live-mic commands, P2 notes | E6 |
| `topics/compiler.md` | engine:compiler pieces, process + protocol, cache, toolchain assets plugin, kotlin_module gotcha, timings, device test recipe | C1 |
| `topics/libraries.md` | Platform catalog (`shroudPlatform`), CMP ↔ AndroidX map, closure + jar stripping, manifest, R8 keep guard, sizes, sample app test; import check; Maven resolver, download/dex cache, per-project jar list, limits | C2, C4, C5 |
| `topics/resources.md` | Compose resources old + new API, `Res` generation, `.cvr` format, assets/class-loader serving in `:preview`, library providers, tests | C6 |
| `topics/studio.md` | feature:studio pieces, StudioCoordinator rules, pipeline → panel mapping, gotchas, device recipe | P2 |
| `topics/settings.md` | feature:settings sections and sources, developer mode (BuildConfig guard, diff, tokens), key-needed flow, device recipe | P4 |
| `topics/publish.md` | feature:publish pieces, offline queue, CI auto-fix loop, repo contract (`ci.yml`, `android-apk`, classic bot PAT), gotchas, Nivali device recipe | P5, R2, R4 |
| `topics/apk.md` | engine:apk pieces (aapt2, manifest merge, R classes, platform dex, signing, PackageInstaller), toolchain additions, gotchas, timings | P6 |
| `topics/agent-evals.md` | R5 eval set: case format, snapshots, grading, how to run, baseline pointer, writing cases | R5 |
| `topics/bot-backend.md` | Worker API and flow, AppTokenBroker/RepoCredentials, App + Cloudflare IDs, key handling, gotchas, verification | B2 |
| `topics/preview.md` | engine:preview pieces, process-per-build and crash/hang rules, SurfaceView gotcha, entry detection, template contract, timings, device test | C3 |
| `topics/release.md` | Cutting a release, release workflow, signing env vars, ShroudReleases/ShroudUpdater, local signed build, gotchas | B3 |

