import { beforeAll, describe, expect, it } from "vitest";
import { handle, type Env } from "../src/index";

type Route = (init: RequestInit | undefined, url: string) => Response;

/** A fake api.github.com: routes are "METHOD path" → response; every call is recorded. */
class FakeGitHub {
  calls: { method: string; path: string; auth: string; body?: unknown }[] = [];
  routes = new Map<string, Route>();

  on(key: string, route: Route | [number, unknown]): this {
    this.routes.set(key, Array.isArray(route) ? () => jsonResponse(route[0], route[1]) : route);
    return this;
  }

  fetch = async (input: string, init?: RequestInit): Promise<Response> => {
    const url = new URL(input);
    const method = init?.method ?? "GET";
    const headers = new Headers(init?.headers);
    this.calls.push({
      method,
      path: url.pathname,
      auth: headers.get("Authorization") ?? "",
      body: init?.body ? JSON.parse(init.body as string) : undefined,
    });
    const route = this.routes.get(`${method} ${url.pathname}`);
    return route ? route(init, input) : jsonResponse(404, { message: "Not Found" });
  };
}

function jsonResponse(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
}

let env: Env;
let publicKey: CryptoKey;

beforeAll(async () => {
  const pair = (await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"],
  )) as CryptoKeyPair;
  publicKey = pair.publicKey;
  const der = new Uint8Array((await crypto.subtle.exportKey("pkcs8", pair.privateKey)) as ArrayBuffer);
  const b64 = btoa(String.fromCharCode(...der)).replace(/(.{64})/g, "$1\n");
  env = { GITHUB_APP_ID: "42", GITHUB_APP_PRIVATE_KEY: `-----BEGIN PRIVATE KEY-----\n${b64}\n-----END PRIVATE KEY-----\n` };
});

const NOW = 1_800_000_000_000;

function tokenRequest(body: unknown, auth: string | null = "Bearer user-token"): Request {
  const headers: Record<string, string> = { "Content-Type": "application/json" };
  if (auth) headers.Authorization = auth;
  return new Request("https://backend.test/v1/token", { method: "POST", headers, body: JSON.stringify(body) });
}

/** The happy path: user `alice` with write access on `alice/app`, App installation 7. */
function installedRepo(role = "write"): FakeGitHub {
  let minted = 0;
  return new FakeGitHub()
    .on("GET /user", [200, { login: "alice", id: 1 }])
    .on("GET /repos/alice/app/installation", [200, { id: 7 }])
    .on("POST /app/installations/7/access_tokens", () =>
      jsonResponse(201, { token: `ghs_${++minted}`, expires_at: "2027-01-15T09:00:00Z" }))
    .on("GET /repos/alice/app/collaborators/alice/permission", [200, { permission: role, role_name: role }])
    .on("DELETE /installation/token", () => new Response(null, { status: 204 }));
}

async function call(github: FakeGitHub, request: Request) {
  const response = await handle(request, env, github.fetch, () => NOW);
  return { status: response.status, body: (await response.json()) as Record<string, unknown> };
}

