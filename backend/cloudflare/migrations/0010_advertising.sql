-- Advertiser onboarding, Iraqi province targeting, paid campaigns and auditable campaign events.
CREATE TABLE IF NOT EXISTS advertiser_profiles (
  user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  business_name TEXT NOT NULL CHECK (length(business_name) BETWEEN 2 AND 100),
  category TEXT NOT NULL CHECK (length(category) BETWEEN 2 AND 60),
  phone TEXT NOT NULL CHECK (length(phone) BETWEEN 7 AND 24),
  contact_url TEXT NOT NULL DEFAULT '' CHECK (length(contact_url) <= 500),
  province TEXT NOT NULL DEFAULT 'all_iraq',
  status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','approved','rejected','suspended')),
  review_note TEXT NOT NULL DEFAULT '' CHECK (length(review_note) <= 500),
  reviewed_by TEXT REFERENCES users(id) ON DELETE SET NULL,
  reviewed_at TEXT,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS advertiser_profiles_status_idx ON advertiser_profiles(status, created_at DESC);

CREATE TABLE IF NOT EXISTS ad_campaigns (
  id TEXT PRIMARY KEY,
  advertiser_id TEXT NOT NULL REFERENCES advertiser_profiles(user_id) ON DELETE CASCADE,
  title TEXT NOT NULL CHECK (length(title) BETWEEN 3 AND 100),
  description TEXT NOT NULL DEFAULT '' CHECK (length(description) <= 1000),
  media_type TEXT NOT NULL CHECK (media_type IN ('image','video')),
  media_url TEXT NOT NULL CHECK (length(media_url) BETWEEN 8 AND 1000),
  destination_url TEXT NOT NULL DEFAULT '' CHECK (length(destination_url) <= 1000),
  contact_phone TEXT NOT NULL DEFAULT '' CHECK (length(contact_phone) <= 24),
  target_province TEXT NOT NULL DEFAULT 'all_iraq',
  package_days INTEGER NOT NULL CHECK (package_days IN (7,15,30)),
  status TEXT NOT NULL DEFAULT 'pending_review' CHECK (status IN ('pending_review','rejected','pending_payment','active','paused','completed')),
  review_note TEXT NOT NULL DEFAULT '' CHECK (length(review_note) <= 500),
  reviewed_by TEXT REFERENCES users(id) ON DELETE SET NULL,
  reviewed_at TEXT,
  starts_at TEXT,
  ends_at TEXT,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS ad_campaigns_status_schedule_idx ON ad_campaigns(status, starts_at, ends_at);
CREATE INDEX IF NOT EXISTS ad_campaigns_advertiser_idx ON ad_campaigns(advertiser_id, created_at DESC);
CREATE INDEX IF NOT EXISTS ad_campaigns_target_idx ON ad_campaigns(target_province, status);

CREATE TABLE IF NOT EXISTS ad_campaign_events (
  id TEXT PRIMARY KEY,
  campaign_id TEXT NOT NULL REFERENCES ad_campaigns(id) ON DELETE CASCADE,
  viewer_id TEXT REFERENCES users(id) ON DELETE SET NULL,
  event_type TEXT NOT NULL CHECK (event_type IN ('impression','click')),
  event_day TEXT NOT NULL DEFAULT (date('now')),
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS ad_campaign_events_campaign_idx ON ad_campaign_events(campaign_id, event_type, created_at DESC);
CREATE INDEX IF NOT EXISTS ad_campaign_events_day_idx ON ad_campaign_events(event_day, event_type);
CREATE UNIQUE INDEX IF NOT EXISTS ad_campaign_events_unique_viewer_day
  ON ad_campaign_events(campaign_id, viewer_id, event_type, event_day)
  WHERE viewer_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS advertiser_payments (
  id TEXT PRIMARY KEY,
  campaign_id TEXT NOT NULL REFERENCES ad_campaigns(id) ON DELETE RESTRICT,
  advertiser_id TEXT NOT NULL REFERENCES advertiser_profiles(user_id) ON DELETE RESTRICT,
  amount_iqd INTEGER NOT NULL CHECK (amount_iqd > 0),
  method TEXT NOT NULL CHECK (method IN ('cash','zain_cash','superqi','bank_transfer','other')),
  reference TEXT NOT NULL DEFAULT '' CHECK (length(reference) <= 160),
  note TEXT NOT NULL DEFAULT '' CHECK (length(note) <= 500),
  status TEXT NOT NULL DEFAULT 'received' CHECK (status IN ('received','void')),
  received_by TEXT NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
  received_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS advertiser_payments_campaign_idx ON advertiser_payments(campaign_id, received_at DESC);
CREATE INDEX IF NOT EXISTS advertiser_payments_status_idx ON advertiser_payments(status, received_at DESC);

CREATE TABLE IF NOT EXISTS advertiser_media (
  id TEXT PRIMARY KEY,
  advertiser_id TEXT NOT NULL REFERENCES advertiser_profiles(user_id) ON DELETE CASCADE,
  media_key TEXT NOT NULL UNIQUE,
  media_type TEXT NOT NULL CHECK (media_type IN ('image','video')),
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS advertiser_media_owner_idx ON advertiser_media(advertiser_id, created_at DESC);
