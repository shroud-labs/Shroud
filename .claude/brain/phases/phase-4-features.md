# Phase 4: Features

**Goal:** User-facing flows for non-developers.

**Status:** IN PROGRESS

## Tasks
- [x] P1 Projects
- [ ] P2 Studio
- [ ] P3 Changes
- [ ] P4 Settings + dev mode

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

## Phase summary

_Written when the phase ends. The next phase reads only this block._

- Outcome:
- What the next phase inherits:
- Open risks:
