// Shroud backend (B2). One endpoint: POST /v1/token mints a 1-hour GitHub App token for one repo.
// The device sends the user's GitHub OAuth token (identity only); the App's private key never leaves here.

import { type BrokerResult, isValidRepo, mintRepoToken } from "./broker";
import { type Fetch, importAppKey } from "./github";

export interface Env {
  GITHUB_APP_ID: string;
  GITHUB_APP_PRIVATE_KEY: string;
}

let cachedKey: { pem: string; key: Promise<CryptoKey> } | undefined;

function appKey(pem: string): Promise<CryptoKey> {
  if (cachedKey?.pem !== pem) cachedKey = { pem, key: importAppKey(pem) };
  return cachedKey.key;
}

function json(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json", "Cache-Control": "no-store" },
  });
}

export function toResponse(result: BrokerResult): Response {
  switch (result.kind) {
    case "granted":
      return json(200, { token: result.token, expires_at: result.expiresAt });
    case "signed_out":
      return json(401, { error: "signed_out" });
    case "not_installed":
      return json(404, { error: "not_installed" });
    case "no_write_access":
      return json(403, { error: "no_write_access" });
    case "github_unavailable":
      return json(502, { error: "github_unavailable", status: result.status });
  }
}

export async function handle(request: Request, env: Env, fetch: Fetch, now: () => number): Promise<Response> {
  const url = new URL(request.url);
  if (url.pathname === "/health") return json(200, { ok: true });
  if (url.pathname !== "/v1/token") return json(404, { error: "not_found" });
  if (request.method !== "POST") return json(405, { error: "method_not_allowed" });

  const auth = request.headers.get("Authorization") ?? "";
  const userToken = auth.startsWith("Bearer ") ? auth.slice(7).trim() : "";
  if (!userToken) return json(401, { error: "signed_out" });

  let body: { owner?: unknown; repo?: unknown };
  try {
    body = await request.json();
  } catch {
    return json(400, { error: "bad_request" });
  }
  if (!isValidRepo(body.owner, body.repo)) return json(400, { error: "bad_request" });

  try {
    const key = await appKey(env.GITHUB_APP_PRIVATE_KEY);
    const result = await mintRepoToken({ fetch, appId: env.GITHUB_APP_ID, appKey: key, now }, userToken, body.owner, body.repo as string);
    return toResponse(result);
  } catch (e) {
    // Never log tokens; the message is ours or a network error.
    console.error("token broker failed", e instanceof Error ? e.message : "unknown");
    return json(502, { error: "github_unavailable", status: 0 });
  }
}

export default {
  fetch(request: Request, env: Env): Promise<Response> {
    return handle(request, env, (input, init) => fetch(input, init), () => Date.now());
  },
};
