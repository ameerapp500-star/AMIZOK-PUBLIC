CREATE TABLE IF NOT EXISTS api_rate_limits (
  bucket TEXT NOT NULL,
  actor_key TEXT NOT NULL,
  window_start INTEGER NOT NULL,
  hit_count INTEGER NOT NULL DEFAULT 0 CHECK (hit_count >= 0),
  expires_at INTEGER NOT NULL,
  PRIMARY KEY (bucket, actor_key, window_start)
);

CREATE INDEX IF NOT EXISTS api_rate_limits_expiry_idx
ON api_rate_limits(expires_at);
