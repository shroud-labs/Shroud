# Studio (feature:studio)

Created by P2 (2026-12-19). The main screen: the wrapped app embedded full width, a bottom panel to ask for changes, and the change/crash cards.

## Pieces (`com.shroudlabs.shroud.feature.studio`)

| Class | Job |
|---|---|
| `StudioCoordinator` | One per open project (Koin `factory`, param `ProjectId`), own main-thread scope, closed in `onCleared`. Only writer of `PipelineState`. `open()` (discard leftovers, session branch, `preview.load`), `listen(Flow<VoiceEvent>)`, `submit`, `accept`, `tryAgain`, `undo` ("Go back"), `fix`, `goBack(entry)`, `resolveConflict`. Exposes `state`, `progress` (agent step text), `review` (before/after JPEGs), `history`, `resolution`, `messages`. Actions are ignored unless the state allows them. |
| `StudioViewModel` | Combines project name, pipeline (state + progress + decoded review images), `CompiledPreview.status` and input (draft, select mode, selection, notice). Owns surface attach/detach, select mode, mic permission and voice errors → notices. `onCleared` closes coordinator and preview (kills `:preview`). |
| `StudioScreen` / `StudioPanels` | Top bar (back, name, app status pill), app `SurfaceView` (`appSurface` slot so previews can stand in), problem card over the hidden surface, bottom panel: notice, input (selection row, transcript, text field, Point at something, Send, mic), working, review. |
| `PublishedChanges` | Git steps around the remote default branch (fetch, fast-forward, conflict detection, new session after a published one), history, merge change sets and the combine request. Returns outcomes; the coordinator writes state. |
| `StudioCards` | Problem card, conflict card, history list (`HistoryList`, `HistoryRow`). |

Navigation: `Studio(projectId)` key in `app`; Projects' open action pushes it.

## Changes and conflicts (P3)

- Open: discard leftovers → session branch → `PublishedChanges.takeIn()` (fetch; Behind → fast-forward + "Got the latest" notice; Diverged → `PipelineState.Conflict`, or a new session when the branch was already merged) → history → load app. Fetch failures are ignored.
- Conflict: `resolveConflict(resolution)` → `mergeDefaultBranch` (uncommitted) → review (Combine with markers runs the agent first). `coordinator.resolution` is non-null during it; the VM uses it for review titles, hides Try again for Keep mine/theirs, and hides the agent's internal instruction. Keep it commits the merge; Go back (`undo`) aborts it and returns to the conflict state.
- AI conflicts (R3): the Combine request gets `Divergence` (non-merge subjects on each side since the split, `GitRepository.divergence`, read before the merge) and the conflicted files; `PublishedChanges.COMBINE_INSTRUCTION` says keep both, and for an irreconcilable detail keep this phone's and say so. The agent's `finish` is refused while a text file still has a complete `<<<<<<< / ======= / >>>>>>>` sequence (`ToolExecutor.unresolvedConflicts`). Before the conflict card shows, the user's version runs (open) or is already running (`checkPublished`) and its snapshot becomes the review's "before" picture (`conflictBefore`); its crashes don't hide the conflict (`preparingConflict`).
- `checkPublished()`: `StudioViewModel.onScreenResumed()` (LifecycleResumeEffect) calls it only when coming back from Publish (`checkOnReturn`). It fetches and takes in like open does; ignored while busy. Logs `checking for published changes` / `published changes: <state>`.
- History: `coordinator.history` (50 newest, refreshed after open, save, go back). Go back only on unpublished, non-merge, non-root changes not already gone back. `goBack` reverts, loads; on load failure `resetTo` the previous head + "can't undo" notice.
- Notices: `StudioMessage` from the coordinator → `StudioNotice(text, isProblem)`.

## Pipeline mapping

Idle/Synced → input panel (Synced shows "Saved"). Listening → transcript. Understanding/Editing/Validating/FixLoop/Previewing/Committing → working panel with a step string and the agent's progress text. AwaitingApproval → review card. Failed → problem card (title/message by `FailureReason`; Fix hidden for `GitFailed`). Conflict → conflict card (replaces the app). Pushing/OfflineQueued stay unused (publishing has its own state).

