# Projects (feature:projects)

Created by P1 (2026-12-19). Listing, creating and importing apps.

## Flows

- **Create** (`ProjectCreator`): spec check → bot token present → `GitHubRepos.find` must be NotFound → `Workspace.createFromTemplate` → `GitRepository.initialize` ("Create <name> from Shroud template <sha>") → save `SettingUp` → `finish`: `createInOrg` (AlreadyExists tolerated) → `push` (Rejected = name taken) → `protectBranch(main)` → invite signed-in user (non-fatal) → save `Ready`. Local failures delete the project; GitHub failures keep it for "Try again" (list item "Not finished" reopens `CreateProject(resumeProjectId)`).
- **Import** (`ProjectImporter`): `GitHubRepoLink.parse` (github.com links, `owner/repo`) → `find` (private = not found) → not already added → `clone` → `CompatibilityChecker.check` → report. "Add" saves the project; Cancel/Close/back deletes the clone.
- Owner of generated repos: `shroud-labs` (Q3).

## Compatibility report

`ProjectShape` from build-file text (`*.gradle(.kts)`, `libs.versions.toml`): KMP, Compose MP, Android (KMP target or `com.android.application`), iOS targets, `shroud.yaml`. `PreviewCoverage`: composables declared in `commonMain` (regex) vs parsed composables with no subset-checker error inside; all files checked together so cross-file calls resolve. Caps: 2 000 files, 512 KB each, 16 MB total (`partial`). Supported = KMP + Compose MP + Android.

## Testing on the emulator

- Bot token into the dev build (dev flavor, debuggable only): `adb shell run-as com.shroudlabs.shroud.dev sh -c "'mkdir -p files/dev_secrets && cat > files/dev_secrets/github_token'" < ~/.config/shroud/bot_pat`, then (re)start the app; the file name is the `Secret.storageKey`.
- Tap by text: a uiautomator-dump helper (find node by text/content-desc, tap its center bounds) is quicker than coordinates.
- Test repos: `JetBrains/compose-multiplatform-ios-android-template` (supported, 0%), `android/sunflower` (not KMP).