describe("POST /v1/token", () => {
  it("mints a publish token for one repo when the App is installed and the user can write", async () => {
    const github = installedRepo();
    const { status, body } = await call(github, tokenRequest({ owner: "alice", repo: "app" }));

    expect(status).toBe(200);
    expect(body).toEqual({ token: "ghs_2", expires_at: "2027-01-15T09:00:00Z" });
    const mints = github.calls.filter((c) => c.path.endsWith("/access_tokens"));
    expect(mints.map((c) => c.body)).toEqual([
      { repositories: ["app"], permissions: { metadata: "read" } },
      {
        repositories: ["app"],
        permissions: {
          contents: "write", pull_requests: "write", actions: "write", workflows: "write",
          checks: "read", statuses: "read", metadata: "read",
        },
      },
    ]);
    // The read-only probe is revoked, and the permission check used it rather than the user token.
    expect(github.calls.find((c) => c.method === "DELETE")?.auth).toBe("Bearer ghs_1");
    expect(github.calls.find((c) => c.path.endsWith("/permission"))?.auth).toBe("Bearer ghs_1");
  });

  it("signs the App JWT with the configured key and App ID", async () => {
    const github = installedRepo();
    await call(github, tokenRequest({ owner: "alice", repo: "app" }));

    const jwt = github.calls.find((c) => c.path.endsWith("/installation"))!.auth.slice("Bearer ".length);
    const [header, payload, signature] = jwt.split(".");
    const decode = (s: string) => Uint8Array.from(atob(s.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));
    const valid = await crypto.subtle.verify(
      "RSASSA-PKCS1-v1_5", publicKey, decode(signature), new TextEncoder().encode(`${header}.${payload}`),
    );
    expect(valid).toBe(true);
    expect(JSON.parse(new TextDecoder().decode(decode(payload)))).toEqual({
      iat: NOW / 1000 - 60, exp: NOW / 1000 + 540, iss: "42",
    });
  });

  it.each(["admin", "maintain"])("accepts the %s role", async (role) => {
    expect((await call(installedRepo(role), tokenRequest({ owner: "alice", repo: "app" }))).status).toBe(200);
  });

  it.each(["read", "triage"])("refuses a user with only %s access and mints no write token", async (role) => {
    const github = installedRepo(role);
    const { status, body } = await call(github, tokenRequest({ owner: "alice", repo: "app" }));

    expect(status).toBe(403);
    expect(body).toEqual({ error: "no_write_access" });
    expect(github.calls.filter((c) => c.path.endsWith("/access_tokens"))).toHaveLength(1);
  });

  it("refuses a user who isn't a collaborator", async () => {
    const github = installedRepo().on("GET /repos/alice/app/collaborators/alice/permission", [404, {}]);
    expect((await call(github, tokenRequest({ owner: "alice", repo: "app" }))).body).toEqual({ error: "no_write_access" });
  });

  it("reports a repo without the App as not installed", async () => {
    const github = installedRepo().on("GET /repos/alice/app/installation", [404, {}]);
    const { status, body } = await call(github, tokenRequest({ owner: "alice", repo: "app" }));
    expect(status).toBe(404);
    expect(body).toEqual({ error: "not_installed" });
  });

  it("reports a repo left out of a selected-repositories installation as not installed", async () => {
    const github = installedRepo().on("POST /app/installations/7/access_tokens", [422, {}]);
    expect((await call(github, tokenRequest({ owner: "alice", repo: "app" }))).body).toEqual({ error: "not_installed" });
  });

  it("asks a revoked user token to sign in again", async () => {
    const github = installedRepo().on("GET /user", [401, {}]);
    const { status, body } = await call(github, tokenRequest({ owner: "alice", repo: "app" }));
    expect(status).toBe(401);
    expect(body).toEqual({ error: "signed_out" });
    expect(github.calls).toHaveLength(1);
  });

  it("needs a bearer token before calling GitHub", async () => {
    const github = installedRepo();
    expect((await call(github, tokenRequest({ owner: "alice", repo: "app" }, null))).status).toBe(401);
    expect(github.calls).toHaveLength(0);
  });

  it.each([
    [{ owner: "alice" }],
    [{ owner: "../x", repo: "app" }],
    [{ owner: "alice", repo: "a/b" }],
    [{ owner: "alice", repo: ".." }],
    [{ owner: 1, repo: "app" }],
  ])("rejects a bad repo %j", async (body) => {
    const github = installedRepo();
    expect((await call(github, tokenRequest(body))).status).toBe(400);
    expect(github.calls).toHaveLength(0);
  });

  it("maps a GitHub outage to github_unavailable", async () => {
    const github = installedRepo().on("GET /repos/alice/app/installation", [503, {}]);
    expect((await call(github, tokenRequest({ owner: "alice", repo: "app" }))).body).toEqual({
      error: "github_unavailable", status: 503,
    });
  });

  it("maps a network failure to github_unavailable", async () => {
    const failing = new FakeGitHub();
    failing.fetch = async () => { throw new TypeError("network"); };
    expect((await call(failing, tokenRequest({ owner: "alice", repo: "app" }))).status).toBe(502);
  });

  it("only answers POST /v1/token and /health", async () => {
    const github = installedRepo();
    expect((await handle(new Request("https://backend.test/v1/token"), env, github.fetch, () => NOW)).status).toBe(405);
    expect((await handle(new Request("https://backend.test/other"), env, github.fetch, () => NOW)).status).toBe(404);
    expect((await handle(new Request("https://backend.test/health"), env, github.fetch, () => NOW)).status).toBe(200);
  });
});
