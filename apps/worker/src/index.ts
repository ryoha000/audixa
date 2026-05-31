export interface Env {
  AUDIXA_BUCKET: R2Bucket;
  DEVICE_TOKEN_SECRET?: string;
}

type DevicePlatform = "desktop" | "android";

type TokenPurpose = "device" | "asset_upload" | "asset_download";

type SignedTokenPayload = {
  purpose: TokenPurpose;
  exp: number;
  deviceId?: string;
  storageKey?: string;
  contentType?: string;
  byteLength?: number;
  sha256?: string;
};

type Manifest = {
  works?: Array<{ id: string; path: string }>;
};

type Work = {
  releases?: Array<{
    assets?: Array<{
      id: string;
      storageKey: string;
      mimeType: string;
    }>;
  }>;
};

const jsonHeaders = {
  "content-type": "application/json; charset=utf-8"
};

const manifestKey = "catalog/sync-manifest.json";
const tokenLifetimeSeconds = 60 * 60 * 24 * 90;
const signedUrlLifetimeSeconds = 60 * 10;
const sha256Pattern = /^[a-f0-9]{64}$/;
const storageKeyPattern = /^(audio|covers|booklets|cue|metadata|catalog)\//;

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    try {
      return await route(request, env);
    } catch (error) {
      const message = error instanceof Error ? error.message : "Unexpected error.";
      return errorJson("internal_error", message, 500);
    }
  }
};

async function route(request: Request, env: Env): Promise<Response> {
  const url = new URL(request.url);

  if (request.method === "GET" && url.pathname === "/health") {
    return Response.json({ ok: true }, { headers: jsonHeaders });
  }

  if (request.method === "POST" && url.pathname === "/v1/devices/register") {
    return registerDevice(request, env);
  }

  if (request.method === "PUT" && url.pathname === "/v1/assets/proxy/upload") {
    return proxyUpload(request, env);
  }

  if (request.method === "GET" && url.pathname === "/v1/assets/proxy/download") {
    return proxyDownload(request, env);
  }

  const device = await requireDevice(request, env);
  if (!device.ok) {
    return device.response;
  }

  if (request.method === "GET" && url.pathname === "/v1/library/manifest") {
    return getManifest(env);
  }

  const workMatch = url.pathname.match(/^\/v1\/works\/(work_[a-z0-9][a-z0-9_-]*)$/);
  if (request.method === "GET" && workMatch) {
    return getWork(workMatch[1], env);
  }

  if (request.method === "POST" && url.pathname === "/v1/assets/upload-url") {
    return createAssetUploadUrl(request, env, url);
  }

  const downloadMatch = url.pathname.match(/^\/v1\/assets\/(asset_[a-z0-9][a-z0-9_-]*)\/download-url$/);
  if (request.method === "GET" && downloadMatch) {
    return createAssetDownloadUrl(downloadMatch[1], env, url);
  }

  return errorJson("not_found", "Endpoint not found.", 404);
}

async function registerDevice(request: Request, env: Env): Promise<Response> {
  const body = await readJson(request);
  const deviceName = typeof body.deviceName === "string" ? body.deviceName.trim() : "";
  const platform = body.platform as DevicePlatform;
  if (!deviceName || (platform !== "desktop" && platform !== "android")) {
    return errorJson("invalid_request", "deviceName and platform are required.", 400);
  }

  const deviceId = `device_${platform}_${crypto.randomUUID().replaceAll("-", "")}`;
  const expiresAt = new Date(Date.now() + tokenLifetimeSeconds * 1000);
  const deviceToken = await signToken(
    {
      purpose: "device",
      deviceId,
      exp: Math.floor(expiresAt.getTime() / 1000)
    },
    env
  );

  await env.AUDIXA_BUCKET.put(`devices/${deviceId}.json`, JSON.stringify({
    deviceId,
    deviceName,
    platform,
    registeredAt: new Date().toISOString(),
    expiresAt: expiresAt.toISOString()
  }), {
    httpMetadata: { contentType: "application/json; charset=utf-8" }
  });

  return Response.json({ deviceId, deviceToken, expiresAt: expiresAt.toISOString() }, { headers: jsonHeaders });
}

async function getManifest(env: Env): Promise<Response> {
  const object = await env.AUDIXA_BUCKET.get(manifestKey);
  if (!object) {
    return Response.json(
      {
        schemaVersion: 1,
        libraryId: "library_personal",
        generatedAt: new Date(0).toISOString(),
        works: []
      },
      { headers: jsonHeaders }
    );
  }

  return new Response(object.body, {
    headers: {
      ...jsonHeaders,
      etag: object.httpEtag
    }
  });
}

async function getWork(workId: string, env: Env): Promise<Response> {
  const manifest = await readManifest(env);
  const entry = manifest.works?.find((work) => work.id === workId);
  const key = entry?.path ?? `catalog/works/${workId}.json`;
  const object = await env.AUDIXA_BUCKET.get(key);
  if (!object) {
    return errorJson("work_not_found", "Work not found.", 404);
  }

  return new Response(object.body, {
    headers: {
      ...jsonHeaders,
      etag: object.httpEtag
    }
  });
}

async function createAssetUploadUrl(request: Request, env: Env, url: URL): Promise<Response> {
  const body = await readJson(request);
  const storageKey = typeof body.storageKey === "string" ? body.storageKey.trim() : "";
  const contentType = typeof body.contentType === "string" ? body.contentType.trim() : "";
  const byteLength = Number(body.byteLength);
  const sha256 = typeof body.sha256 === "string" ? body.sha256.trim() : "";

  if (!storageKeyPattern.test(storageKey) || !contentType || !Number.isSafeInteger(byteLength) || byteLength < 0 || !sha256Pattern.test(sha256)) {
    return errorJson("invalid_request", "storageKey, contentType, byteLength, and sha256 are required.", 400);
  }

  const expiresAt = new Date(Date.now() + signedUrlLifetimeSeconds * 1000);
  const token = await signToken(
    {
      purpose: "asset_upload",
      exp: Math.floor(expiresAt.getTime() / 1000),
      storageKey,
      contentType,
      byteLength,
      sha256
    },
    env
  );
  const signed = new URL("/v1/assets/proxy/upload", url.origin);
  signed.searchParams.set("token", token);
  return Response.json({ url: signed.toString(), expiresAt: expiresAt.toISOString() }, { headers: jsonHeaders });
}

async function createAssetDownloadUrl(assetId: string, env: Env, url: URL): Promise<Response> {
  const asset = await findAsset(assetId, env);
  if (!asset) {
    return errorJson("asset_not_found", "Asset not found.", 404);
  }

  const expiresAt = new Date(Date.now() + signedUrlLifetimeSeconds * 1000);
  const token = await signToken(
    {
      purpose: "asset_download",
      exp: Math.floor(expiresAt.getTime() / 1000),
      storageKey: asset.storageKey,
      contentType: asset.mimeType
    },
    env
  );
  const signed = new URL("/v1/assets/proxy/download", url.origin);
  signed.searchParams.set("token", token);
  return Response.json({ url: signed.toString(), expiresAt: expiresAt.toISOString() }, { headers: jsonHeaders });
}

async function proxyUpload(request: Request, env: Env): Promise<Response> {
  const url = new URL(request.url);
  const payload = await verifyToken(url.searchParams.get("token"), env, "asset_upload");
  if (!payload.ok) {
    return payload.response;
  }

  const storageKey = payload.value.storageKey;
  if (!storageKey || !payload.value.contentType || payload.value.byteLength === undefined || !payload.value.sha256) {
    return errorJson("invalid_token", "Upload token is incomplete.", 401);
  }

  const data = await request.arrayBuffer();
  if (data.byteLength !== payload.value.byteLength) {
    return errorJson("byte_length_mismatch", "Uploaded asset length does not match the signed request.", 400);
  }

  const actualSha256 = await sha256Hex(data);
  if (actualSha256 !== payload.value.sha256) {
    return errorJson("hash_mismatch", "Uploaded asset hash does not match the signed request.", 400);
  }

  await env.AUDIXA_BUCKET.put(storageKey, data, {
    httpMetadata: { contentType: payload.value.contentType },
    customMetadata: { sha256: actualSha256 }
  });

  return Response.json({ ok: true, storageKey, sha256: actualSha256 }, { headers: jsonHeaders });
}

async function proxyDownload(request: Request, env: Env): Promise<Response> {
  const url = new URL(request.url);
  const payload = await verifyToken(url.searchParams.get("token"), env, "asset_download");
  if (!payload.ok) {
    return payload.response;
  }

  const storageKey = payload.value.storageKey;
  if (!storageKey) {
    return errorJson("invalid_token", "Download token is incomplete.", 401);
  }

  const object = await env.AUDIXA_BUCKET.get(storageKey);
  if (!object) {
    return errorJson("asset_not_found", "Asset object not found.", 404);
  }

  return new Response(object.body, {
    headers: {
      "content-type": object.httpMetadata?.contentType ?? payload.value.contentType ?? "application/octet-stream",
      etag: object.httpEtag
    }
  });
}

async function findAsset(assetId: string, env: Env): Promise<{ storageKey: string; mimeType: string } | null> {
  const manifest = await readManifest(env);
  for (const workEntry of manifest.works ?? []) {
    const object = await env.AUDIXA_BUCKET.get(workEntry.path);
    if (!object) {
      continue;
    }

    const work = await object.json<Work>();
    for (const release of work.releases ?? []) {
      const asset = release.assets?.find((candidate) => candidate.id === assetId);
      if (asset) {
        return { storageKey: asset.storageKey, mimeType: asset.mimeType };
      }
    }
  }

  return null;
}

async function readManifest(env: Env): Promise<Manifest> {
  const object = await env.AUDIXA_BUCKET.get(manifestKey);
  return object ? object.json<Manifest>() : { works: [] };
}

async function requireDevice(request: Request, env: Env): Promise<{ ok: true } | { ok: false; response: Response }> {
  const header = request.headers.get("authorization") ?? "";
  const match = header.match(/^Bearer\s+(.+)$/i);
  if (!match) {
    return { ok: false, response: errorJson("unauthorized", "Bearer token is required.", 401) };
  }

  const token = await verifyToken(match[1], env, "device");
  return token.ok ? { ok: true } : { ok: false, response: token.response };
}

async function readJson(request: Request): Promise<Record<string, unknown>> {
  try {
    const value = await request.json();
    return value && typeof value === "object" && !Array.isArray(value) ? value as Record<string, unknown> : {};
  } catch {
    return {};
  }
}

async function signToken(payload: SignedTokenPayload, env: Env): Promise<string> {
  const body = base64UrlEncode(new TextEncoder().encode(JSON.stringify(payload)));
  const signature = await hmac(body, env);
  return `${body}.${signature}`;
}

async function verifyToken(
  token: string | null,
  env: Env,
  purpose: TokenPurpose
): Promise<{ ok: true; value: SignedTokenPayload } | { ok: false; response: Response }> {
  if (!token) {
    return { ok: false, response: errorJson("unauthorized", "Signed token is required.", 401) };
  }

  const [body, signature] = token.split(".");
  if (!body || !signature || await hmac(body, env) !== signature) {
    return { ok: false, response: errorJson("invalid_token", "Signed token is invalid.", 401) };
  }

  let payload: SignedTokenPayload;
  try {
    payload = JSON.parse(new TextDecoder().decode(base64UrlDecode(body))) as SignedTokenPayload;
  } catch {
    return { ok: false, response: errorJson("invalid_token", "Signed token payload is invalid.", 401) };
  }

  if (payload.purpose !== purpose || payload.exp < Math.floor(Date.now() / 1000)) {
    return { ok: false, response: errorJson("invalid_token", "Signed token is expired or scoped incorrectly.", 401) };
  }

  return { ok: true, value: payload };
}

async function hmac(value: string, env: Env): Promise<string> {
  const keyData = new TextEncoder().encode(env.DEVICE_TOKEN_SECRET || "audixa-local-development-secret");
  const key = await crypto.subtle.importKey("raw", keyData, { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const signature = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(value));
  return base64UrlEncode(new Uint8Array(signature));
}

async function sha256Hex(data: ArrayBuffer): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", data);
  return Array.from(new Uint8Array(digest))
    .map((byte) => byte.toString(16).padStart(2, "0"))
    .join("");
}

function base64UrlEncode(bytes: Uint8Array): string {
  let binary = "";
  for (const byte of bytes) {
    binary += String.fromCharCode(byte);
  }

  return btoa(binary).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}

function base64UrlDecode(value: string): Uint8Array {
  const padded = value.replaceAll("-", "+").replaceAll("_", "/").padEnd(Math.ceil(value.length / 4) * 4, "=");
  const binary = atob(padded);
  return Uint8Array.from(binary, (char) => char.charCodeAt(0));
}

function errorJson(code: string, message: string, status: number): Response {
  return Response.json({ error: { code, message } }, { status, headers: jsonHeaders });
}
