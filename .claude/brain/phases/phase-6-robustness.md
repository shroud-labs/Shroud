# Phase 6: Robustness

**Goal:** Shroud survives broken apps, offline use, conflicts and red CI; agent quality is measured.

**Status:** IN PROGRESS

## Tasks
- [x] R1 Crash-isolation fixtures
- [x] R2 Offline queue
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

### R2 Offline queue (2026-12-20)
- Done: Publishing offline (or with GitHub busy) queues the whole publish in WorkManager (`PublishQueue` / `WorkManagerPublishQueue` / `PublishWorker`, unique work per project, network constraint). The worker runs the normal `Publisher` flow and retries while offline or while a change is under review. Publish card: "Waiting for the internet…" + "Don't publish"; the Ready card warns when offline. Studio offline: one explanatory line, Send disabled, mic hidden, Fix/Try again/Combine hidden; Keep it, Go back and the running app work.
- Files/modules: `feature/publish/{PublishQueue,Publisher,PublishModels,PublishUiState,PublishViewModel,PublishScreen,PublishModule}.kt` + strings, `feature/studio/{StudioViewModel,StudioUiState,StudioPanels,StudioCards,StudioScreen,StudioModule}.kt` + strings, `app/{ShroudApplication.kt,AndroidManifest.xml,build.gradle.kts}`, `gradle/libs.versions.toml`, `engine/agent/AnthropicCodeAgent.kt` (network errors now logged).
- Verified: `PublisherTest` 14/14 (5 new: queued offline, retry then publish, waits for a change under review, cancel, user-facing failures not queued), `StudioCoordinatorTest` 18/18, `:engine:agent` tests, `:app:lintDebug` 0 errors. Emulator (Pixel_10_Pro API 37), airplane mode: Studio offline states (screenshots); template-hello change made online, airplane on → Try again hidden → Keep it committed locally (`6116103`) and the app kept running; Go back offline → revert commit `c822c17` + new build (gen 5) shown. Nivali (already published, no new commits): Publish offline → Queued card + JobScheduler job → HOME, `am kill` → airplane off → JobScheduler started a new process, `PublishWorker` ran the full flow online → `NothingToPublish` → `SUCCESS`; the restored Publish screen showed "There are no new changes to publish". **Not verified:** a real push/PR/merge from the queue (user chose no GitHub writes; the push path is the unchanged P5 flow, covered by `PublisherTest`), R8 release build with WorkManager, physical device.
- Gotchas: `uiautomator dump` hangs in Studio sometimes (embedded SurfaceView); the tap helper needs a timeout. Cold start under host load (load 10–14) gave an ANR dialog that is only a starved main thread (dropbox `data_app_anr` trace readable via `adb shell dumpsys dropbox --print data_app_anr` without root). `compose-multiplatform-template` (JetBrains) has no `shroud.yaml`, so the agent refuses it before calling the API ("Check your internet connection and your Anthropic key" card is misleading there). WorkManager logs `Worker result SUCCESS` under `WM-WorkerWrapper`; `Publisher` now logs each run's outcome.
- Follow-ups: tell the user about a queued publish that finished while Shroud was closed (notification or a badge in Projects/Studio; outcomes after process death are only logged) — R-phase or B-phase; problem card copy still says "Let it try again" while offline; the agent's "shroud.yaml missing" failure should get its own message (with shroud.yaml v2 follow-up); CI APK card offline just fails (could queue too); verify release/R8 with WorkManager at B3.

## Phase summary

_Written when the phase ends. The next phase reads only this block._

- Outcome:
- What the next phase inherits:
- Open risks:
