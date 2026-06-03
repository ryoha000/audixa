CREATE TABLE IF NOT EXISTS devices (
  id TEXT PRIMARY KEY,
  platform TEXT NOT NULL CHECK (platform IN ('desktop', 'android')),
  name TEXT NOT NULL,
  token_hash TEXT NOT NULL,
  registered_at TEXT NOT NULL,
  last_seen_at TEXT
);

CREATE TABLE IF NOT EXISTS works (
  id TEXT PRIMARY KEY,
  title TEXT NOT NULL,
  original_title TEXT,
  kind TEXT NOT NULL CHECK (kind IN ('music', 'spoken_word', 'drama', 'asmr', 'audiobook', 'sound_effect', 'other')),
  source_kind TEXT NOT NULL CHECK (source_kind IN ('cd', 'local_files', 'dlsite', 'dmm', 'other')),
  release_year INTEGER,
  imported_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS tracks (
  id TEXT PRIMARY KEY,
  work_id TEXT NOT NULL,
  disc_number INTEGER NOT NULL,
  track_number INTEGER NOT NULL,
  title TEXT NOT NULL,
  duration_ms INTEGER NOT NULL,
  audio_asset_id TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  FOREIGN KEY (work_id) REFERENCES works(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_tracks_work_order ON tracks(work_id, disc_number, track_number);

CREATE TABLE IF NOT EXISTS creators (
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  sort_name TEXT,
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS work_creators (
  work_id TEXT NOT NULL,
  creator_id TEXT NOT NULL,
  display_order INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (work_id, creator_id),
  FOREIGN KEY (work_id) REFERENCES works(id) ON DELETE CASCADE,
  FOREIGN KEY (creator_id) REFERENCES creators(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_work_creators_creator ON work_creators(creator_id);

CREATE TABLE IF NOT EXISTS tags (
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL UNIQUE
);

CREATE TABLE IF NOT EXISTS work_tags (
  work_id TEXT NOT NULL,
  tag_id TEXT NOT NULL,
  PRIMARY KEY (work_id, tag_id),
  FOREIGN KEY (work_id) REFERENCES works(id) ON DELETE CASCADE,
  FOREIGN KEY (tag_id) REFERENCES tags(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_work_tags_tag ON work_tags(tag_id);

CREATE TABLE IF NOT EXISTS assets (
  id TEXT PRIMARY KEY,
  work_id TEXT NOT NULL,
  track_id TEXT,
  kind TEXT NOT NULL CHECK (kind IN ('audio', 'cover_image')),
  drive_file_id TEXT NOT NULL,
  file_name TEXT,
  byte_length INTEGER,
  updated_at TEXT NOT NULL,
  FOREIGN KEY (work_id) REFERENCES works(id) ON DELETE CASCADE,
  FOREIGN KEY (track_id) REFERENCES tracks(id) ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS idx_assets_work ON assets(work_id);
CREATE INDEX IF NOT EXISTS idx_assets_track ON assets(track_id);
CREATE INDEX IF NOT EXISTS idx_assets_drive_file ON assets(drive_file_id);

CREATE TABLE IF NOT EXISTS sync_changes (
  seq INTEGER PRIMARY KEY AUTOINCREMENT,
  entity_type TEXT NOT NULL,
  entity_id TEXT NOT NULL,
  operation TEXT NOT NULL CHECK (operation IN ('upsert', 'delete')),
  changed_at TEXT NOT NULL,
  device_id TEXT
);

CREATE INDEX IF NOT EXISTS idx_sync_changes_seq ON sync_changes(seq);
