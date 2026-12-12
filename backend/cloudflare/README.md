# AMIZOK Cloudflare backend

The Worker API uses Cloudflare D1 for application metadata and the dedicated **AMIZOK Supabase Storage** project for video files. It is not live until the D1 database is provisioned, the secrets are configured, and the Worker is deployed.

## Storage design

- Supabase project: `AMIZOK` (separate from all other apps).
- Bucket: `amizok-media`, private.
- Maximum individual video: 50 MB.
- Nine seeded Audionautix instrumental tracks are listed under CC BY 3.0 with source and attribution metadata; their media is streamed from the allowlisted Wikimedia upload host.
- Creator-contributed sound uploads: MP3, M4A, AAC, OGG, or WAV up to 15 MB; each uploader must attest to their rights to share the audio.
- Allowed video types: MP4, WebM, MOV.
- Main-feed image posts: JPG, PNG, or WebP, up to 10 MB; stored in the same private media bucket and served through the same privacy-checked media route.
- Application upload ceiling: 900 MiB tracked total across videos and creator-contributed sounds, intentionally below the Supabase Free storage quota of 1 GB.
- Supabase Free egress is limited (currently 5 GB uncached + 5 GB cached). Video views consume bandwidth; monitor usage and stop uploads/traffic before reaching plan limits. Free does not mean unlimited.
- Do not put the Supabase secret key in Android code or commit it to Git.

The private bucket was created in the dedicated AMIZOK Supabase project. The Worker accesses it server-side using the encrypted `SUPABASE_SECRET_KEY` secret and the public project URL in `wrangler.toml`.

## GitHub Actions secrets

In **GitHub → AMIZOK → Settings → Secrets and variables → Actions**, configure these repository secrets:

- `CF_API_TOKEN`: Cloudflare API token scoped to the correct account with **Workers Scripts: Edit** and **D1: Edit** permissions. R2 permission is not needed.
- `CF_ACCOUNT_ID`: Cloudflare account ID.
- `SESSION_SECRET`: a newly generated random value of at least 32 characters.
- `SUPABASE_SECRET_KEY`: the AMIZOK project's server-side Secret API key (`sb_secret_...`) from Supabase **Settings → API Keys → Secret keys**. Never use the publishable key here; never put this key in the APK or send it in chat.
- `ADMIN_HANDLES`: required comma-separated allowlist of AMIZOK admin usernames (without `@`). The deployment workflow stores it as an encrypted Cloudflare Worker secret. If absent or empty, all admin endpoints remain disabled. Never use a client-side admin flag.

Never paste any secret values into chat or commit them to the repository.

## Automated deployment

Open **Actions → AMIZOK Cloudflare Deploy → Run workflow**. The workflow:

1. Verifies the five required secrets and type-checks the Worker.
2. Installs Wrangler and provisions or reuses the dedicated free-tier D1 database `amizok-db` and the `workers.dev` subdomain.
3. Applies all versioned D1 migrations, including video-remix attribution, creator sounds, CC BY music metadata, and authentication rate limits.
4. Stores the session, Supabase Storage, and admin allowlist values as encrypted Worker secrets.
5. Creates or verifies the private Supabase `amizok-media` bucket with the supported video, image, and audio MIME types.
6. Deploys the Worker.
7. Smoke-tests `/health`, the creator sound catalog, and the Google nonce endpoint. Only after those checks pass does it pass the deployed Worker URL directly as the Android workflow input and trigger an APK build from the same branch that was deployed; the URL is embedded at build time, not committed to the repository.

The workflow no longer provisions or binds Cloudflare R2. Do not enable paid Cloudflare products or add a payment method. If Cloudflare requests billing or a paid upgrade, stop.

## API routes

