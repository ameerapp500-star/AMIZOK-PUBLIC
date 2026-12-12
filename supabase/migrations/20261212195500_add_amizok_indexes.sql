-- Add covering indexes for foreign keys and avoid duplicate permissive SELECT policies.

CREATE INDEX IF NOT EXISTS blocks_blocked_id_idx ON public.blocks (blocked_id);
CREATE INDEX IF NOT EXISTS comments_parent_id_idx ON public.comments (parent_id);
CREATE INDEX IF NOT EXISTS comments_user_id_idx ON public.comments (user_id);
CREATE INDEX IF NOT EXISTS conversation_members_user_id_idx ON public.conversation_members (user_id);
CREATE INDEX IF NOT EXISTS conversations_created_by_idx ON public.conversations (created_by);
CREATE INDEX IF NOT EXISTS live_streams_host_id_idx ON public.live_streams (host_id);
CREATE INDEX IF NOT EXISTS messages_sender_id_idx ON public.messages (sender_id);
CREATE INDEX IF NOT EXISTS notifications_actor_id_idx ON public.notifications (actor_id);
CREATE INDEX IF NOT EXISTS playlist_videos_video_id_idx ON public.playlist_videos (video_id);
CREATE INDEX IF NOT EXISTS playlists_user_id_idx ON public.playlists (user_id);
CREATE INDEX IF NOT EXISTS reports_reporter_id_idx ON public.reports (reporter_id);
CREATE INDEX IF NOT EXISTS saved_videos_video_id_idx ON public.saved_videos (video_id);
CREATE INDEX IF NOT EXISTS stories_user_id_idx ON public.stories (user_id);
CREATE INDEX IF NOT EXISTS video_likes_video_id_idx ON public.video_likes (video_id);
CREATE INDEX IF NOT EXISTS wallet_transactions_user_id_idx ON public.wallet_transactions (user_id);

DROP POLICY IF EXISTS playlist_videos_manage_owner ON public.playlist_videos;

CREATE POLICY playlist_videos_insert_owner
ON public.playlist_videos
FOR INSERT
TO authenticated
WITH CHECK (
  EXISTS (
    SELECT 1
    FROM public.playlists AS p
    WHERE p.id = playlist_videos.playlist_id
      AND p.user_id = (SELECT auth.uid())
  )
);

CREATE POLICY playlist_videos_update_owner
ON public.playlist_videos
FOR UPDATE
TO authenticated
USING (
  EXISTS (
    SELECT 1
    FROM public.playlists AS p
    WHERE p.id = playlist_videos.playlist_id
      AND p.user_id = (SELECT auth.uid())
  )
)
WITH CHECK (
  EXISTS (
    SELECT 1
    FROM public.playlists AS p
    WHERE p.id = playlist_videos.playlist_id
      AND p.user_id = (SELECT auth.uid())
  )
);

CREATE POLICY playlist_videos_delete_owner
ON public.playlist_videos
FOR DELETE
TO authenticated
USING (
  EXISTS (
    SELECT 1
    FROM public.playlists AS p
    WHERE p.id = playlist_videos.playlist_id
      AND p.user_id = (SELECT auth.uid())
  )
);
