-- Track unique daily visits to user profiles.
CREATE TABLE IF NOT EXISTS profile_visits (
  profile_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  visitor_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  visit_day TEXT NOT NULL DEFAULT (date('now')),
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (profile_id, visitor_id, visit_day),
  CHECK (profile_id <> visitor_id)
);
CREATE INDEX IF NOT EXISTS profile_visits_profile_idx ON profile_visits(profile_id, visit_day);