- `GET /health` — health check.
- `GET /admin/overview` — allowlisted admin-only overview of user/video totals, creator coin ledger totals, recent users, and recent reports. Access is denied unless the authenticated account handle is listed in the server-side `ADMIN_HANDLES` secret. `POST /admin/users/{id}/suspend` lets an allowlisted admin suspend or restore an account; suspended accounts are denied normal API access. Admins cannot suspend their own account.
- `POST /advertiser/apply`, `GET /advertiser/me`, `POST /advertiser/media`, and `POST /advertiser/campaigns` — advertiser onboarding, media upload, and campaign submission. Campaigns support Iraqi province targeting and 7/15/30-day packages; they remain hidden until advertiser approval, campaign review, and full payment are recorded.
- `GET /ads/active?province=...` and `POST /ads/{id}/impression|click` — deliver approved sponsored campaigns and record deduplicated signed-in viewer events.
- `GET /admin/advertising`, `POST /admin/advertisers/{id}/review`, `POST /admin/campaigns/{id}/review`, `POST /admin/campaigns/{id}/payment`, and `POST /admin/expenses` — admin-only advertiser approvals, campaign pricing, partial-payment accounting, payment activation, expense ledger, outstanding balances, and recorded net profit.
- `GET /profile/content?tab=videos|private|reposts|saved|liked&sort=latest|trending` — authenticated profile tabs for published, private, reposted, saved, and liked videos. Private/follower-only visibility is enforced.
- `POST /profile/avatar`, `GET /profile/avatar`, and `GET /users/{handle}/avatar` — upload and serve JPG, PNG, or WebP profile photos (up to 5 MB), respecting private-profile and block rules.
- Profile visits are counted once per visitor per UTC day when an authenticated user opens another user's profile; the creator analytics response includes `profile_views`.
- `POST /auth/register`, `POST /auth/login`, `GET /auth/me` — account registration and authentication.
- `POST /auth/change-password`, `DELETE /account` — password change and account deletion (including stored media).
- `GET /feed`, `GET /search?q=...`, `GET /trending` — feed and discovery.
- `GET /sounds?q=...`, `POST /sounds/upload`, and `GET /sounds/{id}/media` — searchable library of nine CC BY 3.0 instrumental tracks plus creator-contributed sounds, with genre/mood search, preview, source/license links, automatic video-caption attribution, and private Supabase uploads for creator audio.
- `POST /videos/upload` — authenticated MP4/WebM/MOV video upload (up to 50 MB) or JPG/PNG/WebP image-post upload (up to 10 MB) to private Supabase Storage. A selected library sound is linked to the published video for attribution. Video remixes may include `remix_of` and `remix_type=duet|stitch`; the Worker verifies source visibility and stores attribution.
- `GET /stories`, `POST /stories/upload`, `GET /stories/{id}/media`, `POST /stories/{id}/view`, `GET /stories/{id}/views`, `DELETE /stories/{id}` — 24-hour stories with privacy checks, unique viewer tracking, and hourly expiry cleanup.
- `GET /conversations`, `POST /conversations`, and `/conversations/{id}/messages` — direct and group messaging; group creation accepts 2–29 other member handles and checks blocks before creating membership.
- `GET /wallet`, `POST /wallet/gifts` — internal gift-coin ledger with idempotent transfers and creator earnings accounting. New wallets start at zero; top-ups and cash payouts are deliberately disabled until a payment provider and verified webhook are configured.
- `GET /subscription-plans?handle=...`, `POST /creator/subscription-plan`, `DELETE /creator/subscription-plan` — creator plan catalog and plan management. `POST /subscriptions/checkout` deliberately returns `503 PAYMENT_PROVIDER_NOT_CONFIGURED`; no charge or paid entitlement is created until a provider and signed webhook are integrated.
- `GET /videos/{id}/media` — privacy-checked media streaming with byte-range forwarding.
- `DELETE /videos/{id}` — delete own video and media.
- `POST /videos/{id}/view`, likes, saves, comments, follows, notifications, messaging, blocking, reporting, profile, and creator analytics routes are implemented in the Worker.

All authenticated API routes require `Authorization: Bearer <AMIZOK session token>`.

## Before public launch

- Test registration, login, video upload, playback, range seeking, privacy, and deletion against the deployed Worker on real Android devices.
- CORS currently allows all origins for initial testing; restrict it to official AMIZOK app origins before production.
- Registration, password login, and Google sign-in now use hashed IP/identity rate-limit buckets. Broader abuse controls, email verification, and account recovery are still required before public release.
- Supabase Free projects have limited storage and bandwidth and may be paused after inactivity. Monitor usage; do not promise unlimited hosting.
- Gift balances are internal accounting units only, not cash or redeemable funds. Creator subscription plans are catalog entries only; checkout remains disabled. Local advertiser campaigns use manual, administrator-verified payments only (cash, Zain Cash, SuperQi, or bank transfer); they are not an automatic payment gateway. Do not promise automatic coin top-ups, paid creator subscriptions, or creator cash payouts until a payment provider, signed webhooks, refunds, entitlement lifecycle, and compliance review are configured and tested.
- Live audio/video streaming requires a dedicated real-time media provider; story video playback does not implement live streaming.
- A successful GitHub build is not proof that the app works end-to-end. Verify the APK and live backend before public release.
