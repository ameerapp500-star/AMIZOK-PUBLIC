-- Campaign pricing, outstanding balances and auditable platform expenses.
ALTER TABLE ad_campaigns
  ADD COLUMN price_iqd INTEGER NOT NULL DEFAULT 0 CHECK (price_iqd >= 0);

CREATE TABLE IF NOT EXISTS platform_expenses (
  id TEXT PRIMARY KEY,
  amount_iqd INTEGER NOT NULL CHECK (amount_iqd > 0),
  category TEXT NOT NULL CHECK (length(category) BETWEEN 2 AND 60),
  note TEXT NOT NULL DEFAULT '' CHECK (length(note) <= 500),
  created_by TEXT NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS platform_expenses_created_idx
  ON platform_expenses(created_at DESC);

-- Prevent concurrent or alternate API paths from recording more than the agreed campaign price.
CREATE TRIGGER IF NOT EXISTS advertiser_payment_price_cap
BEFORE INSERT ON advertiser_payments
WHEN NEW.status='received'
  AND COALESCE((SELECT SUM(amount_iqd) FROM advertiser_payments WHERE campaign_id=NEW.campaign_id AND status='received'),0)
      + NEW.amount_iqd
      > COALESCE((SELECT price_iqd FROM ad_campaigns WHERE id=NEW.campaign_id),0)
BEGIN
  SELECT RAISE(ABORT,'PAYMENT_EXCEEDS_CAMPAIGN_PRICE');
END;
