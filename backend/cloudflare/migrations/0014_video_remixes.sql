-- Store attribution for creator-made duet and stitch remixes.
ALTER TABLE videos ADD COLUMN remix_of_video_id TEXT REFERENCES videos(id) ON DELETE SET NULL;
ALTER TABLE videos ADD COLUMN remix_type TEXT CHECK (remix_type IN ('duet','stitch'));
CREATE INDEX IF NOT EXISTS videos_remix_source_idx ON videos(remix_of_video_id, created_at DESC);
