# AMIZOK free-first backend architecture

AMIZOK is independent from every other user project. It uses its own dedicated Supabase project named **AMIZOK** for private media storage; it does not reuse another app's database or credentials.

## Zero-cost guardrail
- Target Cloudflare Workers Free + D1 + Supabase Free Storage only.
- Do not provision Cloudflare R2, Workers Paid, Stream, Images, paid add-ons, or billing upgrades.
- Do not deploy or activate a resource that asks for a payment method or paid plan.
- Stop accepting new uploads/requests when a free quota is reached; never silently switch to paid service.
- Free quotas can change and are not a guarantee of unlimited operation. Check provider dashboards before deployment.

## Data model
`backend/cloudflare/schema.sql` and the versioned D1 migrations define the Worker metadata model for accounts, videos, follows, likes, saves, threaded comments, notifications, conversations/messages, blocks, reports, sounds, creator tools, advertising, and platform finance records.

The dedicated Supabase project also contains protected relational tables for profiles, videos, follows, comments, stories, messaging, playlists, moderation, and internal wallet records. Keep its RLS policies enabled and use versioned migrations under `supabase/migrations/`.

## Media
Video and image bytes are stored in the private Supabase Storage bucket `amizok-media`; D1 stores application metadata and object keys. The Worker performs authenticated upload and privacy-checked media delivery. Current app upload limits are 50 MB per video and a conservative total storage ceiling below the Free quota. Do not use Cloudflare R2 or Cloudflare Stream in this free-first design.

## Security requirements
- Passwords are hashed and sessions are signed and expiring in the Worker; never store plaintext passwords.
- Enforce ownership, private-account visibility, follower-only visibility, blocks, and conversation membership server-side.
- Keep the Supabase secret key only in encrypted Worker secrets; never expose it in Android code.
- Keep RLS enabled on every exposed Supabase table. Restrict privileged profile, moderation, and wallet fields to server-controlled paths.
- Apply versioned migrations and run Supabase security/performance advisors after schema changes.
- Add and maintain rate limits, upload validation, abuse reporting, moderation, and deletion flows.
- Restrict CORS to official AMIZOK app origins before public launch.
- No production credentials or signing keys belong in Git.

## Release validation
A successful Android build does not prove the backend is deployed or that every feature works. Verify the Worker health endpoint, registration/login, upload/playback/range seeking, privacy, deletion, and moderation on real Android devices. Keep live streaming and cash payouts disabled until suitable free infrastructure, moderation, payment-provider integration, and legal eligibility are confirmed.
