-- Make advertiser campaign creation safe to retry after a lost response.
ALTER TABLE ad_campaigns ADD COLUMN idempotency_key TEXT;
CREATE UNIQUE INDEX IF NOT EXISTS ad_campaigns_idempotency_unique
  ON ad_campaigns(advertiser_id,idempotency_key)
  WHERE idempotency_key IS NOT NULL;
