export interface Env {
  AUDIXA_DB: D1Database;
  DEVICE_TOKEN_SECRET?: string;
}

type DevicePlatform = "desktop" | "android";
type TokenPurpose = "device";
type SyncOperation = "upsert" | "delete";

type SignedTokenPayload = {
  purpose: TokenPurpose;
  exp: number;
  deviceId: string;
  accountId?: string;
};

type DeviceContext = {
  deviceId: string;
  accountId: string;
};

type GoogleAccountInfo = {
  sub: string;
  email: string | null;
  name: string | null;
};

type Creator = {
  id: string;
  name: string;
  sortName?: string | null;
};

type Track = {
  id: string;
  workId?: string;
  discNumber: number;
  trackNumber: number;
  title: string;
  durationMs: number;
  audioAssetId: string;
  updatedAt?: string;
};

type Asset = {
  id: string;
  workId?: string;
  trackId?: string | null;
  kind: "audio" | "cover_image";
  driveFileId: string;
  fileName?: string | null;
  byteLength?: number | null;
  updatedAt?: string;
};

type Work = {
  id: string;
  title: string;
  originalTitle?: string | null;
  kind: string;
  sourceKind?: string | null;
  releaseYear?: number | null;
  importedAt?: string | null;
  updatedAt?: string;
  creators: Creator[];
  tracks: Track[];
  assets: Asset[];
  tags: string[];
};

type SyncChangeRow = {
  seq: number;
  entity_type: string;
  entity_id: string;
  operation: SyncOperation;
  changed_at: string;
  device_id: string | null;
};

const jsonHeaders = {
  "content-type": "application/json; charset=utf-8"
};

const tokenLifetimeSeconds = 60 * 60 * 24 * 90;
const selectByIdsChunkSize = 90;
const workKindValues = new Set(["music", "spoken_word", "drama", "asmr", "audiobook", "sound_effect", "other"]);
const sourceKindValues = new Set(["cd", "local_files", "dlsite", "dmm", "other"]);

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

  if (request.method === "POST" && url.pathname === "/v1/metadata/search") {
    return searchMetadata(request);
  }

  const device = await requireDevice(request, env);
  if (!device.ok) {
    return device.response;
  }

  if (request.method === "GET" && url.pathname === "/v1/sync/changes") {
    return getSyncChanges(url, env, device.value);
  }

  const workMatch = url.pathname.match(/^\/v1\/works\/(work_[a-z0-9][a-z0-9_-]*)$/);
  if (request.method === "GET" && workMatch) {
    return getWork(workMatch[1], env, device.value);
  }
  if (request.method === "PUT" && workMatch) {
    return putWork(workMatch[1], request, env, device.value);
  }
  if (request.method === "DELETE" && workMatch) {
    return deleteWork(workMatch[1], env, device.value);
  }

  return errorJson("not_found", "Endpoint not found.", 404);
}

async function registerDevice(request: Request, env: Env): Promise<Response> {
  const body = await readJson(request);
  const deviceName = typeof body.deviceName === "string" ? body.deviceName.trim() : "";
  const platform = body.platform as DevicePlatform;
  const googleAccessToken = typeof body.googleAccessToken === "string" ? body.googleAccessToken.trim() : "";
  if (!deviceName || (platform !== "desktop" && platform !== "android") || !googleAccessToken) {
    return errorJson("invalid_request", "deviceName, platform, and googleAccessToken are required.", 400);
  }

  const account = await readGoogleAccountInfo(googleAccessToken);
  if (!account) {
    return errorJson("invalid_google_token", "Google account token is invalid or missing OpenID userinfo.", 401);
  }

  const deviceId = `device_${platform}_${crypto.randomUUID().replaceAll("-", "")}`;
  const expiresAt = new Date(Date.now() + tokenLifetimeSeconds * 1000);
  const deviceToken = await signToken(
    {
      purpose: "device",
      accountId: account.sub,
      deviceId,
      exp: Math.floor(expiresAt.getTime() / 1000)
    },
    env
  );
  const tokenHash = await sha256Hex(new TextEncoder().encode(deviceToken));
  const now = new Date().toISOString();

  await env.AUDIXA_DB.batch([
    env.AUDIXA_DB.prepare(
      `INSERT INTO accounts (id, email, display_name, created_at, last_seen_at)
       VALUES (?, ?, ?, ?, ?)
       ON CONFLICT(id) DO UPDATE SET
         email = excluded.email,
         display_name = excluded.display_name,
         last_seen_at = excluded.last_seen_at`
    ).bind(account.sub, account.email, account.name, now, now),
    env.AUDIXA_DB.prepare(
      `INSERT INTO devices (id, account_id, platform, name, token_hash, registered_at, last_seen_at)
       VALUES (?, ?, ?, ?, ?, ?, ?)`
    ).bind(deviceId, account.sub, platform, deviceName, tokenHash, now, now)
  ]);

  return Response.json({ deviceId, deviceToken, accountId: account.sub, expiresAt: expiresAt.toISOString() }, { headers: jsonHeaders });
}

async function getSyncChanges(url: URL, env: Env, device: DeviceContext): Promise<Response> {
  const since = Number(url.searchParams.get("since") ?? "0");
  if (!Number.isSafeInteger(since) || since < 0) {
    return errorJson("invalid_request", "since must be a non-negative integer.", 400);
  }

  const changes = await env.AUDIXA_DB.prepare(
    `SELECT seq, entity_type, entity_id, operation, changed_at, device_id
     FROM sync_changes
     WHERE account_id = ? AND seq > ?
     ORDER BY seq ASC
     LIMIT 1000`
  ).bind(device.accountId, since).all<SyncChangeRow>();

  const rows = changes.results ?? [];
  const latestSeq = rows.length === 0 ? await getLatestSeq(env, device.accountId) : rows[rows.length - 1].seq;
  const ids = collectUpsertIds(rows);
  const entities = {
    works: await selectByIds(env, device.accountId, "works", "id", ids.works),
    tracks: await selectByIds(env, device.accountId, "tracks", "id", ids.tracks),
    creators: await selectByIds(env, device.accountId, "creators", "id", ids.creators),
    workCreators: await selectWorkCreators(env, device.accountId, ids.workCreators),
    tags: await selectByIds(env, device.accountId, "tags", "id", ids.tags),
    workTags: await selectWorkTags(env, device.accountId, ids.workTags),
    assets: await selectByIds(env, device.accountId, "assets", "id", ids.assets)
  };

  return Response.json({
    latestSeq,
    changes: rows.map(toSyncChange),
    entities
  }, { headers: jsonHeaders });
}

async function getWork(workId: string, env: Env, device: DeviceContext): Promise<Response> {
  const row = await env.AUDIXA_DB.prepare("SELECT * FROM works WHERE account_id = ? AND id = ?").bind(device.accountId, workId).first<Record<string, unknown>>();
  if (!row) {
    return errorJson("work_not_found", "Work not found.", 404);
  }

  const creators = await env.AUDIXA_DB.prepare(
    `SELECT creators.*
     FROM creators
     INNER JOIN work_creators ON work_creators.account_id = creators.account_id AND work_creators.creator_id = creators.id
     WHERE work_creators.account_id = ? AND work_creators.work_id = ?
     ORDER BY work_creators.display_order, creators.name COLLATE NOCASE`
  ).bind(device.accountId, workId).all();
  const tracks = await env.AUDIXA_DB.prepare(
    "SELECT * FROM tracks WHERE account_id = ? AND work_id = ? ORDER BY disc_number, track_number, id"
  ).bind(device.accountId, workId).all();
  const assets = await env.AUDIXA_DB.prepare(
    "SELECT * FROM assets WHERE account_id = ? AND work_id = ? ORDER BY kind, id"
  ).bind(device.accountId, workId).all();
  const tags = await env.AUDIXA_DB.prepare(
    `SELECT tags.*
     FROM tags
     INNER JOIN work_tags ON work_tags.account_id = tags.account_id AND work_tags.tag_id = tags.id
     WHERE work_tags.account_id = ? AND work_tags.work_id = ?
     ORDER BY tags.name COLLATE NOCASE`
  ).bind(device.accountId, workId).all();

  const work = toCamel(row);
  return Response.json({
    work: {
      id: work.id,
      title: work.title,
      originalTitle: work.originalTitle ?? null,
      kind: work.kind,
      sourceKind: work.sourceKind ?? "other",
      releaseYear: work.releaseYear ?? null,
      importedAt: work.importedAt,
      updatedAt: work.updatedAt,
      creators: (creators.results ?? []).map(toWorkCreator),
      tracks: (tracks.results ?? []).map(toWorkTrack),
      assets: (assets.results ?? []).map(toWorkAsset),
      tags: (tags.results ?? []).map((tag) => String((tag as Record<string, unknown>).name))
    }
  }, { headers: jsonHeaders });
}

function toWorkCreator(row: Record<string, unknown>): Creator {
  const creator = toCamel(row);
  return {
    id: String(creator.id ?? ""),
    name: String(creator.name ?? ""),
    sortName: typeof creator.sortName === "string" ? creator.sortName : null
  };
}

function toWorkTrack(row: Record<string, unknown>): Track {
  const track = toCamel(row);
  return {
    id: String(track.id ?? ""),
    discNumber: toInteger(track.discNumber, 1),
    trackNumber: toInteger(track.trackNumber, 1),
    title: String(track.title ?? ""),
    durationMs: toInteger(track.durationMs, 0),
    audioAssetId: String(track.audioAssetId ?? "")
  };
}

