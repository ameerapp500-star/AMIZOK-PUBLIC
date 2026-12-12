-- Creator-contributed audio catalog. Only uploads with an explicit rights attestation are discoverable.
ALTER TABLE sounds ADD COLUMN rights_confirmed INTEGER NOT NULL DEFAULT 0 CHECK (rights_confirmed IN (0,1));
ALTER TABLE sounds ADD COLUMN mime_type TEXT NOT NULL DEFAULT 'audio/mpeg';
ALTER TABLE sounds ADD COLUMN size_bytes INTEGER NOT NULL DEFAULT 0 CHECK (size_bytes >= 0);
CREATE INDEX IF NOT EXISTS sounds_catalog_idx ON sounds(rights_confirmed, title COLLATE NOCASE);
