-- Extend report targets to include active stories while preserving existing reports.
ALTER TABLE reports RENAME TO reports_before_story_targets;

CREATE TABLE reports (
  id TEXT PRIMARY KEY,
  reporter_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  target_type TEXT NOT NULL CHECK (target_type IN ('user','video','comment','message','story')),
  target_id TEXT NOT NULL,
  reason TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'open' CHECK (status IN ('open','reviewing','resolved','dismissed')),
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO reports (id,reporter_id,target_type,target_id,reason,status,created_at)
SELECT id,reporter_id,target_type,target_id,reason,status,created_at
FROM reports_before_story_targets;

DROP TABLE reports_before_story_targets;
CREATE INDEX IF NOT EXISTS reports_status_idx ON reports(status, created_at);
