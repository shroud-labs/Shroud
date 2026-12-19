# Phase 4: Compiled runtime

**Goal:** The wrapped app, compiled on the phone, runs embedded in Shroud; a broken app can't take Shroud down. (Was "Features" until the 2026-12-19 plan revision; P1 was done under that name.)

**Status:** IN PROGRESS

## Tasks
- [x] P1 Projects
- [ ] C1 engine:compiler
- [ ] C2 Platform library set
- [ ] C3 engine:preview (embedded run)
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

## Phase summary

_Written when the phase ends. The next phase reads only this block._

- Outcome:
- What the next phase inherits:
- Open risks:
