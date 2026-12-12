CREATE TABLE IF NOT EXISTS creator_subscription_plans (
  id TEXT PRIMARY KEY,
  creator_id TEXT NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
  title TEXT NOT NULL CHECK (length(title) BETWEEN 2 AND 32),
  description TEXT NOT NULL DEFAULT '' CHECK (length(description) <= 240),
  monthly_price_minor INTEGER NOT NULL CHECK (monthly_price_minor BETWEEN 100 AND 50000),
  currency TEXT NOT NULL DEFAULT 'USD' CHECK (currency = 'USD'),
  perks_json TEXT NOT NULL DEFAULT '[]',
  enabled INTEGER NOT NULL DEFAULT 1 CHECK (enabled IN (0,1)),
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS creator_subscriptions (
  id TEXT PRIMARY KEY,
  subscriber_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  creator_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  plan_id TEXT NOT NULL REFERENCES creator_subscription_plans(id) ON DELETE RESTRICT,
  status TEXT NOT NULL DEFAULT 'pending_payment' CHECK (status IN ('pending_payment','active','cancelled','expired')),
  payment_provider TEXT,
  provider_subscription_id TEXT,
  current_period_end TEXT,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE(subscriber_id,creator_id),
  CHECK(subscriber_id <> creator_id)
);
CREATE INDEX IF NOT EXISTS creator_subscriptions_creator_idx ON creator_subscriptions(creator_id,status,created_at DESC);
CREATE INDEX IF NOT EXISTS creator_subscriptions_subscriber_idx ON creator_subscriptions(subscriber_id,status,created_at DESC);
