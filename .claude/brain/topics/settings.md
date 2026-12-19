# Settings (feature:settings) and developer mode

Created by P4 (2026-12-19). One screen opened from the gear on Projects and from Studio's "Add your Claude key" card.

## Sections

| Section | Source | Notes |
|---|---|---|
| Claude key | `SecretStore` (`Secret.AnthropicApiKey`) + `engine:agent` `ApiKeyVerifier` | Paste → "Check and save" calls `models.retrieve(claude-opus-5-5)` (free) with the key; Valid → stored, field cleared. Rejected/Offline/Failed → plain error. Saved state shows Replace / Remove, never any part of the key. "Get a key" opens `platform.claude.com/settings/keys`. |
| Claude model | `AppSettings.model` (DataStore `settings`, key `agent_model` = enum name) | `AgentModel` in `core:domain`: Opus 5.5 (default), Sonnet 5.5, Fable 5.2 with list prices. The agent reads it on every run. |
| Usage this month | `UsageRepository` (DataStore `usage`, key `usage_yyyy-MM`, JSON per model) | "About $X" + "N changes requested". Estimate = tokens × list price (cache write at the 5-minute price). A request counts when the agent run starts with a key; tokens are added per turn, priced by the model that answered (refusal fallback) when Shroud knows it. Links to `platform.claude.com/usage`. |
| GitHub | `GitHubAuth` (device flow, E3) | Sign in → user code shown large → "Copy code and open GitHub" (clipboard + browser) → polls → "Signed in as @login". Cancel cancels polling. A stored token GitHub can't verify (offline) shows "Unverified" with Sign out. |
| Your apps | `ProjectRepository` | Delete → dialog ("removed from this phone, including unpublished changes; GitHub repo untouched") → `projects.delete` (folder + record). |
| Developer (debug only) | `AppSettings.devMode`, `Secret.GitHubToken` | Developer mode switch; bot token field (save/remove). `dev_secrets` import still works. |

## Developer mode

- Only in debug builds. Composables are behind `BuildConfig.DEBUG` (`buildFeatures.buildConfig = true` in `feature:settings` and `feature:studio`); R8 drops them and the resource shrinker drops their strings. Checked on the release APK: no `settings_dev_*` / `studio_dev_*` resources or test tags in dex.
- When on: Settings shows the month's token totals; Studio's review card has "Developer details" (tokens for this change + raw diff). The coordinator takes `devDetails: suspend () -> Boolean` (Koin: `BuildConfig.DEBUG && settings.devMode.first()`) and asks `GitRepository.diff(projectId, 60_000)` only then.
- `GitRepository.diff` = HEAD tree vs working tree (includes untracked, non-ignored files), unified diff, cut with "… (cut)".

## Missing or rejected key

`AnthropicCodeAgent` emits `FailureReason.ApiKeyNeeded(rejected)` when no key is stored or the API answers 401. Studio shows a card with Open Settings / Try again / Go back. Try again (`coordinator.fix()`) re-runs the pending request with no previous failure.

## Device recipe

- Tap by text with a uiautomator-dump helper (Settings has no `testTagsAsResourceId`; match `text`/`content-desc`). Studio's back is the system back key.
- Typing the real key: read `~/.config/shroud/anthropic_key` into a shell variable and send one character per `adb shell input text` call; never echo it. `keyevent 4` to hide the keyboard also closes the screen.
- The emulator's floating IME toolbar can cover buttons; tap targets by node bounds still work.

## Follow-ups

- No unit test for `SettingsViewModel` (needs fakes for `SecretStore`/`GitHubAuth`/`ApiKeyVerifier`, which are concrete Android-backed classes). Covered on the emulator.
- Prices in `AgentModel` are hand-copied (2026-12-19); update when Anthropic changes them.
- P5 uses the signed-in login for PR credit ("Requested by @user").