function toWorkAsset(row: Record<string, unknown>): Asset {
  const asset = toCamel(row);
  const kind = asset.kind === "cover_image" ? "cover_image" : "audio";
  return {
    id: String(asset.id ?? ""),
    kind,
    trackId: typeof asset.trackId === "string" && asset.trackId.length > 0 ? asset.trackId : null,
    driveFileId: String(asset.driveFileId ?? ""),
    fileName: typeof asset.fileName === "string" ? asset.fileName : null,
    byteLength: asset.byteLength === null ? null : toInteger(asset.byteLength, 0)
  };
}

async function putWork(workId: string, request: Request, env: Env, device: DeviceContext): Promise<Response> {
  const body = await readJson(request) as unknown as Work;
  const validationError = validateWork(workId, body);
  if (validationError) {
    return errorJson("invalid_work", validationError, 400);
  }

  const existing = await readExistingWorkGraph(device.accountId, workId, env);
  const now = new Date().toISOString();
  const importedAt = normalizeDateTime(body.importedAt) ?? now;
  const updatedAt = now;
  const sourceKind = sourceKindValues.has(body.sourceKind ?? "") ? body.sourceKind! : "other";

  const normalizedTags = Array.from(new Set(body.tags.map((tag) => tag.trim()).filter(Boolean)));
  const tagRows = normalizedTags.map((name) => ({ id: `tag_${normalizeId(name)}`, name }));
  const nextTrackIds = new Set(body.tracks.map((track) => track.id));
  const nextAssetIds = new Set(body.assets.map((asset) => asset.id));
  const nextCreatorIds = new Set(body.creators.map((creator) => creator.id));
  const nextWorkCreatorIds = new Set(body.creators.map((creator) => compositeId(workId, creator.id)));
  const nextTagIds = new Set(tagRows.map((tag) => tag.id));
  const nextWorkTagIds = new Set(tagRows.map((tag) => compositeId(workId, tag.id)));

  const statements: D1PreparedStatement[] = [
    env.AUDIXA_DB.prepare(
      `INSERT INTO works (account_id, id, title, original_title, kind, source_kind, release_year, imported_at, updated_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
       ON CONFLICT(account_id, id) DO UPDATE SET
         title = excluded.title,
         original_title = excluded.original_title,
         kind = excluded.kind,
         source_kind = excluded.source_kind,
         release_year = excluded.release_year,
         imported_at = excluded.imported_at,
         updated_at = excluded.updated_at`
    ).bind(device.accountId, workId, body.title.trim(), body.originalTitle ?? null, body.kind, sourceKind, body.releaseYear ?? null, importedAt, updatedAt),
    changeStatement(env, device.accountId, "work", workId, "upsert", device.deviceId, updatedAt)
  ];

  for (const creator of body.creators) {
    statements.push(
      env.AUDIXA_DB.prepare(
        `INSERT INTO creators (account_id, id, name, sort_name, updated_at)
         VALUES (?, ?, ?, ?, ?)
         ON CONFLICT(account_id, id) DO UPDATE SET
           name = excluded.name,
           sort_name = excluded.sort_name,
           updated_at = excluded.updated_at`
      ).bind(device.accountId, creator.id, creator.name.trim(), creator.sortName ?? creator.name.trim(), updatedAt),
      changeStatement(env, device.accountId, "creator", creator.id, "upsert", device.deviceId, updatedAt)
    );
  }

  body.creators.forEach((creator, index) => {
    const entityId = compositeId(workId, creator.id);
    statements.push(
      env.AUDIXA_DB.prepare(
        `INSERT INTO work_creators (account_id, work_id, creator_id, display_order)
         VALUES (?, ?, ?, ?)
         ON CONFLICT(account_id, work_id, creator_id) DO UPDATE SET display_order = excluded.display_order`
      ).bind(device.accountId, workId, creator.id, index),
      changeStatement(env, device.accountId, "work_creator", entityId, "upsert", device.deviceId, updatedAt)
    );
  });

  for (const track of body.tracks) {
    statements.push(
      env.AUDIXA_DB.prepare(
        `INSERT INTO tracks (account_id, id, work_id, disc_number, track_number, title, duration_ms, audio_asset_id, updated_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
         ON CONFLICT(account_id, id) DO UPDATE SET
           work_id = excluded.work_id,
           disc_number = excluded.disc_number,
           track_number = excluded.track_number,
           title = excluded.title,
           duration_ms = excluded.duration_ms,
           audio_asset_id = excluded.audio_asset_id,
           updated_at = excluded.updated_at`
      ).bind(device.accountId, track.id, workId, track.discNumber, track.trackNumber, track.title.trim(), track.durationMs, track.audioAssetId, updatedAt),
      changeStatement(env, device.accountId, "track", track.id, "upsert", device.deviceId, updatedAt)
    );
  }

  for (const asset of body.assets) {
    statements.push(
      env.AUDIXA_DB.prepare(
        `INSERT INTO assets (account_id, id, work_id, track_id, kind, drive_file_id, file_name, byte_length, updated_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
         ON CONFLICT(account_id, id) DO UPDATE SET
           work_id = excluded.work_id,
           track_id = excluded.track_id,
           kind = excluded.kind,
           drive_file_id = excluded.drive_file_id,
           file_name = excluded.file_name,
           byte_length = excluded.byte_length,
           updated_at = excluded.updated_at`
      ).bind(device.accountId, asset.id, workId, asset.trackId ?? null, asset.kind, asset.driveFileId, asset.fileName ?? null, asset.byteLength ?? null, updatedAt),
      changeStatement(env, device.accountId, "asset", asset.id, "upsert", device.deviceId, updatedAt)
    );
  }

  for (const tag of tagRows) {
    statements.push(
      env.AUDIXA_DB.prepare(
        `INSERT INTO tags (account_id, id, name)
         VALUES (?, ?, ?)
         ON CONFLICT(account_id, id) DO UPDATE SET name = excluded.name`
      ).bind(device.accountId, tag.id, tag.name),
      changeStatement(env, device.accountId, "tag", tag.id, "upsert", device.deviceId, updatedAt),
      env.AUDIXA_DB.prepare(
        `INSERT INTO work_tags (account_id, work_id, tag_id)
         VALUES (?, ?, ?)
         ON CONFLICT(account_id, work_id, tag_id) DO NOTHING`
      ).bind(device.accountId, workId, tag.id),
      changeStatement(env, device.accountId, "work_tag", compositeId(workId, tag.id), "upsert", device.deviceId, updatedAt)
    );
  }

  addDeleteStatements(statements, env, device.accountId, "tracks", "track", "id", existing.trackIds, nextTrackIds, device.deviceId, updatedAt);
  addDeleteStatements(statements, env, device.accountId, "assets", "asset", "id", existing.assetIds, nextAssetIds, device.deviceId, updatedAt);
  addDeleteStatements(statements, env, device.accountId, "work_creators", "work_creator", "creator_id", existing.workCreatorIds, nextWorkCreatorIds, device.deviceId, updatedAt, workId);
  addDeleteStatements(statements, env, device.accountId, "work_tags", "work_tag", "tag_id", existing.workTagIds, nextWorkTagIds, device.deviceId, updatedAt, workId);

  await env.AUDIXA_DB.batch(statements);
  return Response.json({ ok: true, workId, updatedAt }, { headers: jsonHeaders });
}

