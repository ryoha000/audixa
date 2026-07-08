-- Existing Audixa deployments had a single global catalog. Move every existing
-- row into the Google account that owned the legacy library, then rebuild the
-- catalog tables with account_id as part of every logical key.
PRAGMA foreign_keys = OFF;

CREATE TABLE IF NOT EXISTS accounts (
  id TEXT PRIMARY KEY,
  email TEXT,
  display_name TEXT,
  created_at TEXT NOT NULL,
  last_seen_at TEXT NOT NULL
);

INSERT INTO accounts (id, email, display_name, created_at, last_seen_at)
VALUES ('117713546769512330199', NULL, NULL, datetime('now'), datetime('now'))
ON CONFLICT(id) DO UPDATE SET
  email = excluded.email,
  display_name = excluded.display_name,
  last_seen_at = excluded.last_seen_at;

CREATE TABLE devices_v2 (
  id TEXT PRIMARY KEY,
  account_id TEXT NOT NULL,
  platform TEXT NOT NULL CHECK (platform IN ('desktop', 'android')),
  name TEXT NOT NULL,
  token_hash TEXT NOT NULL,
  registered_at TEXT NOT NULL,
  last_seen_at TEXT,
  FOREIGN KEY (account_id) REFERENCES accounts(id) ON DELETE CASCADE
);

INSERT INTO devices_v2 (id, account_id, platform, name, token_hash, registered_at, last_seen_at)
SELECT id, '117713546769512330199', platform, name, token_hash, registered_at, last_seen_at
FROM devices;

CREATE TABLE works_v2 (
  account_id TEXT NOT NULL,
  id TEXT NOT NULL,
  title TEXT NOT NULL,
  original_title TEXT,
  kind TEXT NOT NULL CHECK (kind IN ('music', 'spoken_word', 'drama', 'asmr', 'audiobook', 'sound_effect', 'other')),
  source_kind TEXT NOT NULL CHECK (source_kind IN ('cd', 'local_files', 'dlsite', 'dmm', 'other')),
  release_year INTEGER,
  imported_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  PRIMARY KEY (account_id, id),
  FOREIGN KEY (account_id) REFERENCES accounts(id) ON DELETE CASCADE
);

INSERT INTO works_v2 (account_id, id, title, original_title, kind, source_kind, release_year, imported_at, updated_at)
SELECT '117713546769512330199', id, title, original_title, kind, source_kind, release_year, imported_at, updated_at
FROM works;

CREATE TABLE tracks_v2 (
  account_id TEXT NOT NULL,
  id TEXT NOT NULL,
  work_id TEXT NOT NULL,
  disc_number INTEGER NOT NULL,
  track_number INTEGER NOT NULL,
  title TEXT NOT NULL,
  duration_ms INTEGER NOT NULL,
  audio_asset_id TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  PRIMARY KEY (account_id, id),
  FOREIGN KEY (account_id, work_id) REFERENCES works_v2(account_id, id) ON DELETE CASCADE
);

INSERT INTO tracks_v2 (account_id, id, work_id, disc_number, track_number, title, duration_ms, audio_asset_id, updated_at)
SELECT '117713546769512330199', id, work_id, disc_number, track_number, title, duration_ms, audio_asset_id, updated_at
FROM tracks;

CREATE TABLE creators_v2 (
  account_id TEXT NOT NULL,
  id TEXT NOT NULL,
  name TEXT NOT NULL,
  sort_name TEXT,
  updated_at TEXT NOT NULL,
  PRIMARY KEY (account_id, id),
  FOREIGN KEY (account_id) REFERENCES accounts(id) ON DELETE CASCADE
);

INSERT INTO creators_v2 (account_id, id, name, sort_name, updated_at)
SELECT '117713546769512330199', id, name, sort_name, updated_at
FROM creators;

CREATE TABLE work_creators_v2 (
  account_id TEXT NOT NULL,
  work_id TEXT NOT NULL,
  creator_id TEXT NOT NULL,
  display_order INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (account_id, work_id, creator_id),
  FOREIGN KEY (account_id, work_id) REFERENCES works_v2(account_id, id) ON DELETE CASCADE,
  FOREIGN KEY (account_id, creator_id) REFERENCES creators_v2(account_id, id) ON DELETE CASCADE
);

INSERT INTO work_creators_v2 (account_id, work_id, creator_id, display_order)
SELECT '117713546769512330199', work_id, creator_id, display_order
FROM work_creators;

