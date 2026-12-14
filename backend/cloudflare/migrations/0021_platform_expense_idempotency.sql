-- Make platform expense recording retry-safe across lost HTTP responses and double taps.
ALTER TABLE platform_expenses ADD COLUMN idempotency_key TEXT NOT NULL DEFAULT '';
CREATE UNIQUE INDEX IF NOT EXISTS platform_expenses_idempotency_unique
  ON platform_expenses(idempotency_key)
  WHERE idempotency_key <> '';
