-- Prevent duplicate direct messages when a client retries after an uncertain network outcome.
ALTER TABLE messages ADD COLUMN client_message_id TEXT;
CREATE UNIQUE INDEX IF NOT EXISTS messages_sender_client_id_unique
  ON messages(sender_id, client_message_id)
  WHERE client_message_id IS NOT NULL AND client_message_id <> '';
