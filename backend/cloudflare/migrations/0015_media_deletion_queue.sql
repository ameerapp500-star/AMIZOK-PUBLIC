-- Durable retry queue for media objects whose owning story is deleted before storage cleanup completes.
CREATE TABLE IF NOT EXISTS media_deletion_queue (
  media_key TEXT PRIMARY KEY,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS media_deletion_queue_created_idx
  ON media_deletion_queue(created_at);
