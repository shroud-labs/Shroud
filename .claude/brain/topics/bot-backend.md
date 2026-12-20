# Bot backend (B2)

Created by B2 (2026-12-20). Decisions: `decisions.md` "B2" (2026-12-20). User-facing design: ARCHITECTURE §5.

## Pieces

| Piece | Where | Role |
|---|---|---|
| Worker | `backend/src/{index,broker,github}.ts` | `POST /v1/token`: `GET /user` (user token) → `GET /repos/{o}/{r}/installation` (App JWT) → read-only probe token → `GET …/collaborators/{login}/permission` → revoke probe → mint publish token for `[repo]` |
| Tests | `backend/test/index.test.ts` | 19 vitest cases with a fake GitHub and a generated RSA key (JWT signature checked) |
| `AppTokenBroker` | `engine:github` | Calls the Worker with `Secret.GitHubUserToken`; caches per (repo, user token) until 10 min before expiry, refusals 1 min, offline/unavailable not cached |
| `RepoCredentials` | `engine:github` | `GitHubTokenSource` + `RepoAuthorizer`: dev token (`Secret.GitHubToken`, debug dev settings) wins, else the broker. Bound in `githubModule` (moved out of `gitModule`) |
| `RepoAccess` | `feature:publish` | `RepoTokenResult` → `PublishProblem` (`NotSignedIn`, `AppNotInstalled`, `NoWriteAccess`, `Offline`, `GitHubBusy`); forces `canPush = true` because App tokens get no `permissions` on `GET /repos` |
| Identity | `CommitIdentity.ShroudApp` | `shroud-app[bot]` / `371554363+shroud-app[bot]@users.noreply.github.com` |

## Accounts and IDs (public)

- GitHub App `shroud-app` (https://github.com/apps/shroud-app), owner `shroud-labs`, App ID `6315626`, client ID `Iv23liC9YI5ULTopmRyz` (unused: sign-in stays on the OAuth App `Ov23liqMYbLr7wxUJz79`). Permissions: contents, pull requests, actions, workflows write; checks, statuses, metadata read. No webhook. Installable by any account. Installed (selected) on `shroud-labs/shroud-p1-demo` (installation `195343604`).
- Private key: `~/.config/shroud/github_app_key.pem` (PKCS#1, 0600). Never print or commit. Worker secret `GITHUB_APP_PRIVATE_KEY` holds the PKCS#8 form.
- Cloudflare: Worker `shroud-backend` at `https://shroud-backend.shroud-backend.workers.dev` (workers.dev subdomain `shroud-backend`), free plan, wrangler login on the dev Mac.

## Gotchas

- WebCrypto only imports PKCS#8; `importAppKey` rejects PKCS#1 with a clear message.
- A new workers.dev subdomain answers TLS handshake failures (curl exit 35) for a few minutes after the first deploy.
- `wrangler` 4.176 via `npx` works; `backend/node_modules` is ~344 MB, so delete it when the disk is tight (`npm ci` restores it).
- Publish only sends commits on the local default branch (accepted changes), not the session branch, so a hand-made commit on the session branch gives "no new changes".
- The auto-mode classifier blocks using the dev machine's `gh` token as a stand-in user token: verify through the app's device-flow sign-in instead.

## Verified (2026-12-20)

- Emulator, debug build, dev token removed, signed in as @koubicl: Studio change → Keep → Publish → PR shroud-labs/shroud-p1-demo#6 opened and merged by `app/shroud-app`, commit by `shroud-app[bot]`, Android + iOS + "CI passed" green, ~160 s.
- Release build (`:app:assembleRelease`) passes R8 and keeps the broker DTO serializers. The APK contains no key or token (only the public backend URL and OAuth client ID). Not installed: there's no release signing until B3, and installing would wipe the emulator's debug app data.

## Follow-ups

- B3: sign the release, install it on a device and publish once (the acceptance's "release build publishes").
- CI job in `shroud-labs/Shroud` for `backend` (`npm ci && npm test && npm run typecheck`) and deploy on tag. Not done in B2.
- Rate limiting/abuse: per-user limits or a per-install key if the endpoint gets abused (decisions B2 rejected it for now).
- Publish's "sign in" card could link straight to Settings (today it's text only).
- `AppTokenBroker.forget` isn't called on a push 401 yet; tokens refresh 10 min before expiry, so only a revoked installation hits it.
- Importing a private repo now needs sign-in + the App; read-only users can't import private repos (backend refuses `no_write_access`).