async function deleteWork(workId: string, env: Env, device: DeviceContext): Promise<Response> {
  const existing = await readExistingWorkGraph(device.accountId, workId, env);
  const now = new Date().toISOString();
  const statements: D1PreparedStatement[] = [];

  for (const entityId of existing.trackIds) {
    statements.push(changeStatement(env, device.accountId, "track", entityId, "delete", device.deviceId, now));
  }
  for (const entityId of existing.assetIds) {
    statements.push(changeStatement(env, device.accountId, "asset", entityId, "delete", device.deviceId, now));
  }
  for (const entityId of existing.workCreatorIds) {
    statements.push(changeStatement(env, device.accountId, "work_creator", entityId, "delete", device.deviceId, now));
  }
  for (const entityId of existing.workTagIds) {
    statements.push(changeStatement(env, device.accountId, "work_tag", entityId, "delete", device.deviceId, now));
  }

  statements.push(
    env.AUDIXA_DB.prepare("DELETE FROM work_tags WHERE account_id = ? AND work_id = ?").bind(device.accountId, workId),
    env.AUDIXA_DB.prepare("DELETE FROM work_creators WHERE account_id = ? AND work_id = ?").bind(device.accountId, workId),
    env.AUDIXA_DB.prepare("DELETE FROM assets WHERE account_id = ? AND work_id = ?").bind(device.accountId, workId),
    env.AUDIXA_DB.prepare("DELETE FROM tracks WHERE account_id = ? AND work_id = ?").bind(device.accountId, workId),
    env.AUDIXA_DB.prepare("DELETE FROM works WHERE account_id = ? AND id = ?").bind(device.accountId, workId),
    changeStatement(env, device.accountId, "work", workId, "delete", device.deviceId, now)
  );

  await env.AUDIXA_DB.batch(statements);
  return Response.json({ ok: true, workId, deletedAt: now }, { headers: jsonHeaders });
}

async function readExistingWorkGraph(accountId: string, workId: string, env: Env): Promise<{
  trackIds: Set<string>;
  assetIds: Set<string>;
  workCreatorIds: Set<string>;
  workTagIds: Set<string>;
}> {
  const [tracks, assets, creators, tags] = await Promise.all([
    env.AUDIXA_DB.prepare("SELECT id FROM tracks WHERE account_id = ? AND work_id = ?").bind(accountId, workId).all<{ id: string }>(),
    env.AUDIXA_DB.prepare("SELECT id FROM assets WHERE account_id = ? AND work_id = ?").bind(accountId, workId).all<{ id: string }>(),
    env.AUDIXA_DB.prepare("SELECT creator_id FROM work_creators WHERE account_id = ? AND work_id = ?").bind(accountId, workId).all<{ creator_id: string }>(),
    env.AUDIXA_DB.prepare("SELECT tag_id FROM work_tags WHERE account_id = ? AND work_id = ?").bind(accountId, workId).all<{ tag_id: string }>()
  ]);
  return {
    trackIds: new Set((tracks.results ?? []).map((row) => row.id)),
    assetIds: new Set((assets.results ?? []).map((row) => row.id)),
    workCreatorIds: new Set((creators.results ?? []).map((row) => compositeId(workId, row.creator_id))),
    workTagIds: new Set((tags.results ?? []).map((row) => compositeId(workId, row.tag_id)))
  };
}

function addDeleteStatements(
  statements: D1PreparedStatement[],
  env: Env,
  accountId: string,
  tableName: "tracks" | "assets" | "work_creators" | "work_tags",
  entityType: string,
  columnName: "id" | "creator_id" | "tag_id",
  existingIds: Set<string>,
  nextIds: Set<string>,
  deviceId: string,
  now: string,
  workId?: string
) {
  for (const entityId of existingIds) {
    if (nextIds.has(entityId)) continue;
    const rawId = entityId.includes(":") ? entityId.split(":")[1] : entityId;
    const where = workId ? `account_id = ? AND work_id = ? AND ${columnName} = ?` : `account_id = ? AND ${columnName} = ?`;
    const bindValues = workId ? [accountId, workId, rawId] : [accountId, rawId];
    statements.push(
      env.AUDIXA_DB.prepare(`DELETE FROM ${tableName} WHERE ${where}`).bind(...bindValues),
      changeStatement(env, accountId, entityType, entityId, "delete", deviceId, now)
    );
  }
}

function changeStatement(env: Env, accountId: string, entityType: string, entityId: string, operation: SyncOperation, deviceId: string | null, changedAt: string): D1PreparedStatement {
  return env.AUDIXA_DB.prepare(
    `INSERT INTO sync_changes (account_id, entity_type, entity_id, operation, changed_at, device_id)
     VALUES (?, ?, ?, ?, ?, ?)`
  ).bind(accountId, entityType, entityId, operation, changedAt, deviceId);
}

function collectUpsertIds(changes: SyncChangeRow[]) {
  const ids = {
    works: new Set<string>(),
    tracks: new Set<string>(),
    creators: new Set<string>(),
    workCreators: new Set<string>(),
    tags: new Set<string>(),
    workTags: new Set<string>(),
    assets: new Set<string>()
  };
  for (const change of changes) {
    if (change.operation !== "upsert") continue;
    switch (change.entity_type) {
      case "work": ids.works.add(change.entity_id); break;
      case "track": ids.tracks.add(change.entity_id); break;
      case "creator": ids.creators.add(change.entity_id); break;
      case "work_creator": ids.workCreators.add(change.entity_id); break;
      case "tag": ids.tags.add(change.entity_id); break;
      case "work_tag": ids.workTags.add(change.entity_id); break;
      case "asset": ids.assets.add(change.entity_id); break;
    }
  }
  return ids;
}

async function selectByIds(env: Env, accountId: string, tableName: string, columnName: string, ids: Set<string>): Promise<Record<string, unknown>[]> {
  if (ids.size === 0) return [];
  const values = Array.from(ids);
  const rows: Record<string, unknown>[] = [];
  for (let index = 0; index < values.length; index += selectByIdsChunkSize) {
    const chunk = values.slice(index, index + selectByIdsChunkSize);
    const placeholders = chunk.map(() => "?").join(", ");
    const result = await env.AUDIXA_DB.prepare(`SELECT * FROM ${tableName} WHERE account_id = ? AND ${columnName} IN (${placeholders})`).bind(accountId, ...chunk).all();
    rows.push(...(result.results ?? []).map(toPublicRow));
  }
  return rows;
}

async function selectWorkCreators(env: Env, accountId: string, ids: Set<string>): Promise<Record<string, unknown>[]> {
  const rows: Record<string, unknown>[] = [];
  for (const id of ids) {
    const [workId, creatorId] = id.split(":");
    const row = await env.AUDIXA_DB.prepare("SELECT * FROM work_creators WHERE account_id = ? AND work_id = ? AND creator_id = ?").bind(accountId, workId, creatorId).first();
    if (row) rows.push(toPublicRow(row));
  }
  return rows;
}

async function selectWorkTags(env: Env, accountId: string, ids: Set<string>): Promise<Record<string, unknown>[]> {
  const rows: Record<string, unknown>[] = [];
  for (const id of ids) {
    const [workId, tagId] = id.split(":");
    const row = await env.AUDIXA_DB.prepare("SELECT * FROM work_tags WHERE account_id = ? AND work_id = ? AND tag_id = ?").bind(accountId, workId, tagId).first();
    if (row) rows.push(toPublicRow(row));
  }
  return rows;
}

async function getLatestSeq(env: Env, accountId: string): Promise<number> {
  const row = await env.AUDIXA_DB.prepare("SELECT COALESCE(MAX(seq), 0) AS seq FROM sync_changes WHERE account_id = ?").bind(accountId).first<{ seq: number }>();
  return Number(row?.seq ?? 0);
}

function toSyncChange(row: SyncChangeRow) {
  return {
    seq: row.seq,
    entityType: row.entity_type,
    entityId: row.entity_id,
    operation: row.operation,
    changedAt: row.changed_at,
    deviceId: row.device_id
  };
}

function validateWork(workId: string, work: Work): string | null {
  if (!work || typeof work !== "object") return "Work body is required.";
  if (work.id !== workId) return "Work id must match the path.";
  if (!work.title?.trim()) return "title is required.";
  if (!work.kind || !workKindValues.has(work.kind)) return "kind is invalid.";
  if (work.sourceKind !== undefined && work.sourceKind !== null && !sourceKindValues.has(work.sourceKind)) return "sourceKind is invalid.";
  if (work.releaseYear !== undefined && work.releaseYear !== null && (!Number.isSafeInteger(work.releaseYear) || work.releaseYear < 1)) return "releaseYear is invalid.";
  if (!Array.isArray(work.creators) || work.creators.length === 0) return "creators is required.";
  if (!Array.isArray(work.tracks) || work.tracks.length === 0) return "tracks is required.";
  if (!Array.isArray(work.assets)) return "assets is required.";
  if (!Array.isArray(work.tags)) return "tags is required.";

  for (const creator of work.creators) {
    if (!creator.id?.startsWith("creator_") || !creator.name?.trim()) return "creator entries require id and name.";
  }
  const assetIds = new Set(work.assets.map((asset) => asset.id));
  if (assetIds.size !== work.assets.length) return "asset ids must be unique.";
  const trackIds = new Set(work.tracks.map((track) => track.id));
  if (trackIds.size !== work.tracks.length) return "track ids must be unique.";
  const creatorIds = new Set(work.creators.map((creator) => creator.id));
  if (creatorIds.size !== work.creators.length) return "creator ids must be unique.";
  const assetsById = new Map(work.assets.map((asset) => [asset.id, asset]));
  for (const track of work.tracks) {
    if (!track.id?.startsWith("track_") || !Number.isSafeInteger(track.discNumber) || track.discNumber < 1 || !Number.isSafeInteger(track.trackNumber) || track.trackNumber < 1 || !track.title?.trim() || !track.audioAssetId?.startsWith("asset_")) {
      return "track entries require id, discNumber, trackNumber, title, and audioAssetId.";
    }
    const audioAsset = assetsById.get(track.audioAssetId);
    if (!audioAsset) return "track audioAssetId must reference an asset in the same work.";
    if (audioAsset.kind !== "audio") return "track audioAssetId must reference an audio asset.";
    if (audioAsset.trackId !== undefined && audioAsset.trackId !== null && audioAsset.trackId !== track.id) {
      return "track audioAssetId must reference an audio asset for the same track.";
    }
  }
  for (const asset of work.assets) {
    if (!asset.id?.startsWith("asset_") || (asset.kind !== "audio" && asset.kind !== "cover_image") || !asset.driveFileId?.trim()) {
      return "asset entries require id, kind, and driveFileId.";
    }
    if (asset.trackId && !trackIds.has(asset.trackId)) {
      return "asset trackId must reference a track in the same work.";
    }
    if (asset.kind === "cover_image" && asset.trackId) {
      return "cover_image assets must not reference a track.";
    }
  }
  return null;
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
    if (!unique.has(key)) unique.set(key, candidate);
  }

  return Response.json({ candidates: Array.from(unique.values()).slice(0, 12) }, { headers: jsonHeaders });
}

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

async function searchMusicBrainz(keyword: string, trackCount: number | undefined, durations: number[]): Promise<MetadataCandidate[]> {
  const searchUrl = new URL("https://musicbrainz.org/ws/2/release/");
  searchUrl.searchParams.set("query", keyword);
  searchUrl.searchParams.set("fmt", "json");
  searchUrl.searchParams.set("limit", "8");
  const search = await fetch(searchUrl, { headers: metadataHeaders() });
  if (!search.ok) return [];

  const root = asRecord(await search.json());
  const releases = getArray(root, "releases").slice(0, 6);
  const candidates: MetadataCandidate[] = [];
  for (const release of releases) {
    const releaseId = getString(release, "id");
    if (!releaseId) continue;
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
    headers: { ...metadataHeaders(), "content-type": "application/json; charset=utf-8" },
    body: JSON.stringify({ keyword, filter: { type: [3] } })
  });
  if (!search.ok) return [];
  const root = asRecord(await search.json());
  const subjects = getArray(root, "data").slice(0, 5);
  const candidates: MetadataCandidate[] = [];
  for (const subject of subjects) {
    const id = getNumber(subject, "id");
    if (id === undefined) continue;
    const detail = await fetch(`https://api.bgm.tv/v0/subjects/${id}`, { headers: metadataHeaders() });
    if (!detail.ok) continue;
    const detailRoot = asRecord(await detail.json());
    if (getNumber(detailRoot, "type") !== 3) continue;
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
  if (!response.ok) return [];
  const root = asRecord(await response.json());
  return getArray(root, "albums").slice(0, 8).flatMap((album): MetadataCandidate[] => {
    const sourceId = getString(album, "link")?.split("/").filter(Boolean).pop();
    const titles = getRecord(album, "titles");
    const title = getString(titles, "ja") ?? getString(titles, "en") ?? getString(titles, "ja-latn") ?? getString(album, "name");
    if (!sourceId || !title) return [];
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

function metadataHeaders(): HeadersInit {
  return { "accept": "application/json", "user-agent": "Audixa/0.1 metadata-search" };
}

function scoreCandidate(title: string, creatorName: string, tracks: MetadataTrackCandidate[], trackCount: number | undefined, durations: number[], baseScore: number): number {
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
      tracks.push({ index, title, creatorName: artist, durationSeconds: lengthMs === undefined ? null : Math.max(0, Math.round(lengthMs / 1000)) });
    }
  }
  return tracks.sort((a, b) => a.index - b.index);
}

function musicBrainzCoverImages(releaseId: string): MetadataCoverImage[] {
  const encodedReleaseId = encodeURIComponent(releaseId);
  return [{ imageUri: `https://coverartarchive.org/release/${encodedReleaseId}/front`, thumbnailUri: `https://coverartarchive.org/release/${encodedReleaseId}/front-250`, isFront: true, types: ["Front"] }];
}

function readBangumiCoverImages(root: Record<string, unknown>): MetadataCoverImage[] {
  const images = getRecord(root, "images");
  const imageUri = httpsUri(getString(images, "large") ?? getString(images, "common") ?? getString(images, "medium"));
  if (!imageUri) return [];
  return [{ imageUri, thumbnailUri: httpsUri(getString(images, "medium") ?? getString(images, "small") ?? getString(images, "grid")), isFront: true, types: ["Front"] }];
}

function readVgmdbCoverImages(root: Record<string, unknown>): MetadataCoverImage[] {
  const imageUri = httpsUri(getString(root, "picture_full") ?? getString(root, "picture"));
  if (!imageUri) return [];
  return [{ imageUri, thumbnailUri: httpsUri(getString(root, "picture_small") ?? getString(root, "picture_thumb")), isFront: true, types: ["Front"] }];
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
    return [{ index, title: normalizeRequired(getString(item, "name"), `Track ${String(index).padStart(2, "0")}`), creatorName: null, durationSeconds: duration === undefined || duration <= 0 ? null : duration }];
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

function toInteger(value: unknown, fallback: number): number {
  if (typeof value === "number" && Number.isFinite(value)) return Math.trunc(value);
  if (typeof value === "string" && /^-?\d+$/.test(value.trim())) return Number(value);
  return fallback;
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

const htmlEntityMap: Record<string, string> = { amp: "&", apos: "'", gt: ">", lt: "<", nbsp: " ", quot: "\"" };

function decodeHtmlEntities(value: string): string {
  return value.replace(/&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z][a-zA-Z0-9]+);/g, (match, entity: string) => {
    if (entity.startsWith("#x")) return decodeNumericHtmlEntity(entity.slice(2), 16) ?? match;
    if (entity.startsWith("#")) return decodeNumericHtmlEntity(entity.slice(1), 10) ?? match;
    return htmlEntityMap[entity.toLowerCase()] ?? match;
  });
}

function decodeNumericHtmlEntity(value: string, radix: number): string | null {
  const codePoint = Number.parseInt(value, radix);
  if (!Number.isSafeInteger(codePoint) || codePoint < 0) return null;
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

async function requireDevice(request: Request, env: Env): Promise<{ ok: true; value: DeviceContext } | { ok: false; response: Response }> {
  const header = request.headers.get("authorization") ?? "";
  const match = header.match(/^Bearer\s+(.+)$/i);
  if (!match) return { ok: false, response: errorJson("unauthorized", "Bearer token is required.", 401) };
  const rawToken = match[1];
  const token = await verifyToken(rawToken, env, "device");
  if (!token.ok) return { ok: false, response: token.response };
  if (!token.value.accountId) {
    return { ok: false, response: errorJson("invalid_token", "Signed token is not account-scoped. Re-register the device.", 401) };
  }
  const tokenHash = await sha256Hex(new TextEncoder().encode(rawToken));
  const registeredDevice = await env.AUDIXA_DB.prepare(
    "SELECT id, account_id FROM devices WHERE id = ? AND token_hash = ?"
  ).bind(token.value.deviceId, tokenHash).first<{ id: string; account_id: string }>();
  if (!registeredDevice) {
    return { ok: false, response: errorJson("invalid_token", "Signed token is not registered.", 401) };
  }
  if (token.value.accountId !== registeredDevice.account_id) {
    return { ok: false, response: errorJson("invalid_token", "Signed token account does not match the registered device.", 401) };
  }
  const now = new Date().toISOString();
  await env.AUDIXA_DB.batch([
    env.AUDIXA_DB.prepare("UPDATE devices SET last_seen_at = ? WHERE id = ?").bind(now, token.value.deviceId),
    env.AUDIXA_DB.prepare("UPDATE accounts SET last_seen_at = ? WHERE id = ?").bind(now, registeredDevice.account_id)
  ]);
  return { ok: true, value: { deviceId: token.value.deviceId, accountId: registeredDevice.account_id } };
}

async function readGoogleAccountInfo(accessToken: string): Promise<GoogleAccountInfo | null> {
  const response = await fetch("https://openidconnect.googleapis.com/v1/userinfo", {
    headers: { authorization: `Bearer ${accessToken}` }
  });
  if (!response.ok) {
    return null;
  }

  const body = asRecord(await response.json());
  const sub = getString(body, "sub");
  if (!sub) {
    return null;
  }

  return {
    sub,
    email: getString(body, "email") ?? null,
    name: getString(body, "name") ?? null
  };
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

async function verifyToken(token: string | null, env: Env, purpose: TokenPurpose): Promise<{ ok: true; value: SignedTokenPayload } | { ok: false; response: Response }> {
  if (!token) return { ok: false, response: errorJson("unauthorized", "Signed token is required.", 401) };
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
  if (payload.purpose !== purpose || payload.exp < Math.floor(Date.now() / 1000) || !payload.deviceId) {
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
  return Array.from(new Uint8Array(digest)).map((byte) => byte.toString(16).padStart(2, "0")).join("");
}

function base64UrlEncode(bytes: Uint8Array): string {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}

function base64UrlDecode(value: string): Uint8Array {
  const padded = value.replaceAll("-", "+").replaceAll("_", "/").padEnd(Math.ceil(value.length / 4) * 4, "=");
  const binary = atob(padded);
  return Uint8Array.from(binary, (char) => char.charCodeAt(0));
}

function toCamel(row: Record<string, unknown>): Record<string, unknown> {
  const result: Record<string, unknown> = {};
  for (const [key, value] of Object.entries(row)) {
    result[key.replace(/_([a-z])/g, (_, letter: string) => letter.toUpperCase())] = value;
  }
  return result;
}

function toPublicRow(row: Record<string, unknown>): Record<string, unknown> {
  const result = toCamel(row);
  delete result.accountId;
  return result;
}

function normalizeDateTime(value: string | null | undefined): string | null {
  if (!value) return null;
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? null : date.toISOString();
}

function normalizeId(value: string): string {
  const normalized = value.toLowerCase().replace(/[^a-z0-9]+/g, "_").replace(/^_+|_+$/g, "").replace(/_+/g, "_");
  return normalized || crypto.randomUUID().replaceAll("-", "");
}

function compositeId(left: string, right: string): string {
  return `${left}:${right}`;
}

function errorJson(code: string, message: string, status: number): Response {
  return Response.json({ error: { code, message } }, { status, headers: jsonHeaders });
}
