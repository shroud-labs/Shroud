# Phase 6: Robustness

**Goal:** Shroud survives broken apps, offline use, conflicts and red CI; agent quality is measured.

**Status:** IN PROGRESS

## Tasks
- [x] R1 Crash-isolation fixtures
- [ ] R2 Offline queue
- [ ] R3 AI conflict resolution
- [ ] R4 CI-red auto-fix loop
- [ ] R5 Agent eval set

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

### R1 Crash-isolation fixtures (2026-12-20)
- Done: `CrashIsolationDeviceTest` drives the real Studio screen (MainActivity → project → Studio) with a scripted offline `CodeAgent` swapped into Koin. Fixtures: composition throw, onClick throw, coroutine throw, main-thread hang, app OOM (on click), compiler OOM (500k generated functions). Each must show the problem card with "Let Shroud fix it" and "Go back", keep Shroud's pid, and Go back must run the saved version again. A Fix test checks the agent gets `PreviewCrashed` with the stack trace and the repair is saved.
- The fixtures found four production bugs, all fixed: (1) kotlinc catches its own `OutOfMemoryError` and reported it as a compile error ("the new code has mistakes"); `KotlinCompilation` now rethrows it. (2) Near the heap limit kotlinc thrashes in GC for minutes instead of throwing; new `MemoryWatchdog` in `:compiler` (heap ≥ 90 % for 10 s → "out of memory"). (3) After an OOM `:compiler` stayed alive with a ruined heap; the failure now carries `restart`, and `CompilerClient` kills the process (Android restarts the service). (4) `CompiledPreview`: a render replaced by a newer one (surface callback + load at Studio open) was orphaned, timed out 30 s later and killed the *current* process as "hung"; it now completes as `Superseded` and reports the newer render's outcome. Also: while `load()` compiles a new build, the outgoing build's crash/missed heartbeat no longer fails the change (seen under host load during the compiler OOM).
- Files/modules: `app/src/androidTest/.../CrashIsolationDeviceTest.kt` (new), `engine/compiler/{KotlinCompilation,CompilerService,CompilerClient,CompileProtocol,MemoryWatchdog}.kt`, `engine/preview/CompiledPreview.kt`.
- Verified: emulator Pixel_10_Pro API 37: `CrashIsolationDeviceTest` 3/3 (~2 min; problem card: throw 5.6 s, onClick 0.5 s, coroutine 4.5 s, hang 5 s + 0.3 s, app OOM 0.3 s, compiler OOM 11 s instead of the 3 min client timeout). Regression: `PreviewDeviceTest` 4/4, `CompilerDeviceTest` 4/4, `LibrariesDeviceTest` 3/3 (watchdog never fired on normal compiles), `:engine:compiler`, `:engine:preview`, `:feature:studio` unit tests, `:app:lintDebug` 0 errors. **Not verified:** physical device; the agent's validate path hitting a compiler OOM (same `CompileOutcome.Failed` → `AgentEvent.Failed`, reviewed only); `ApkBuildService` OOM (no watchdog/restart there).
- Gotchas: Compose ignores `findAccessibilityNodeInfosByText`; walking into the embedded SurfaceView's accessibility tree when `:preview` is dead stalls each call for seconds (a 4 min timeout took 19 min), so the walk skips `SurfaceView`. `ACTION_SET_TEXT` didn't reach the Studio `OutlinedTextField` reliably; the test focuses it and uses `input text` with one word. A 200k-function source sometimes OOMs in 15 s and sometimes thrashes; 500k reliably fills the heap. The host was heavily loaded (macOS mediaanalysisd/Time Machine, load 20+), which caused the outgoing-build false hang.
- Follow-ups: `ApkBuildService` should use `MemoryWatchdog` + restart (R-phase or B3); `PreviewStatus` pill shows "Running" while a compile error card is up (old build still runs) — cosmetic, P2 follow-up; R5 evals could reuse `ScriptedAgent` style fixtures.

## Phase summary

_Written when the phase ends. The next phase reads only this block._

- Outcome:
- What the next phase inherits:
- Open risks:
