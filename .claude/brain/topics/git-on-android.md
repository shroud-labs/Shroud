# Git on Android (JGit + GitHub REST)

Created by S3 (2026-12-19). Read before E2 (`engine:git`) and E3 (`engine:github`).

## What S3 proved

On the `Pixel_10_Pro` emulator (API 37), debug and R8 release builds of `spikes/s3`:
clone over HTTPS → create branch `shroud/<yyyyMMdd-HHmmss>-<slug>` → write file → commit as the bot → fetch → push (no force) → open PR via `POST /repos/{owner}/{repo}/pulls`.
Result: PRs #1 and #2 in `shroud-labs/shroud-s3-sandbox`, opened by `shroud-bot`, commits authored and committed by `shroud-bot` and linked to its GitHub account.

Timings on the emulator, tiny repo: clone 2.0 s, branch 8 ms, commit 7 ms, fetch 0.9 s, push 1.4 s, PR create under 1 s.

## Setup that works

- `org.eclipse.jgit:org.eclipse.jgit:8.0.0.202612020050-r` + `org.slf4j:slf4j-nop` (JGit logs through slf4j; nop silences the "no provider" warning).
- `isCoreLibraryDesugaringEnabled = true` with `desugar_jdk_libs`. Only tested on API 37; minSdk 26 is **not verified** (see open points).
- R8: `-keep class org.eclipse.jgit.** { *; }` plus `-dontwarn` for `org.eclipse.jgit.**`, `org.slf4j.**`, `java.lang.management.**`, `javax.management.**`. Release APK 2.6 MB in total (classes.dex 3.9 MB uncompressed with JGit fully kept). E2 should try narrower keep rules.
- Credentials: `UsernamePasswordCredentialsProvider("x-access-token", token)`. GitHub accepts any username with a PAT; `x-access-token` is also the username for GitHub App installation tokens, so the same code works after B2.
- Commit identity: `PersonIdent(login, "<id>+<login>@users.noreply.github.com")` for both author and committer. GitHub links the commit to the account by that noreply email. `shroud-bot` id is 371047319.
- PR author is whoever owns the token; nothing else is needed.
- PR API: plain `HttpURLConnection` + `org.json` (both in the Android platform), headers `Authorization: Bearer`, `Accept: application/vnd.github+json`, `X-GitHub-Api-Version: 2022-11-28`. Success is HTTP 201.

## Gotchas

- **Never exclude `**/*.properties` from packaging.** JGit loads `org/eclipse/jgit/internal/JGitText.properties` as a resource bundle; without it every command fails with `ExceptionInInitializerError` in `FS$FileStoreAttributes` (root cause `ClassCastException: JGitText cannot be cast to ResourceBundle`). Exclude only specific `META-INF/*` files.
- JGit needed no `SystemReader` override, no `user.home` hack and no git executable on API 37.
- JGit does not write credentials into `.git/config`; the remote URL stays token-free. Keep it that way: never put a token in the URL.
- Fine-grained PAT pitfalls seen during setup:
  - A fine-grained PAT reaches an org's repos only if the token owner is an org **member**; outside collaborator access does not count. The resource owner must be the org.
  - A token created before the repo existed cannot be scoped to it.
  - `git-receive-pack not permitted` on push = token lacks Contents: write. "Resource not accessible by personal access token" on PR create = lacks Pull requests: write.
  - Preflight from a dev machine: `curl -u x-access-token:$T https://github.com/<o>/<r>.git/info/refs?service=git-receive-pack` returns 200 when push is allowed, 403 when not.
- Dev automation: typing a secret with `adb shell input text` at fixed coordinates is dangerous; a mis-tap put the token in a plain-text field. Find the field via `uiautomator dump`, check `focused="true"`, only then type.

## Open points for E2/E3

- Verify JGit 8 on an API 26–33 device or emulator (desugaring coverage of `java.nio.file`, `java.time`). If it fails, try JGit 7.x and record the floor.
- Shallow clone (`setDepth(1)`) and progress monitor for large imported repos (E2).
- Push rejection handling: non-fast-forward → fetch + rebase/merge flow, never force (E2, R3).
- Pre-commit secret scan in `engine:git` (E2).
- Token storage: runtime entry in the dev-only settings screen, held in Keystore-backed `SecretStore`; the spike held it only in memory (E3/F-phase settings).
- Not tested on a physical device.

## engine:git (E2)

- API and behaviour: `JGitRepository` in `engine/git`, contract in `core:domain` `GitRepository.kt`; reasons in `decisions.md` (E2 entry).
- `.git/config` holds `shroud.defaultBranch`, `shroud.owner`, `shroud.repo`, `user.name/email` (bot; revert commits read it), `core.autocrlf=false`. No token.
- `remoteUrl` is injectable: production `https://github.com/<owner>/<repo>.git`, tests a `file:` bare repo.
- Error mapping (`RemoteFailures.kt`): Unknown host/connect/timeout → Offline; `NoRemoteRepositoryException` or "not found" → NotFound; "not authorized", "authentication is required", "not permitted", 401/403 → Unauthorized. Unauthenticated GitHub answers 401 for missing repos, so an unknown public repo shows as Unauthorized.
- Push: fetch, refuse locally if `origin/<branch>` is not an ancestor, then `setForce(false)`; JGit itself also rejects non-fast-forward before sending. `REJECTED_OTHER_REASON` (e.g. branch protection) throws `GitPushException`.
- Tests: `./gradlew :engine:git:testDebugUnitTest` and `:engine:git:connectedDebugAndroidTest` (no network needed). Scenario in `src/sharedTest`.
- Still open: API 26–33, shallow clone, rebase after rejection, narrower keep rules.

## engine:github (E3)

- Classes: `GitHubApi`, `GitHubAuth`, `GitHubRepos`, `GitHubPullRequests`, `GitHubActions`. Details in the phase-3 journal E3 entry.
- Bot token permissions needed: Contents RW, Pull requests RW, Administration RW, Workflows RW, Actions R.
- Sandbox: `shroud-labs/shroud-e3-sandbox` (one-job `CI passed` workflow).

## Sync ops (P3)

- `SyncOps.kt`: `history` (published = reachable from `origin/<default>`; `undoes` parsed from JGit's "This reverts commit <sha>" without regex braces), `mergeDefaultBranch` (FF_ONLY when HEAD is an ancestor, else NO_FF + `setCommit(false)` with RECURSIVE/OURS/THEIRS), `resetTo` (only to an ancestor of HEAD).
- `RemoteOps.defaultBranchStatus` compares HEAD with `origin/<default>` from the last fetch (plain `fetch` compares with the branch's own remote branch first).
- JGit writes `MERGE_HEAD` for uncommitted merges of every strategy; `reset --hard` (discardChanges) clears it; `commitAll` commits while merging even without file changes.
- Tests: `src/sharedTest/.../SyncScenarioTest.kt` (JVM and device).
