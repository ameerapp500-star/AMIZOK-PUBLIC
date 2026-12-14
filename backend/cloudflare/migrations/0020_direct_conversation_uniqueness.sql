-- Enforce one active direct conversation per user pair.
-- Existing conversations are left untouched until a pair next opens its chat;
-- this avoids merging or deleting legacy message history during migration.
ALTER TABLE conversations ADD COLUMN direct_pair_key TEXT;
CREATE UNIQUE INDEX IF NOT EXISTS conversations_direct_pair_key_unique
  ON conversations(direct_pair_key)
  WHERE direct_pair_key IS NOT NULL;
