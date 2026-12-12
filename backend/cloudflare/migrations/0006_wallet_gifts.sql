CREATE TABLE IF NOT EXISTS wallet_accounts (
  user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  coins_balance INTEGER NOT NULL DEFAULT 0 CHECK (coins_balance >= 0),
  creator_earnings_coins INTEGER NOT NULL DEFAULT 0 CHECK (creator_earnings_coins >= 0),
  updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS wallet_transactions (
  id TEXT PRIMARY KEY,
  sender_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  recipient_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  gift_code TEXT NOT NULL,
  coins INTEGER NOT NULL CHECK (coins > 0),
  idempotency_key TEXT NOT NULL,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE(sender_id,idempotency_key),
  CHECK(sender_id <> recipient_id)
);
CREATE INDEX IF NOT EXISTS wallet_transactions_recipient_idx ON wallet_transactions(recipient_id,created_at DESC);
CREATE INDEX IF NOT EXISTS wallet_transactions_sender_idx ON wallet_transactions(sender_id,created_at DESC);
CREATE TRIGGER IF NOT EXISTS wallet_gift_credit
AFTER INSERT ON wallet_transactions
BEGIN
  UPDATE wallet_accounts
  SET creator_earnings_coins=creator_earnings_coins+NEW.coins,
      updated_at=CURRENT_TIMESTAMP
  WHERE user_id=NEW.recipient_id;
END;
