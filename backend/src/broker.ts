// The token broker: who is asking, is the App on that repo, may they write to it, then mint.

import { appJwt, type Fetch, GITHUB_API, githubHeaders, PUBLISH_PERMISSIONS } from "./github";

export type BrokerResult =
  | { kind: "granted"; token: string; expiresAt: string }
  /** The user token is missing, expired or revoked. */
  | { kind: "signed_out" }
  /** The App isn't installed on the repo, or the installation doesn't include it. Also a repo that doesn't exist. */
  | { kind: "not_installed" }
  /** The App is installed, but the signed-in user can't write to the repo. */
  | { kind: "no_write_access" }
  /** GitHub refused or failed in a way the device can retry later. */
  | { kind: "github_unavailable"; status: number };

export interface BrokerDeps {
  fetch: Fetch;
  appId: string;
  appKey: CryptoKey;
  now: () => number;
}

const WRITE_ROLES = new Set(["admin", "maintain", "write"]);

/** GitHub names: letters, digits, `-`, `_`, `.`; owners have no `.` or `_` but repos may. */
const OWNER = /^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})$/;
const REPO = /^[A-Za-z0-9._-]{1,100}$/;

export function isValidRepo(owner: unknown, repo: unknown): owner is string {
  return typeof owner === "string" && typeof repo === "string" && OWNER.test(owner) && REPO.test(repo) &&
    repo !== "." && repo !== "..";
}

export async function mintRepoToken(
  deps: BrokerDeps,
  userToken: string,
  owner: string,
  repo: string,
): Promise<BrokerResult> {
  const { fetch } = deps;

  const user = await fetch(`${GITHUB_API}/user`, { headers: githubHeaders(userToken) });
  if (user.status === 401) return { kind: "signed_out" };
  if (!user.ok) return { kind: "github_unavailable", status: user.status };
  const login = ((await user.json()) as { login: string }).login;

  const jwt = await appJwt(deps.appId, deps.appKey, Math.floor(deps.now() / 1000));
  const path = `${encodeURIComponent(owner)}/${encodeURIComponent(repo)}`;
  const installation = await fetch(`${GITHUB_API}/repos/${path}/installation`, { headers: githubHeaders(jwt) });
  if (installation.status === 404) return { kind: "not_installed" };
  if (!installation.ok) return { kind: "github_unavailable", status: installation.status };
  const installationId = ((await installation.json()) as { id: number }).id;

  // A read-only token first, so a user without write access never gets a writable token minted.
  const probe = await createToken(deps, jwt, installationId, repo, { metadata: "read" });
  if (probe.kind !== "granted") return probe;
  const permission = await fetch(
    `${GITHUB_API}/repos/${path}/collaborators/${encodeURIComponent(login)}/permission`,
    { headers: githubHeaders(probe.token) },
  );
  await revoke(fetch, probe.token);
  // 404: the user isn't a collaborator at all.
  if (permission.status === 404) return { kind: "no_write_access" };
  if (!permission.ok) return { kind: "github_unavailable", status: permission.status };
  const role = ((await permission.json()) as { role_name?: string; permission?: string });
  if (!WRITE_ROLES.has(role.role_name ?? "") && !WRITE_ROLES.has(role.permission ?? "")) {
    return { kind: "no_write_access" };
  }

  return createToken(deps, jwt, installationId, repo, PUBLISH_PERMISSIONS);
}

async function createToken(
  deps: BrokerDeps,
  jwt: string,
  installationId: number,
  repo: string,
  permissions: Record<string, string>,
): Promise<BrokerResult> {
  const response = await deps.fetch(`${GITHUB_API}/app/installations/${installationId}/access_tokens`, {
    method: "POST",
    headers: { ...githubHeaders(jwt), "Content-Type": "application/json" },
    body: JSON.stringify({ repositories: [repo], permissions }),
  });
  // 422: the installation is "selected repositories" and this repo isn't one of them.
  if (response.status === 422 || response.status === 404) return { kind: "not_installed" };
  if (!response.ok) return { kind: "github_unavailable", status: response.status };
  const body = (await response.json()) as { token: string; expires_at: string };
  return { kind: "granted", token: body.token, expiresAt: body.expires_at };
}

async function revoke(fetch: Fetch, token: string): Promise<void> {
  try {
    await fetch(`${GITHUB_API}/installation/token`, { method: "DELETE", headers: githubHeaders(token) });
  } catch {
    // It expires within the hour anyway.
  }
}
