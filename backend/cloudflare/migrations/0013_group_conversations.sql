-- Group messaging metadata. Existing one-to-one conversations remain unchanged.
ALTER TABLE conversations ADD COLUMN title TEXT;
ALTER TABLE conversations ADD COLUMN is_group INTEGER NOT NULL DEFAULT 0 CHECK (is_group IN (0,1));
CREATE INDEX IF NOT EXISTS conversation_members_user_idx ON conversation_members(user_id, conversation_id);
