ALTER TABLE videos
ADD COLUMN media_type TEXT NOT NULL DEFAULT 'video'
CHECK (media_type IN ('video','image'));

CREATE INDEX IF NOT EXISTS videos_media_type_idx
ON videos(media_type, status, created_at DESC);
