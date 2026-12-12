-- Harden AMIZOK's Supabase RLS and privileged data paths.
-- The app currently uses the Cloudflare Worker for application data; these
-- policies also protect the dedicated Supabase project if the Data API is used.

CREATE SCHEMA IF NOT EXISTS private;
REVOKE ALL ON SCHEMA private FROM PUBLIC;
GRANT USAGE ON SCHEMA private TO authenticated;

CREATE OR REPLACE FUNCTION private.is_conversation_member(_conversation_id uuid)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
  SELECT EXISTS (
    SELECT 1
    FROM public.conversation_members AS member_row
    WHERE member_row.conversation_id = _conversation_id
      AND member_row.user_id = (SELECT auth.uid())
  );
$$;

CREATE OR REPLACE FUNCTION private.is_conversation_creator(_conversation_id uuid)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
  SELECT EXISTS (
    SELECT 1
    FROM public.conversations AS conversation_row
    WHERE conversation_row.id = _conversation_id
      AND conversation_row.created_by = (SELECT auth.uid())
  );
$$;

REVOKE ALL ON FUNCTION private.is_conversation_member(uuid) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION private.is_conversation_creator(uuid) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION private.is_conversation_member(uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION private.is_conversation_creator(uuid) TO authenticated;

DROP POLICY IF EXISTS members_read_conversation ON public.conversation_members;
CREATE POLICY members_read_conversation
ON public.conversation_members
FOR SELECT
TO authenticated
USING (private.is_conversation_member(conversation_id));

DROP POLICY IF EXISTS members_add_by_creator ON public.conversation_members;
CREATE POLICY members_add_by_creator
ON public.conversation_members
FOR INSERT
TO authenticated
WITH CHECK (private.is_conversation_creator(conversation_id));

DROP POLICY IF EXISTS profiles_read_public ON public.profiles;
CREATE POLICY profiles_read_visible
ON public.profiles
FOR SELECT
TO anon, authenticated
USING (
  NOT is_private
  OR id = (SELECT auth.uid())
  OR EXISTS (
    SELECT 1
    FROM public.follows AS f
    WHERE f.follower_id = (SELECT auth.uid())
      AND f.following_id = profiles.id
  )
);

DROP POLICY IF EXISTS videos_read_published ON public.videos;
CREATE POLICY videos_read_published
ON public.videos
FOR SELECT
TO anon, authenticated
USING (
  user_id = (SELECT auth.uid())
  OR (
    status = 'published'
    AND visibility = 'public'
    AND EXISTS (
      SELECT 1
      FROM public.profiles AS p
      WHERE p.id = videos.user_id
        AND NOT p.is_private
    )
  )
  OR (
    status = 'published'
    AND visibility = 'followers'
    AND EXISTS (
      SELECT 1
      FROM public.follows AS f
      WHERE f.follower_id = (SELECT auth.uid())
        AND f.following_id = videos.user_id
    )
  )
);

DROP POLICY IF EXISTS comments_read_all ON public.comments;
CREATE POLICY comments_read_visible_video
ON public.comments
FOR SELECT
TO anon, authenticated
USING (
  EXISTS (
    SELECT 1
    FROM public.videos AS v
    WHERE v.id = comments.video_id
  )
);

DROP POLICY IF EXISTS stories_read_active ON public.stories;
CREATE POLICY stories_read_active
ON public.stories
FOR SELECT
TO anon, authenticated
USING (
  expires_at > now()
  AND EXISTS (
    SELECT 1
    FROM public.profiles AS p
    WHERE p.id = stories.user_id
      AND (
        NOT p.is_private
        OR p.id = (SELECT auth.uid())
        OR EXISTS (
          SELECT 1
          FROM public.follows AS f
          WHERE f.follower_id = (SELECT auth.uid())
            AND f.following_id = stories.user_id
        )
      )
  )
);

-- Profile verification and video moderation/view counters are server-managed.
REVOKE INSERT, UPDATE ON public.profiles FROM anon, authenticated;
GRANT UPDATE (username, display_name, bio, avatar_url, cover_url, is_private)
ON public.profiles TO authenticated;

REVOKE UPDATE ON public.videos FROM anon, authenticated;
GRANT UPDATE (caption, thumbnail_url, visibility, allow_comments, allow_duet, allow_stitch)
ON public.videos TO authenticated;

-- Wallet balances and ledger rows are never directly writable by client roles.
REVOKE ALL ON public.creator_wallets FROM anon, authenticated;
GRANT SELECT ON public.creator_wallets TO authenticated;
REVOKE ALL ON public.wallet_transactions FROM anon, authenticated;
GRANT SELECT ON public.wallet_transactions TO authenticated;

-- Trigger functions are invoked by their triggers, not through the public RPC API.
REVOKE EXECUTE ON FUNCTION public.handle_new_user() FROM PUBLIC, anon, authenticated;