Offline (R2): `StudioUiState.Loaded.offline` from `ConnectivityMonitor`. Offline hides what needs the agent: Send disabled, mic hidden, `Problem.canFix` and `Review.canTryAgain` forced false, Combine hidden on the conflict card; `OfflineRow` explains above the panel. Keep it, Go back, Keep mine/theirs work offline.

Runtime crashes are applied only while the app is what the user sees (Idle, Synced, Previewing, AwaitingApproval); while the agent works the old build may crash and is replaced anyway.

## Gotchas

- Coming back from another screen (Publish, Settings) Compose creates a **new** SurfaceView; `CompiledPreview.attach` then re-renders the loaded build on it (fixed in R3; before, the app area stayed blank).
- The embedded surface draws above Shroud's window: nothing can be drawn over the app from Compose. Hide the surface (INVISIBLE) instead of removing it.
- `CompiledPreview.load` returns Ready only after the first frame (C3 returned at "Shown"); see `topics/preview.md`.
- Go back must `load()` again, not `restart()`: the rejected build is already the last-good snapshot after 2 s.
- `adb shell input text` with the Gboard IME garbles text and can trigger the Send IME action; type word by word with `KEYCODE_SPACE` between words.
- The template's `CLAUDE.md`/`shroud.yaml` still describe the interpreter, so the agent wrote "in this preview, tapping it does nothing" for a button that did crash (follow-up: shroud.yaml v2 + template docs).

## Tests and device recipe

- Real conflict on GitHub (R3, `shroud-labs/shroud-p1-demo`, main protected): phone change → Keep it; on the host clone, branch + change the same line → `gh pr create` → wait for "CI passed" → `gh pr merge --squash`. In Studio: Publish → "Someone else published…" → back → conflict card → Let Shroud combine them → review (before/after) → Keep it → Publish → PR + CI + merge by Shroud. ~3 min per CI run.
- Simulated conflict on the emulator (no GitHub writes): on the host `git clone --bare` the project's repo, commit a change to `main` in a work clone that touches the same line as a phone change, `tar` the bare repo, `adb push` to `/data/local/tmp`, `run-as com.shroudlabs.shroud` extract it under `files/testremote/`, back up `.git/config`, `sed` `remote.origin.url` to `file:///data/user/0/com.shroudlabs.shroud/files/testremote/remote.git`, reopen Studio. Restore the config afterwards. Use `adb shell "run-as … sh -c '…'"` (outer double quotes) or the quoting breaks.

- JVM: `:feature:studio:testDebugUnitTest` (`StudioCoordinatorTest`: session start, accept → commit + lastGoodCommit, undo, agent failure → fix, runtime crash → fix instruction, secrets block, listening). Uses an in-memory `DataStore` and `unitTests.isReturnDefaultValues` for the `ProjectStorage` Context stub.
- Emulator (P2): import `github.com/shroud-labs/shroud-template-hello`, open it, Point at something → tap title (`home/title`, violet outline), type "make this red" → review card → Keep it → commit `Make home title text pink` on `shroud/20261219-changes`. A crash button change → tap → crash card → Go back restores the saved version; Shroud pid unchanged. Mic: permission dialog → Listening… → stop → "didn't catch that" (no emulator mic input).
- R1 crash fixtures through the real UI (offline, scripted agent): `CrashIsolationDeviceTest` (throw, onClick, coroutine, hang, app OOM, compiler OOM, Fix). ~2 min. Drives Compose via `UiAutomation.rootInActiveWindow` (tree walk that skips `SurfaceView`; Compose ignores `findAccessibilityNodeInfosByText`), types with field click + `input text oneword` (`ACTION_SET_TEXT` was unreliable). Screenshots `/sdcard/Download/r1-*.png`.
  ```
  adb shell am instrument -w -e class com.shroudlabs.shroud.CrashIsolationDeviceTest com.shroudlabs.shroud.test/androidx.test.runner.AndroidJUnitRunner
  ```
- Timings on the emulator: open (cold compiler) ~30 s when the host was loaded, 3.4 s compile when not; agent change 20–40 s end to end.
