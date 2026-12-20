# Release distribution (B3)

## How to cut a release
1. `main` is green and pushed.
2. `git tag -a v0.2.0 -m "<notes for users, plain language>" && git push origin v0.2.0`
3. `.github/workflows/release.yml` builds, verifies and publishes `shroud-0.2.0.apk` as release `v0.2.0` (notes = tag message). About 10 minutes.
4. Installed release builds see it on the next cold start (Projects banner) or in Settings → Shroud updates.

## Pieces
- `app/build.gradle.kts`: `SHROUD_VERSION_NAME`/`SHROUD_VERSION_CODE` env override the defaults `0.1.0`/`1`. A `release` signing config exists only when `SHROUD_KEYSTORE_PATH` is set (plus `SHROUD_KEYSTORE_PASSWORD`, `SHROUD_KEY_ALIAS`, `SHROUD_KEY_PASSWORD`). Otherwise the local release build is unsigned.
- `engine:github` `ShroudReleases`: `latest()` (anonymous `GET /repos/shroud-labs/Shroud/releases/latest`, 404 → none, skips drafts/prereleases, only an `.apk` asset under `github.com/shroud-labs/Shroud/releases/download/`), `download()` (own Ktor client with redirects on and no auth, streams to a file and checks size and the `digest` SHA-256). `AppVersion` parses `vX.Y.Z`.
- `engine:apk` `ShroudUpdater`: `StateFlow<UpdateState>` (NotChecked, Checking, UpToDate, Available, Downloading, Installing, Failed(problem, version?)). `checkOnStart()` (ProjectsViewModel init; skipped when the APK is debuggable), `check()`, `install()` (cache `shroud-update/`, then `AppInstaller.install(apk, ownPackage)`). Success kills the process, so `Installed` is rarely observed.
- UI: `feature:settings` `SettingsUpdateSection.kt` (first section), `feature:projects` `UpdateBanner` under the top bar.

## Local signed build (dev machine only)
```bash
set -a; . ~/.config/shroud/release-keystore.env; set +a
SHROUD_VERSION_NAME=0.0.9 SHROUD_VERSION_CODE=9 ./gradlew :app:assembleRelease
```
Then free disk (see HANDOFF). Verify: `apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk` → `e5930d24…fb49`.

## Releases so far
- `v0.1.0` (2026-12-20, commit `b6579bc`): first release. **Import crashes in it** (SecretRules resource path, fixed after the tag). 
- `v0.1.1` (2026-12-20): "Fixes a crash when importing an app from GitHub." Release run green.

## Gotchas
- Debug and release keys differ: going from one to the other needs an uninstall, which wipes all app data.
- PackageInstaller self-update: the first time, Android asks to allow installs from Shroud (same permission as Create APK). Going through that Settings toggle aborts the session (`STATUS_FAILURE_ABORTED` → "didn't install … Try again"), and Try again downloads the 89 MB again (follow-up: keep the verified APK for a retry).
- Play Protect shows "App scan recommended" for an APK it hasn't seen. "Install without scanning" sits inside the text block (tap its centre, ~640,1762 on the Pixel 10 Pro emulator). Users will see this for every new release until Google knows the APK.
- After a successful self-update, Android 17 on the emulator restarted Shroud by itself (new process, Projects screen). The copy says "restarts … if it doesn't, open it again".
- R8 repackages classes, so `Class.getResourceAsStream("relative.json")` breaks in release. Always use an absolute `/com/...` path (B3 found this in `SecretRules`: import crashed only in release).
- The CI runner's 4 GB daemon heap OOMs in R8; `release.yml` passes `-Dorg.gradle.jvmargs="-Xmx8g ..."`.
- A failed release run publishes nothing, so the tag can be deleted and pushed again.
- apksigner prints `V2 Signer: certificate SHA-256 digest: <lowercase hex>`; the workflow greps it case-insensitively.
- Env-var signing values end up in Gradle's configuration cache (encrypted on disk). Acceptable on CI and the dev machine.
