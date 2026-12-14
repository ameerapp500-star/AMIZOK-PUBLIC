-- Make manual advertiser payment submissions safe to retry after uncertain network outcomes.
ALTER TABLE advertiser_payments ADD COLUMN idempotency_key TEXT NOT NULL DEFAULT '';
CREATE UNIQUE INDEX IF NOT EXISTS advertiser_payments_idempotency_key_unique
  ON advertiser_payments(idempotency_key)
  WHERE idempotency_key <> '';
