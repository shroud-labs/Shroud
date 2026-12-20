# Projects (feature:projects)

Created by P1 (2026-12-19). Listing, creating and importing apps.

## Flows

- **Create** (`ProjectCreator`, local-only since P5): spec check → `Workspace.createFromTemplate` → `GitRepository.initialize` (no remote) → save with `repo = null` ("Only on this phone"). Failures delete the project. GitHub comes later through Publish (`topics/publish.md`).
- **Import** (`ProjectImporter`): `GitHubRepoLink.parse` (github.com links, `owner/repo`) → `find` (404 → accept the bot's invitation → find again; private repos allowed since P5) → not already added → `clone` → `CompatibilityChecker.check` → report. "Add" saves the project; Cancel/Close/back deletes the clone.
- Generated repos in `shroud-labs` are gone (P5); old `SettingUp` records load as phone-only.

## Compatibility report

`ProjectShape` from build-file text (`*.gradle(.kts)`, `libs.versions.toml`): KMP, Compose MP, Android (KMP target or `com.android.application`), iOS targets, `shroud.yaml`. Supported = KMP + Compose MP + Android (gates "Add"). Since C4 the checker is `engine:libraries` `CompatibilityChecker` (`topics/libraries.md`): headline "Shroud can run this app" / "can't run this app yet" / unsupported; check rows add "First screen found" and "Uses only parts Shroud has"; each blocker is one plain sentence (library module names listed for newer/needs-download). A supported app with blockers can still be added.

## Testing on the emulator

- Bot token into a debug build: Settings → Developer → shroud-bot token (P4), or `adb shell run-as com.shroudlabs.shroud sh -c "'mkdir -p files/dev_secrets && cat > files/dev_secrets/github_token'" < ~/.config/shroud/bot_pat`, then (re)start the app; the file name is the `Secret.storageKey`.
- Tap by text: a uiautomator-dump helper (find node by text/content-desc, tap its center bounds) is quicker than coordinates.
- `adb shell input text` drops characters in Compose text fields; type one character per `input text` call.
- Test repos: `shroud-labs/shroud-template-hello` (can run), `JetBrains/compose-multiplatform-ios-android-template` (supported), `android/sunflower` (not KMP).

## Imported apps without shroud.yaml (A1)

- `JetBrains/compose-multiplatform-template` (Kotlin 1.9.21, Compose 1.5.11, Material 2, appcompat 1.6.1, versions in `gradle.properties`) imports with "Shroud can run this app": entry from `setContent`, Material 2 downloaded (16 files). It runs embedded and the agent changes it (2026-12-20, "Make the button green").
- The first library check on the emulator failed with "couldn't download the parts" while the emulator's DNS-over-TLS validation was failing (logcat `resolv`); a retry worked. `LibraryStore` logs nothing on `DownloadFailed`; the detail is only in the result.
