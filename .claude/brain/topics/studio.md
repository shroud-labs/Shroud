# Studio (feature:studio)

Created by P2 (2026-12-19). The main screen: the wrapped app embedded full width, a bottom panel to ask for changes, and the change/crash cards.

## Pieces (`com.shroudlabs.shroud.feature.studio`)

| Class | Job |
|---|---|
| `StudioCoordinator` | One per open project (Koin `factory`, param `ProjectId`), own main-thread scope, closed in `onCleared`. Only writer of `PipelineState`. `open()` (discard leftovers, session branch, `preview.load`), `listen(Flow<VoiceEvent>)`, `submit`, `accept`, `tryAgain`, `undo` ("Go back"), `fix`. Exposes `state`, `progress` (agent step text), `review` (before/after JPEGs). Actions are ignored unless the state allows them. |
| `StudioViewModel` | Combines project name, pipeline (state + progress + decoded review images), `CompiledPreview.status` and input (draft, select mode, selection, notice). Owns surface attach/detach, select mode, mic permission and voice errors → notices. `onCleared` closes coordinator and preview (kills `:preview`). |
| `StudioScreen` / `StudioPanels` | Top bar (back, name, app status pill), app `SurfaceView` (`appSurface` slot so previews can stand in), problem card over the hidden surface, bottom panel: notice, input (selection row, transcript, text field, Point at something, Send, mic), working, review. |

Navigation: `Studio(projectId)` key in `app`; Projects' open action pushes it.

## Pipeline mapping

Idle/Synced → input panel (Synced shows "Saved"). Listening → transcript. Understanding/Editing/Validating/FixLoop/Previewing/Committing → working panel with a step string and the agent's progress text. AwaitingApproval → review card. Failed → problem card (title/message by `FailureReason`; Fix hidden for `GitFailed`). Pushing/Conflict/OfflineQueued map to the input panel until P3/P5/phase 6.

Runtime crashes are applied only while the app is what the user sees (Idle, Synced, Previewing, AwaitingApproval); while the agent works the old build may crash and is replaced anyway.

## Gotchas

- The embedded surface draws above Shroud's window: nothing can be drawn over the app from Compose. Hide the surface (INVISIBLE) instead of removing it.
- `CompiledPreview.load` returns Ready only after the first frame (C3 returned at "Shown"); see `topics/preview.md`.
- Go back must `load()` again, not `restart()`: the rejected build is already the last-good snapshot after 2 s.
- `adb shell input text` with the Gboard IME garbles text and can trigger the Send IME action; type word by word with `KEYCODE_SPACE` between words.
- The template's `CLAUDE.md`/`shroud.yaml` still describe the interpreter, so the agent wrote "in this preview, tapping it does nothing" for a button that did crash (follow-up: shroud.yaml v2 + template docs).

## Tests and device recipe

- JVM: `:feature:studio:testDebugUnitTest` (`StudioCoordinatorTest`: session start, accept → commit + lastGoodCommit, undo, agent failure → fix, runtime crash → fix instruction, secrets block, listening). Uses an in-memory `DataStore` and `unitTests.isReturnDefaultValues` for the `ProjectStorage` Context stub.
- Emulator (P2): import `github.com/shroud-labs/shroud-template-hello`, open it, Point at something → tap title (`home/title`, violet outline), type "make this red" → review card → Keep it → commit `Make home title text pink` on `shroud/20261219-changes`. A crash button change → tap → crash card → Go back restores the saved version; Shroud pid unchanged. Mic: permission dialog → Listening… → stop → "didn't catch that" (no emulator mic input).
- Timings on the emulator: open (cold compiler) ~30 s when the host was loaded, 3.4 s compile when not; agent change 20–40 s end to end.
