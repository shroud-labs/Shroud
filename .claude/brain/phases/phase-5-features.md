# Phase 5: Features

**Goal:** User-facing flows for non-developers on the compiled runtime: Studio, changes, settings, publish.

**Status:** IN PROGRESS

## Tasks
- [x] P2 Studio
- [ ] P3 Changes
- [ ] P4 Settings + dev mode
- [ ] P5 Publish
- [ ] P6 On-phone APK build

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

### P2 Studio (2026-12-19)
- Done: new `feature:studio` (Contract/UiState/UiEvent/ViewModel, Route + Screen + panels, `studioModule`, `Studio` nav key opened from Projects). `StudioCoordinator` drives `PipelineState`: session branch on open, agent → compile → preview → review card (summary + before/after JPEGs) → Keep it (local commit, `lastGoodCommit` saved) / Try again / Go back; crash card with Let Shroud fix it / Go back; voice fills the text field for editing; select mode with a violet outline in the app.
- Engine: `PreviewEngine.restart()` + `snapshot()`; `:preview` `snapshot(maxWidth)` (software draw → JPEG) and `SelectFrame` highlight; `CompiledPreview.close()` kills + unbinds `:preview`; **`load()` completes on the first frame** (heartbeat starts then, timeout 30 s) after a false "hung" on a slow first composition.
- Files/modules: `feature/studio/**`, `core/domain/.../PreviewEngine.kt`, `engine/preview/{IPreviewService.aidl,PreviewService.kt,CompiledPreview.kt}`, `app/{build.gradle.kts,ShroudApplication.kt,navigation/*}`, `settings.gradle.kts`.
- Verified: `StudioCoordinatorTest` 7/7; all module unit tests + `:app:lintDebug` (only old warnings); `PreviewDeviceTest` 4/4 after the first-frame change. Emulator end to end with the real agent on an imported `shroud-template-hello`: select title → "make this red" (the IME garbled it to "make it pinke / ths red") → review card with before/after → Keep it → commit `Make home title text pink` on `shroud/20261219-changes`. Crash-button change → tap → crash card → Go back restored the saved version, Shroud pid unchanged. Mic: permission dialog, Listening…, stop → "didn't catch that". Leaving Studio kills `:preview`. **Not verified:** a spoken request end to end (emulator had no mic input; E6 verified recognition with WAV files), Let Shroud fix it and Try again on device (unit-tested only), physical device, R8 release build, font scale 2 and dark mode on device.
- Gotchas: the embedded surface is above Shroud's window, so the "overlay" is a bottom panel and cards replace the app (decisions.md). A loaded host made kotlinc take 124 s once (3 s normally). The template's interpreter-era `CLAUDE.md` made the agent claim a crash button "does nothing in this preview".
- Follow-ups: forward system back to the embedded app and pass insets (P3 or R-phase); template `CLAUDE.md`/`shroud.yaml` v2 without interpreter text (urgent for agent quality; existing follow-up); show which file/attempt in FixLoop and a cancel button while the agent works (P3); a floating mic over the app via a Popup window could be revisited; history of changes and revert-based undo are P3.

## Phase summary

_Written when the phase ends. The next phase reads only this block._

- Outcome:
- What the next phase inherits:
- Open risks:
