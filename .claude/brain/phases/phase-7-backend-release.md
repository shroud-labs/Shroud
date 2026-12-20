# Phase 7: Backend + release

**Goal:** No bot credential on the device, release distribution on GitHub Releases, optional LLM proxy.

**Status:** IN PROGRESS

## Tasks
- [x] B2 Bot credential backend
- [ ] B3 Release distribution (GitHub Releases)
- [ ] B1 LLM proxy + BackendCodeAgent (optional)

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

### B2 Bot credential backend (2026-12-20)
- Done: GitHub App `shroud-app` (user created it; ID 6315626) replaces the `shroud-bot` classic PAT. Cloudflare Worker `backend/` mints 1-hour single-repo installation tokens after checking the user's GitHub sign-in, the App's installation and the user's write role. Deployed at `https://shroud-backend.shroud-backend.workers.dev`.
- Phone: `AppTokenBroker` + `RepoCredentials` (dev token wins in debug, else backend) bound in `githubModule`; `RepoAccess` maps backend refusals to `NotSignedIn` / `AppNotInstalled` / `NoWriteAccess`. Invitation accept removed (`GitHubRepos.acceptInvitation`, importer, tests). Commits as `shroud-app[bot]`. Publish/import/settings copy now says "install the Shroud app" and "sign in with GitHub", with an install link on Publish.
- Files/modules: `backend/**`, `engine/github/.../{AppTokenBroker,GitHubModule,GitHubRepos}.kt`, `engine/git/.../{GitModule,JGitRepository}.kt`, `feature/publish/**` (RepoAccess, models, screen, VM, CiApkBuilder, strings, tests), `feature/projects` importer + strings, `feature/settings` strings, ARCHITECTURE §5, `topics/{bot-backend,publish}.md`.
- Verified: `npm test` (19) + typecheck; live Worker refusal paths (401/400/405, health 200). Unit tests `:engine:github`, `:feature:publish`, `:feature:projects`; app + androidTest compile. Emulator debug build with dev token removed, signed in as @koubicl: Studio change → Publish → PR p1-demo#6 opened and merged by `app/shroud-app`, CI green. `:app:assembleRelease` passes R8 (DTO serializers kept); the APK has no key or token. **Not verified:** installing and publishing from a *release* build (no release signing until B3; installing would wipe the emulator's debug data).
- Gotchas: PKCS#1 → PKCS#8 for WebCrypto; new workers.dev subdomain fails TLS for minutes; App tokens get no `permissions` on `GET /repos` (canPush forced after a grant); Publish only sends commits on local main; macOS `sed` has no `\b` (use perl).
- Follow-ups: B3 release install + publish once; backend CI job and deploy-on-tag; rate limiting if abused; Publish sign-in card → Settings link; `koubicl/Nivali` needs the App installed (or a dev token) for its device recipe (`topics/bot-backend.md`).

## Phase summary

_Written when the phase ends. The next phase reads only this block._

- Outcome:
- What the next phase inherits:
- Open risks:
