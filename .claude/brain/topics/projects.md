# Projects (feature:projects)

Created by P1 (2026-12-19). Listing, creating and importing apps.

## Flows

- **Create** (`ProjectCreator`): spec check → bot token present → `GitHubRepos.find` must be NotFound → `Workspace.createFromTemplate` → `GitRepository.initialize` ("Create <name> from Shroud template <sha>") → save `SettingUp` → `finish`: `createInOrg` (AlreadyExists tolerated) → `push` (Rejected = name taken) → `protectBranch(main)` → invite signed-in user (non-fatal) → save `Ready`. Local failures delete the project; GitHub failures keep it for "Try again" (list item "Not finished" reopens `CreateProject(resumeProjectId)`).
- **Import** (`ProjectImporter`): `GitHubRepoLink.parse` (github.com links, `owner/repo`) → `find` (private = not found) → not already added → `clone` → `CompatibilityChecker.check` → report. "Add" saves the project; Cancel/Close/back deletes the clone.
- Owner of generated repos: `shroud-labs` (Q3).

## Compatibility report

`ProjectShape` from build-file text (`*.gradle(.kts)`, `libs.versions.toml`): KMP, Compose MP, Android (KMP target or `com.android.application`), iOS targets, `shroud.yaml`. Supported = KMP + Compose MP + Android (gates "Add"). Since C4 the checker is `engine:libraries` `CompatibilityChecker` (`topics/libraries.md`): headline "Shroud can run this app" / "can't run this app yet" / unsupported; check rows add "First screen found" and "Uses only parts Shroud has"; each blocker is one plain sentence (library module names listed for newer/needs-download). A supported app with blockers can still be added.

## Testing on the emulator

- Bot token into a debug build: Settings → Developer → shroud-bot token (P4), or `adb shell run-as com.shroudlabs.shroud sh -c "'mkdir -p files/dev_secrets && cat > files/dev_secrets/github_token'" < ~/.config/shroud/bot_pat`, then (re)start the app; the file name is the `Secret.storageKey`.
- Tap by text: a uiautomator-dump helper (find node by text/content-desc, tap its center bounds) is quicker than coordinates.
- `adb shell input text` drops characters in Compose text fields; type one character per `input text` call.
- Test repos: `shroud-labs/shroud-template-hello` (can run), `JetBrains/compose-multiplatform-ios-android-template` (supported), `android/sunflower` (not KMP).
