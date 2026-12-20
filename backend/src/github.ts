// GitHub App plumbing: the App JWT (RS256 via WebCrypto) and the few REST calls the token broker needs.

export const GITHUB_API = "https://api.github.com";

/** Permissions every minted token carries: exactly what publish needs (decisions 2026-12-20 B2). */
export const PUBLISH_PERMISSIONS = {
  contents: "write",
  pull_requests: "write",
  actions: "write",
  workflows: "write",
  checks: "read",
  statuses: "read",
  metadata: "read",
} as const;

export type Fetch = (input: string, init?: RequestInit) => Promise<Response>;

const encoder = new TextEncoder();

function base64Url(bytes: Uint8Array): string {
  let binary = "";
  for (const b of bytes) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

/** Imports a PKCS#8 PEM ("BEGIN PRIVATE KEY"). GitHub hands out PKCS#1; convert with `openssl pkcs8 -topk8 -nocrypt`. */
export async function importAppKey(pem: string): Promise<CryptoKey> {
  if (pem.includes("BEGIN RSA PRIVATE KEY")) {
    throw new Error("GITHUB_APP_PRIVATE_KEY is PKCS#1; convert it to PKCS#8 (see backend/README.md)");
  }
  const body = pem.replace(/-----(BEGIN|END) PRIVATE KEY-----/g, "").replace(/\s+/g, "");
  const der = Uint8Array.from(atob(body), (c) => c.charCodeAt(0));
  return crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
}

/** A 9-minute App JWT, backdated 60 s against clock drift (GitHub allows at most 10 minutes). */
export async function appJwt(appId: string, key: CryptoKey, nowSeconds: number): Promise<string> {
  const header = base64Url(encoder.encode(JSON.stringify({ alg: "RS256", typ: "JWT" })));
  const payload = base64Url(
    encoder.encode(JSON.stringify({ iat: nowSeconds - 60, exp: nowSeconds + 540, iss: appId })),
  );
  const signed = `${header}.${payload}`;
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, encoder.encode(signed));
  return `${signed}.${base64Url(new Uint8Array(signature))}`;
}

export function githubHeaders(token: string): Record<string, string> {
  return {
    Authorization: `Bearer ${token}`,
    Accept: "application/vnd.github+json",
    "X-GitHub-Api-Version": "2022-11-28",
    "User-Agent": "shroud-backend",
  };
}