CREATE TABLE tags_v2 (
  account_id TEXT NOT NULL,
  id TEXT NOT NULL,
  name TEXT NOT NULL,
  PRIMARY KEY (account_id, id),
  UNIQUE (account_id, name),
  FOREIGN KEY (account_id) REFERENCES accounts(id) ON DELETE CASCADE
);

INSERT INTO tags_v2 (account_id, id, name)
SELECT '117713546769512330199', id, name
FROM tags;

CREATE TABLE work_tags_v2 (
  account_id TEXT NOT NULL,
  work_id TEXT NOT NULL,
  tag_id TEXT NOT NULL,
  PRIMARY KEY (account_id, work_id, tag_id),
  FOREIGN KEY (account_id, work_id) REFERENCES works_v2(account_id, id) ON DELETE CASCADE,
  FOREIGN KEY (account_id, tag_id) REFERENCES tags_v2(account_id, id) ON DELETE CASCADE
);

INSERT INTO work_tags_v2 (account_id, work_id, tag_id)
SELECT '117713546769512330199', work_id, tag_id
FROM work_tags;

CREATE TABLE assets_v2 (
  account_id TEXT NOT NULL,
  id TEXT NOT NULL,
  work_id TEXT NOT NULL,
  track_id TEXT,
  kind TEXT NOT NULL CHECK (kind IN ('audio', 'cover_image')),
  drive_file_id TEXT NOT NULL,
  file_name TEXT,
  byte_length INTEGER,
  updated_at TEXT NOT NULL,
  PRIMARY KEY (account_id, id),
  FOREIGN KEY (account_id, work_id) REFERENCES works_v2(account_id, id) ON DELETE CASCADE
);

INSERT INTO assets_v2 (account_id, id, work_id, track_id, kind, drive_file_id, file_name, byte_length, updated_at)
SELECT '117713546769512330199', id, work_id, track_id, kind, drive_file_id, file_name, byte_length, updated_at
FROM assets;

CREATE TABLE sync_changes_v2 (
  seq INTEGER PRIMARY KEY AUTOINCREMENT,
  account_id TEXT NOT NULL,
  entity_type TEXT NOT NULL,
  entity_id TEXT NOT NULL,
  operation TEXT NOT NULL CHECK (operation IN ('upsert', 'delete')),
  changed_at TEXT NOT NULL,
  device_id TEXT,
  FOREIGN KEY (account_id) REFERENCES accounts(id) ON DELETE CASCADE
);

INSERT INTO sync_changes_v2 (seq, account_id, entity_type, entity_id, operation, changed_at, device_id)
SELECT seq, '117713546769512330199', entity_type, entity_id, operation, changed_at, device_id
FROM sync_changes;

DROP TABLE sync_changes;
DROP TABLE assets;
DROP TABLE work_tags;
DROP TABLE tags;
DROP TABLE work_creators;
DROP TABLE creators;
DROP TABLE tracks;
DROP TABLE works;
DROP TABLE devices;

ALTER TABLE devices_v2 RENAME TO devices;
ALTER TABLE works_v2 RENAME TO works;
ALTER TABLE tracks_v2 RENAME TO tracks;
ALTER TABLE creators_v2 RENAME TO creators;
ALTER TABLE work_creators_v2 RENAME TO work_creators;
ALTER TABLE tags_v2 RENAME TO tags;
ALTER TABLE work_tags_v2 RENAME TO work_tags;
ALTER TABLE assets_v2 RENAME TO assets;
ALTER TABLE sync_changes_v2 RENAME TO sync_changes;

CREATE INDEX IF NOT EXISTS idx_devices_account ON devices(account_id);
CREATE INDEX IF NOT EXISTS idx_tracks_work_order ON tracks(account_id, work_id, disc_number, track_number);
CREATE INDEX IF NOT EXISTS idx_work_creators_creator ON work_creators(account_id, creator_id);
CREATE INDEX IF NOT EXISTS idx_work_tags_tag ON work_tags(account_id, tag_id);
CREATE INDEX IF NOT EXISTS idx_assets_work ON assets(account_id, work_id);
CREATE INDEX IF NOT EXISTS idx_assets_track ON assets(account_id, track_id);
CREATE INDEX IF NOT EXISTS idx_assets_drive_file ON assets(account_id, drive_file_id);
CREATE INDEX IF NOT EXISTS idx_sync_changes_account_seq ON sync_changes(account_id, seq);

PRAGMA foreign_keys = ON;
