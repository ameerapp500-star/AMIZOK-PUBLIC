CREATE TABLE IF NOT EXISTS video_shares (
  id TEXT PRIMARY KEY,
  video_id TEXT NOT NULL REFERENCES videos(id) ON DELETE CASCADE,
  sharer_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS video_shares_video_idx
ON video_shares(video_id, created_at DESC);
CREATE INDEX IF NOT EXISTS video_shares_sharer_idx
ON video_shares(sharer_id, created_at DESC);
