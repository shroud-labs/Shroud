# Shroud backend

Cloudflare Worker that mints **1-hour, single-repo GitHub App installation tokens** for the Shroud app, so no long-lived bot credential ships in the APK (task B2, `docs/ARCHITECTURE.md` §5).

## API

`POST /v1/token` with `Authorization: Bearer <user's GitHub OAuth token>` and body `{"owner": "...", "repo": "..."}`.

| Status | Body | Meaning |
|---|---|---|
| 200 | `{"token", "expires_at"}` | App installed on the repo and the user has write/maintain/admin |
| 401 | `{"error":"signed_out"}` | Missing, expired or revoked user token |
| 403 | `{"error":"no_write_access"}` | App installed, but the user can't write to the repo |
| 404 | `{"error":"not_installed"}` | App not installed on the repo (or the repo doesn't exist) |
| 400 | `{"error":"bad_request"}` | Malformed owner/repo |
| 502 | `{"error":"github_unavailable","status"}` | GitHub failed; retry later |

`GET /health` returns `{"ok":true}`.

## Configuration

- `GITHUB_APP_ID` (in `wrangler.toml`, public): `6315626` (`shroud-app`, owned by `shroud-labs`).
- `GITHUB_APP_PRIVATE_KEY` (Worker secret, **never committed**): the App's key in PKCS#8. GitHub hands out PKCS#1, so convert while uploading:

```bash
openssl pkcs8 -topk8 -nocrypt -in ~/.config/shroud/github_app_key.pem | npx wrangler secret put GITHUB_APP_PRIVATE_KEY
```

## Develop and deploy

```bash
cd backend
npm ci
npm test            # vitest, fake GitHub, throwaway RSA key
npm run typecheck
npx wrangler login  # once per machine
npm run deploy      # https://shroud-backend.shroud-backend.workers.dev
```
