# Phase 5: Features

**Goal:** User-facing flows for non-developers on the compiled runtime: Studio, changes, settings, publish.

**Status:** IN PROGRESS

## Tasks
- [x] P2 Studio
- [x] P3 Changes
- [x] P4 Settings + dev mode
- [x] P5 Publish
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

### P3 Changes (2026-12-19)
- Done: `GitRepository` gained `history`, `defaultBranchStatus`, `mergeDefaultBranch(MergeResolution)` and `resetTo` (`engine/git/SyncOps.kt`). Studio: "Your changes" history (top-bar icon, replaces the app, system back closes) with Go back (revert) on changes saved on this phone; on open Shroud fetches and fast-forwards, or shows "Someone else changed this app" with Let Shroud combine them / Keep mine / Keep theirs. Every choice is previewed and reviewed; Go back from the review returns to the conflict. Positive notices (got latest, went back) are no longer red.
- Files/modules: `core/domain/GitRepository.kt`, `engine/git/{SyncOps,JGitRepository,RemoteOps}.kt`, `feature/studio/{StudioCoordinator,PublishedChanges,StudioCards,StudioViewModel,StudioScreen,StudioPanels,StudioUiState}.kt`, strings, `core/designsystem/ShroudIcons.History`.
- Verified: `SyncScenarioTest` 7/7 (history, fast-forward, combine markers + merge commit, keep mine, keep theirs, abandon merge, resetTo) + existing engine:git tests; `StudioCoordinatorTest` 16/16; feature:projects + core:domain tests; `:app:lintDebug` 0 errors. Emulator: history of the imported template; Go back on the newest change → app reloaded without it, "Went back"; simulated conflict (origin pointed at a `file://` bare repo on the device whose main made the title blue vs the phone's pink) → conflict card → Keep theirs review (blue title) → Go back → conflict card → Let Shroud combine them (real agent) → review with the agent's plain explanation → Keep it → merge commit, reopening shows no conflict. **Not verified:** a real GitHub conflict (no external writes), Keep mine on device (unit + JGit tests), go-back rollback when the reverted code fails (unit test), physical device, R8 release.
- Gotchas: JGit `MergeCommand.setCommit(false)` writes `MERGE_HEAD` for every strategy, and `reset --hard` clears it. Test methods in `sharedTest` must return Unit (`runBlocking<Unit>`), or JUnit rejects the class. The device repo now holds the simulated "Make the home title blue" commit locally (shows as saved on this phone).
- Follow-ups: the conflict review has no "before" picture (the app isn't loaded at conflict time; P5/R3 could load the old build first); top-bar pill says "Starting" while the conflict card is shown; `StudioCoordinator` is ~450 lines (split further if P5 adds pushing); conflicts are only checked on open (P5 should check before push, R2 offline queue); R3 tunes the combine prompt and evals it.

### P4 Settings + dev mode (2026-12-19)
- Done: new `feature:settings` (gear on Projects, `Settings` nav key): Claude key paste + "Check and save" (free models lookup via `ApiKeyVerifier`, Keystore `SecretStore`), model choice (Opus 5.5 default, Sonnet 5.5, Fable 5.2; `AgentModel` in `core:domain`, `AppSettings` in `core:data`), "Usage this month" estimated cost + request count (`UsageRepository`, list prices), GitHub device-flow sign-in/out, Your apps with delete confirmation, and a debug-only Developer section (developer mode switch, bot token entry).
- Agent: model from Settings; records usage per turn and in `ChangeSet.usage`; no key or a 401 → `FailureReason.ApiKeyNeeded(rejected)`. Studio shows "Add your Claude key" (Open Settings / Try again / Go back); Try again re-runs the request without a previous failure. Developer mode adds "Developer details" (tokens + raw diff from new `GitRepository.diff`) to the review card.
- Files/modules: `feature/settings/**` (new), `core/domain/{AgentModel,ChangeSet,PipelineState,GitRepository}.kt`, `core/data/{AppSettings,UsageRepository,DataModule}.kt`, `engine/agent/{AnthropicCodeAgent,ApiKeyVerifier,AgentModule,AgentPrompt}.kt`, `engine/git/{SyncOps,JGitRepository}.kt`, `feature/studio/{StudioCoordinator,StudioViewModel,StudioUiState,StudioCards,StudioPanels,StudioScreen,StudioModule,StudioDevDetails}.kt`, `feature/projects/Projects*`, `core/designsystem/ShroudIcons.Settings`, `app/{ShroudApplication,navigation/*,build.gradle.kts}`, `settings.gradle.kts`.
- Verified: unit tests all modules (new: `UsageRepositoryTest` 2, `SyncScenarioTest.diff…`, `StudioCoordinatorTest` key retry + dev details → 18/18), `:app:lintDebug` 0 errors, `AgentLoopDeviceTest` 4/4. Emulator: removed the key → Studio request → key card → Open Settings → bad key rejected with plain message → real key typed and saved ("Key checked and saved") → Try again → real agent made the greeting green → review with Developer details (tokens, diff) → Go back. Settings then showed "About $0.07 · 1 change requested" (matches hand calculation). GitHub sign-in showed a real device code and opened Chrome; Cancel worked. Delete dialog shown, cancelled. Release APK: no dev strings/tags (aapt2 + dex scan), user ones present. **Not verified:** completing GitHub sign-in (needs a GitHub account approving in a browser), actually deleting a project on device (existing `ProjectRepository.delete`), the rejected-key card after a 401 mid-run (unit path only), physical device, dark mode/font scale on device.
- Gotchas: host disk ran out twice (release build writes ~600 MB of mapping files); delete `app/build/outputs/mapping/release`, `app/build/intermediates/{mapping,unmerged_obfuscation_mapping_file}/release` after checks. `AgentLoopDeviceTest` had been failing since C4 (fixture lost `shroud.yaml`); fixed. `keyevent 4` to hide the IME closes the screen.
- Follow-ups: `SettingsViewModel` unit test needs injectable fakes (later, if Settings grows); P5 credits the signed-in GitHub login in PR bodies and uses the bot token entry; price table in `AgentModel` must track Anthropic's prices.

### P5 Publish (2026-12-19/20)
- Done: creating is local-only (`Project.repo` nullable, "Only on this phone", no GitHub field, legacy `SettingUp` records load as phone-only). New `feature:publish` (Studio cloud icon → `Publish(projectId)`): Connect a phone-only app to an empty repo (accepts shroud-bot's invitation), Publish (adds `ci.yml` if missing → push → PR crediting the signed-in login → poll CI → squash-merge → new session), Create APK via `workflow_dispatch` + `android-apk` artifact link. Imports accept private repos after accepting the invitation. Runs live in a process-wide scope.
- Engines: `GitRepository.connect`, `push(branch)`, `SESSION_SLUG` in core:domain; engine:github `acceptInvitation`, `hasCommits`, `RepoInfo.canPush`, `dispatch`, `dispatchedRun`, `watchRun`, `artifacts`; engine:workspace `CiWorkflow` (Android-only build check, optional `LOCAL_PROPERTIES` secret).
- Files/modules: `feature/publish/**` (new), `core/domain/{Project,GitRepository}.kt`, `core/data/ProjectRepository.kt`, `engine/git/{JGitRepository,RemoteOps}.kt`, `engine/github/{GitHubRepos,GitHubActions}.kt`, `engine/workspace/{CiWorkflow,Workspace}.kt`, `feature/projects/**` (create, list, importer), `feature/studio/{StudioScreen,StudioViewModel,StudioUiState,StudioCoordinator,PublishedChanges}.kt`, `feature/settings/*` (nullable repo), `core/designsystem/ShroudIcons.Publish`, `app/{ShroudApplication,navigation/*,build.gradle.kts}`, `settings.gradle.kts`. Template: local branch `ci/apk-artifact` (APK upload step), not pushed.
- Verified: unit tests all modules (new `PublisherTest` 9, `PublishApiTest` 7, `CiWorkflowTest`, `GitScenarioTest.phoneOnlyAppIsConnectedAndPublishedLater`), lint 0 errors. Real GitHub with the private `koubicl/Nivali` (user's choice) and a classic bot PAT: Shroud accepted the bot invitation; Connect refused the non-empty repo; import of the private repo; PR #8 opened with the generated `ci.yml`, CI red (missing `local.properties`) → "GitHub found that the app doesn't build", not merged; after adding the `LOCAL_PROPERTIES` secret, PR #9 opened, CI green, PR merged, phone moved to a new session; Create APK → manual run on `develop` green → "Download app file" link (22 MB `android-apk`). Emulator: local create, phone-only app runs in Studio, Connect form and errors, Publish screen states. **Not verified:** Shroud's own squash merge on real GitHub (PR #9 was merged by hand on GitHub before CI finished; Shroud reported Published; the squash call is unit-tested; user accepted), publishing a phone-only app into an empty repo end to end (unit + JGit scenario only), the APK download in a browser, physical device, R8 release build (Publish shows Unavailable without a token).
- Gotchas: fine-grained PATs can't reach a personal repo as a collaborator nor list invitations → classic PAT. `GET /actions/workflows/ci.yml/runs` is 404 until a PR-added workflow registers. A user can merge on GitHub while Shroud waits (no branch protection on free private repos) → handled as Published. Cold-booted emulator ANRs on input for a minute (load ~25).
- Follow-ups: push the template PR `ci/apk-artifact` (needs the user's OK); R2 offline queue/resume after process death; R3 combine from the Publish screen instead of "close and reopen"; R4 CI-red auto-fix; remove or reuse unused `createInOrg`/`addCollaborator`/`protectBranch` (B2); Nivali's `LOCAL_PROPERTIES` holds a placeholder contract (user replaces it).

## Phase summary

_Written when the phase ends. The next phase reads only this block._

- Outcome:
- What the next phase inherits:
- Open risks:
