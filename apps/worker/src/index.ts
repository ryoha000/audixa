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

type ManifestWork = {
  id: string;
  path: string;
  sha256?: string;
  updatedAt?: string;
};

type Manifest = {
  schemaVersion?: number;
  libraryId?: string;
  generatedAt?: string;
  works?: ManifestWork[];
};

type Work = {
  id?: string;
  title?: string;
  originalTitle?: string | null;
  kind?: string;
  creators?: Array<{ id?: string; name?: string }>;
  tags?: string[];
  createdAt?: string;
  updatedAt?: string;
  tracks?: Array<{
    id?: string;
    index?: number;
    title?: string;
    durationMs?: number;
    audioAssetId?: string;
    spokenLanguage?: string | null;
    contentTags?: string[];
  }>;
  assets?: Array<{
    id?: string;
    kind?: string;
    storageKey?: string;
    sha256?: string;
    mimeType?: string;
    byteLength?: number;
  }>;
};

type MetadataTrackCandidate = {
  index: number;
  title: string;
  creatorName: string | null;
  durationSeconds: number | null;
};

type MetadataCoverImage = {
  imageUri: string;
  thumbnailUri: string | null;
  isFront: boolean;
  types: string[];
};

type MetadataCandidate = {
  source: string;
  sourceId: string;
  title: string;
  creatorName: string;
  kind: string;
  tags: string[];
  releaseYear: number | null;
  coverImages: MetadataCoverImage[];
  tracks: MetadataTrackCandidate[];
  score: number;
  reason: string;
};

const jsonHeaders = {
  "content-type": "application/json; charset=utf-8"
};

const manifestKey = "catalog/sync-manifest.json";
const tokenLifetimeSeconds = 60 * 60 * 24 * 90;
const signedUrlLifetimeSeconds = 60 * 10;
const sha256Pattern = /^[a-f0-9]{64}$/;
const storageKeyPattern = /^(audio|covers|booklets|cue|metadata|catalog)\//;
const workKindValues = new Set(["music", "spoken_word", "drama", "asmr", "audiobook", "sound_effect", "other"]);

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
  if (request.method === "PUT" && workMatch) {
    return putWork(workMatch[1], request, env);
  }

  if (request.method === "POST" && url.pathname === "/v1/metadata/search") {
    return searchMetadata(request);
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

async function putWork(workId: string, request: Request, env: Env): Promise<Response> {
  const body = await readJson(request) as Work;
  const validationError = validateWork(workId, body);
  if (validationError) {
    return errorJson("invalid_work", validationError, 400);
  }

  const updatedAt = new Date().toISOString();
  body.updatedAt = updatedAt;
  const path = `catalog/works/${workId}.json`;
  const serialized = JSON.stringify(body, null, 2);
  const data = new TextEncoder().encode(serialized);
  const sha256 = await sha256Hex(data);

  await env.AUDIXA_BUCKET.put(path, data, {
    httpMetadata: { contentType: "application/json; charset=utf-8" },
    customMetadata: { sha256 }
  });

  const manifest = await readManifest(env);
  const works = manifest.works ?? [];
  const existing = works.find((work) => work.id === workId);
  if (existing) {
    existing.path = path;
    existing.sha256 = sha256;
    existing.updatedAt = updatedAt;
  } else {
    works.push({ id: workId, path, sha256, updatedAt });
  }

  const nextManifest = {
    schemaVersion: manifest.schemaVersion ?? 1,
    libraryId: manifest.libraryId ?? "library_personal",
    generatedAt: updatedAt,
    works: works.sort((a, b) => a.id.localeCompare(b.id))
  };
  await env.AUDIXA_BUCKET.put(manifestKey, JSON.stringify(nextManifest, null, 2), {
    httpMetadata: { contentType: "application/json; charset=utf-8" }
  });

  return Response.json({ ok: true, workId, path, sha256, updatedAt }, { headers: jsonHeaders });
}

async function searchMetadata(request: Request): Promise<Response> {
  const body = await readJson(request);
  const keyword = typeof body.keyword === "string" ? body.keyword.trim() : "";
  if (!keyword) {
    return errorJson("invalid_request", "keyword is required.", 400);
  }

  const trackCount = Number.isSafeInteger(body.trackCount) && Number(body.trackCount) >= 0 ? Number(body.trackCount) : undefined;
  const durations = Array.isArray(body.trackDurationsSeconds)
    ? body.trackDurationsSeconds
        .map((value) => Number(value))
        .filter((value) => Number.isSafeInteger(value) && value >= 0)
    : [];

  const searches = await Promise.allSettled([
    searchMusicBrainz(keyword, trackCount, durations),
    searchBangumi(keyword, trackCount),
    searchVgmdb(keyword, trackCount)
  ]);
  const candidates = searches
    .flatMap((result) => result.status === "fulfilled" ? result.value : [])
    .map(normalizeMetadataCandidateText)
    .filter((candidate) => candidate.title.trim().length > 0)
    .filter((candidate) => matchesRequestedTrackCount(candidate, trackCount))
    .map((candidate) => ({
      ...candidate,
      tags: Array.from(new Set(candidate.tags.map((tag) => normalizeToken(tag)).filter(Boolean)))
    }))
    .sort((a, b) => b.score - a.score || a.title.localeCompare(b.title));

  const unique = new Map<string, MetadataCandidate>();
  for (const candidate of candidates) {
    const key = `${candidate.source}:${candidate.sourceId}`;
    if (!unique.has(key)) {
      unique.set(key, candidate);
    }
  }

  return Response.json({ candidates: Array.from(unique.values()).slice(0, 12) }, { headers: jsonHeaders });
}

async function searchMusicBrainz(keyword: string, trackCount: number | undefined, durations: number[]): Promise<MetadataCandidate[]> {
  const searchUrl = new URL("https://musicbrainz.org/ws/2/release/");
  searchUrl.searchParams.set("query", keyword);
  searchUrl.searchParams.set("fmt", "json");
  searchUrl.searchParams.set("limit", "8");
  const search = await fetch(searchUrl, { headers: metadataHeaders() });
  if (!search.ok) {
    return [];
  }

  const root = asRecord(await search.json());
  const releases = getArray(root, "releases").slice(0, 6);
  const candidates: MetadataCandidate[] = [];
  for (const release of releases) {
    const releaseId = getString(release, "id");
    if (!releaseId) {
      continue;
    }

    const detailUrl = new URL(`https://musicbrainz.org/ws/2/release/${encodeURIComponent(releaseId)}`);
    detailUrl.searchParams.set("inc", "recordings+artist-credits+media+release-groups+labels+genres+tags");
    detailUrl.searchParams.set("fmt", "json");
    const detail = await fetch(detailUrl, { headers: metadataHeaders() });
    const detailRoot = detail.ok ? asRecord(await detail.json()) : release;
    const title = normalizeRequired(getString(detailRoot, "title") ?? getString(release, "title"), "Untitled work");
    const creatorName = normalizeRequired(readMusicBrainzArtistCredit(detailRoot) ?? readFirstMusicBrainzLabel(detailRoot), "Unknown creator");
    const tracks = readMusicBrainzTracks(detailRoot);
    const tags = [
      "music",
      readMusicBrainzGenre(detailRoot),
      ...readStringArray(getRecord(detailRoot, "release-group"), "secondary-types")
    ].filter((tag): tag is string => typeof tag === "string" && tag.trim().length > 0);
    candidates.push({
      source: "MusicBrainz",
      sourceId: releaseId,
      title,
      creatorName,
      kind: "music",
      tags,
      releaseYear: readYear(getString(detailRoot, "date") ?? getString(release, "date")),
      coverImages: musicBrainzCoverImages(releaseId),
      tracks,
      score: scoreCandidate(title, creatorName, tracks, trackCount, durations, 500),
      reason: "MusicBrainz search candidate"
    });
  }

  return candidates;
}

async function searchBangumi(keyword: string, trackCount: number | undefined): Promise<MetadataCandidate[]> {
  const search = await fetch("https://api.bgm.tv/v0/search/subjects?limit=8", {
    method: "POST",
    headers: {
      ...metadataHeaders(),
      "content-type": "application/json; charset=utf-8"
    },
    body: JSON.stringify({ keyword, filter: { type: [3] } })
  });
  if (!search.ok) {
    return [];
  }

  const root = asRecord(await search.json());
  const subjects = getArray(root, "data").slice(0, 5);
  const candidates: MetadataCandidate[] = [];
  for (const subject of subjects) {
    const id = getNumber(subject, "id");
    if (id === undefined) {
      continue;
    }

    const detail = await fetch(`https://api.bgm.tv/v0/subjects/${id}`, { headers: metadataHeaders() });
    if (!detail.ok) {
      continue;
    }

    const detailRoot = asRecord(await detail.json());
    if (getNumber(detailRoot, "type") !== 3) {
      continue;
    }

    const title = normalizeRequired(getString(detailRoot, "name"), "Untitled work");
    const infobox = readBangumiInfobox(detailRoot);
    const creatorName = normalizeRequired(firstInfoboxValue(infobox, ["艺术家", "アーティスト", "artist"]), "Unknown creator");
    const tracks = await readBangumiTracks(id, trackCount);
    candidates.push({
      source: "Bangumi",
      sourceId: String(id),
      title: chooseBangumiTitle(title, infobox),
      creatorName,
      kind: "music",
      tags: ["music", "anime"],
      releaseYear: readYear(getString(detailRoot, "date")),
      coverImages: readBangumiCoverImages(detailRoot),
      tracks,
      score: scoreCandidate(title, creatorName, tracks, trackCount, [], 420),
      reason: "Bangumi search candidate"
    });
  }
  return candidates;
}

async function searchVgmdb(keyword: string, trackCount: number | undefined): Promise<MetadataCandidate[]> {
  const response = await fetch(`https://vgmdb.info/search/albums/${encodeURIComponent(keyword)}?format=json`, { headers: metadataHeaders() });
  if (!response.ok) {
    return [];
  }

  const root = asRecord(await response.json());
  return getArray(root, "albums").slice(0, 8).flatMap((album): MetadataCandidate[] => {
    const sourceId = getString(album, "link")?.split("/").filter(Boolean).pop();
    const titles = getRecord(album, "titles");
    const title = getString(titles, "ja") ?? getString(titles, "en") ?? getString(titles, "ja-latn") ?? getString(album, "name");
    if (!sourceId || !title) {
      return [];
    }
    const separator = title.indexOf(" / ");
    const releaseTitle = separator > 0 ? title.slice(0, separator).trim() : title.trim();
    const creatorName = separator > 0 ? title.slice(separator + 3).trim() : "Unknown creator";
    return [{
      source: "VGMdb",
      sourceId,
      title: releaseTitle,
      creatorName: normalizeRequired(creatorName, "Unknown creator"),
      kind: "music",
      tags: ["music", normalizeToken(getString(album, "type") ?? "")].filter(Boolean),
      releaseYear: readYear(getString(album, "release_date")),
      coverImages: readVgmdbCoverImages(album),
      tracks: [],
      score: scoreCandidate(releaseTitle, creatorName, [], trackCount, [], 320),
      reason: "VGMdb search candidate"
    }];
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
    const asset = work.assets?.find((candidate) => candidate.id === assetId);
    if (asset?.storageKey && asset.mimeType) {
      return { storageKey: asset.storageKey, mimeType: asset.mimeType };
    }
  }

  return null;
}

async function readManifest(env: Env): Promise<Manifest> {
  const object = await env.AUDIXA_BUCKET.get(manifestKey);
  return object ? object.json<Manifest>() : { works: [] };
}

function validateWork(workId: string, work: Work): string | null {
  if (work.id !== workId) return "Work id must match the path.";
  if (!work.title?.trim()) return "title is required.";
  if (!work.kind || !workKindValues.has(work.kind)) return "kind is invalid.";
  if (!Array.isArray(work.creators) || work.creators.length === 0) return "creators is required.";
  if (!Array.isArray(work.tracks) || work.tracks.length === 0) return "tracks is required.";
  if (!Array.isArray(work.assets)) return "assets is required.";
  if (!Array.isArray(work.tags)) return "tags is required.";
  for (const creator of work.creators) {
    if (!creator.id?.startsWith("creator_") || !creator.name?.trim()) {
      return "creator entries require id and name.";
    }
  }
  const assetIds = new Set(work.assets.map((asset) => asset.id).filter((id): id is string => typeof id === "string"));
  for (const track of work.tracks) {
    if (!track.id?.startsWith("track_") || !Number.isSafeInteger(track.index) || track.index! < 1 || !track.title?.trim() || !track.audioAssetId?.startsWith("asset_") || !Array.isArray(track.contentTags)) {
      return "track entries require id, index, title, audioAssetId, and contentTags.";
    }
    if (!assetIds.has(track.audioAssetId)) {
      return "track audioAssetId must reference an asset in the same work.";
    }
  }
  for (const asset of work.assets) {
    if (!asset.id?.startsWith("asset_") || !asset.kind || !asset.storageKey || !asset.mimeType || !Number.isSafeInteger(asset.byteLength) || asset.byteLength! < 0 || !asset.sha256 || !sha256Pattern.test(asset.sha256)) {
      return "asset entries require id, kind, storageKey, sha256, mimeType, and byteLength.";
    }
  }
  return null;
}

function metadataHeaders(): HeadersInit {
  return {
    "accept": "application/json",
    "user-agent": "Audixa/0.1 metadata-search"
  };
}

function scoreCandidate(
  title: string,
  creatorName: string,
  tracks: MetadataTrackCandidate[],
  trackCount: number | undefined,
  durations: number[],
  baseScore: number
): number {
  let score = baseScore;
  if (title && title !== "Untitled work") score += 40;
  if (creatorName && creatorName !== "Unknown creator") score += 30;
  if (trackCount !== undefined && trackCount > 0) {
    if (tracks.length === trackCount) score += 120;
    else if (tracks.length > 0) score -= Math.min(80, Math.abs(tracks.length - trackCount) * 20);
  }
  if (durations.length > 0 && tracks.length > 0) {
    for (const track of tracks) {
      const expected = durations[track.index - 1];
      if (expected === undefined || track.durationSeconds === null) continue;
      const delta = Math.abs(expected - track.durationSeconds);
      score += delta <= 2 ? 20 : delta <= 5 ? 12 : delta <= 10 ? 4 : -Math.min(30, delta);
    }
  }
  return score;
}

function matchesRequestedTrackCount(candidate: MetadataCandidate, trackCount: number | undefined): boolean {
  return trackCount === undefined || trackCount <= 0 || candidate.tracks.length === trackCount;
}

function readMusicBrainzArtistCredit(root: Record<string, unknown>): string | null {
  const credits = getArray(root, "artist-credit");
  const value = credits.map((credit) => `${getString(credit, "name") ?? ""}${getString(credit, "joinphrase") ?? ""}`).join("").trim();
  return value || null;
}

function readFirstMusicBrainzLabel(root: Record<string, unknown>): string | null {
  for (const item of getArray(root, "label-info")) {
    const label = getRecord(item, "label");
    const name = getString(label, "name");
    if (name) return name;
  }
  return null;
}

function readMusicBrainzGenre(root: Record<string, unknown>): string | null {
  for (const item of [...getArray(root, "genres"), ...getArray(root, "tags")]) {
    const name = getString(item, "name");
    if (name) return name;
  }
  return null;
}

function readMusicBrainzTracks(root: Record<string, unknown>): MetadataTrackCandidate[] {
  const tracks: MetadataTrackCandidate[] = [];
  for (const medium of getArray(root, "media")) {
    for (const track of getArray(medium, "tracks")) {
      const index = getNumber(track, "position") ?? getNumber(track, "number");
      if (index === undefined || index < 1) continue;
      const recording = getRecord(track, "recording");
      const title = getString(track, "title") ?? getString(recording, "title") ?? `Track ${String(index).padStart(2, "0")}`;
      const artist = readMusicBrainzArtistCredit(track) ?? readMusicBrainzArtistCredit(recording);
      const lengthMs = getNumber(track, "length") ?? getNumber(recording, "length");
      tracks.push({
        index,
        title,
        creatorName: artist,
        durationSeconds: lengthMs === undefined ? null : Math.max(0, Math.round(lengthMs / 1000))
      });
    }
  }
  return tracks.sort((a, b) => a.index - b.index);
}

function musicBrainzCoverImages(releaseId: string): MetadataCoverImage[] {
  const encodedReleaseId = encodeURIComponent(releaseId);
  return [{
    imageUri: `https://coverartarchive.org/release/${encodedReleaseId}/front`,
    thumbnailUri: `https://coverartarchive.org/release/${encodedReleaseId}/front-250`,
    isFront: true,
    types: ["Front"]
  }];
}

function readBangumiCoverImages(root: Record<string, unknown>): MetadataCoverImage[] {
  const images = getRecord(root, "images");
  const imageUri = httpsUri(getString(images, "large") ?? getString(images, "common") ?? getString(images, "medium"));
  if (!imageUri) return [];
  return [{
    imageUri,
    thumbnailUri: httpsUri(getString(images, "medium") ?? getString(images, "small") ?? getString(images, "grid")),
    isFront: true,
    types: ["Front"]
  }];
}

function readVgmdbCoverImages(root: Record<string, unknown>): MetadataCoverImage[] {
  const imageUri = httpsUri(getString(root, "picture_full") ?? getString(root, "picture"));
  if (!imageUri) return [];
  return [{
    imageUri,
    thumbnailUri: httpsUri(getString(root, "picture_small") ?? getString(root, "picture_thumb")),
    isFront: true,
    types: ["Front"]
  }];
}

function readBangumiInfobox(root: Record<string, unknown>): Map<string, string[]> {
  const values = new Map<string, string[]>();
  for (const item of getArray(root, "infobox")) {
    const key = getString(item, "key");
    if (!key) continue;
    const value = item.value;
    const items = Array.isArray(value)
      ? value.flatMap((entry) => typeof entry === "string" ? [entry] : getString(asRecord(entry), "v") ? [getString(asRecord(entry), "v")!] : [])
      : typeof value === "string" ? [value] : [];
    values.set(key, items.filter((entry) => entry.trim().length > 0));
  }
  return values;
}

function firstInfoboxValue(infobox: Map<string, string[]>, keys: string[]): string | null {
  for (const key of keys) {
    const value = infobox.get(key)?.find((item) => item.trim().length > 0);
    if (value) return value;
  }
  return null;
}

function chooseBangumiTitle(title: string, infobox: Map<string, string[]>): string {
  const aliases = ["别名", "別名", "alias"].flatMap((key) => infobox.get(key) ?? []);
  return aliases.find((alias) => alias.toLowerCase().includes("cd")) ?? title;
}

async function readBangumiTracks(subjectId: number, trackCount: number | undefined): Promise<MetadataTrackCandidate[]> {
  const response = await fetch(`https://api.bgm.tv/v0/episodes?subject_id=${subjectId}&limit=100`, { headers: metadataHeaders() });
  if (!response.ok) return [];
  const root = asRecord(await response.json());
  const tracks = getArray(root, "data").flatMap((item): MetadataTrackCandidate[] => {
    const index = getNumber(item, "sort") ?? getNumber(item, "ep");
    if (index === undefined || index < 1) return [];
    const duration = getNumber(item, "duration_seconds");
    return [{
      index,
      title: normalizeRequired(getString(item, "name"), `Track ${String(index).padStart(2, "0")}`),
      creatorName: null,
      durationSeconds: duration === undefined || duration <= 0 ? null : duration
    }];
  }).sort((a, b) => a.index - b.index);
  return trackCount === undefined || tracks.length === trackCount ? tracks : [];
}

function asRecord(value: unknown): Record<string, unknown> {
  return value && typeof value === "object" && !Array.isArray(value) ? value as Record<string, unknown> : {};
}

function getRecord(root: Record<string, unknown>, propertyName: string): Record<string, unknown> {
  return asRecord(root[propertyName]);
}

function getArray(root: Record<string, unknown>, propertyName: string): Record<string, unknown>[] {
  const value = root[propertyName];
  return Array.isArray(value) ? value.map(asRecord) : [];
}

function readStringArray(root: Record<string, unknown>, propertyName: string): string[] {
  const value = root[propertyName];
  return Array.isArray(value) ? value.filter((item): item is string => typeof item === "string") : [];
}

function getString(root: Record<string, unknown>, propertyName: string): string | undefined {
  const value = root[propertyName];
  return typeof value === "string" && value.trim().length > 0 ? value.trim() : undefined;
}

function getNumber(root: Record<string, unknown>, propertyName: string): number | undefined {
  const value = root[propertyName];
  if (typeof value === "number" && Number.isFinite(value)) return Math.trunc(value);
  if (typeof value === "string" && /^-?\d+$/.test(value.trim())) return Number(value);
  return undefined;
}

function normalizeRequired(value: string | undefined | null, fallback: string): string {
  return normalizeDisplayText(value) || fallback;
}

function normalizeToken(value: string): string {
  return normalizeDisplayText(value).toLowerCase().replaceAll("_", "-");
}

function normalizeMetadataCandidateText(candidate: MetadataCandidate): MetadataCandidate {
  return {
    ...candidate,
    title: normalizeRequired(candidate.title, "Untitled work"),
    creatorName: normalizeRequired(candidate.creatorName, "Unknown creator"),
    tags: candidate.tags.map(normalizeDisplayText).filter(Boolean),
    tracks: candidate.tracks.map((track) => ({
      ...track,
      title: normalizeRequired(track.title, `Track ${String(track.index).padStart(2, "0")}`),
      creatorName: track.creatorName === null ? null : normalizeDisplayText(track.creatorName) || null
    }))
  };
}

function normalizeDisplayText(value: string | undefined | null): string {
  return decodeHtmlEntities(value ?? "").replace(/\s+/g, " ").trim();
}

const htmlEntityMap: Record<string, string> = {
  amp: "&",
  apos: "'",
  gt: ">",
  lt: "<",
  nbsp: " ",
  quot: "\""
};

function decodeHtmlEntities(value: string): string {
  return value.replace(/&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z][a-zA-Z0-9]+);/g, (match, entity: string) => {
    if (entity.startsWith("#x")) {
      return decodeNumericHtmlEntity(entity.slice(2), 16) ?? match;
    }
    if (entity.startsWith("#")) {
      return decodeNumericHtmlEntity(entity.slice(1), 10) ?? match;
    }
    return htmlEntityMap[entity.toLowerCase()] ?? match;
  });
}

function decodeNumericHtmlEntity(value: string, radix: number): string | null {
  const codePoint = Number.parseInt(value, radix);
  if (!Number.isSafeInteger(codePoint) || codePoint < 0) {
    return null;
  }
  try {
    return String.fromCodePoint(codePoint);
  } catch {
    return null;
  }
}

function readYear(value: string | undefined): number | null {
  if (!value || value.length < 4) return null;
  const year = Number(value.slice(0, 4));
  return Number.isSafeInteger(year) && year > 0 ? year : null;
}

function httpsUri(value: string | undefined): string | null {
  if (!value) return null;
  try {
    const url = new URL(value);
    if (url.protocol === "http:") url.protocol = "https:";
    return url.protocol === "https:" ? url.toString() : null;
  } catch {
    return null;
  }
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

async function sha256Hex(data: BufferSource): Promise<string> {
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
