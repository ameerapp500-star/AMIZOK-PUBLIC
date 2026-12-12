CREATE TABLE IF NOT EXISTS video_reposts (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  video_id TEXT NOT NULL REFERENCES videos(id) ON DELETE CASCADE,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (user_id, video_id)
);
CREATE INDEX IF NOT EXISTS video_reposts_video_idx
ON video_reposts(video_id, created_at DESC);
