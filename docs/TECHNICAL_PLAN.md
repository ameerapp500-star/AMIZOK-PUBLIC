# AMIZOK free-first backend architecture

AMIZOK is independent from every other user project. No existing Supabase project or other app database is reused.

## Zero-cost guardrail
- Target Cloudflare Workers Free + D1 + R2 free allowances only.
- Do not enable paid Workers, Stream, Images, paid add-ons, or billing upgrades.
- Do not deploy or activate a resource that asks for a payment method or paid plan.
- Stop accepting new uploads/requests when a free quota is reached; never silently switch to paid service.
- Free quotas can change and are not a guarantee of unlimited operation. Check the provider dashboard before deployment.

## Data model
`backend/cloudflare/schema.sql` defines the initial D1 relational model for accounts, videos, follows, likes, saves, threaded comments, notifications, conversations/messages, blocks, reports, and sounds.

## Media
Video bytes are intended for R2, with metadata in D1. Uploads must be size/duration limited, authorized server-side, and published only after validation. Do not use Cloudflare Stream because it is not part of the free-first design.

## Security requirements before public deployment
- Implement password hashing and signed, expiring sessions in the Worker; never store plaintext passwords.
- Enforce ownership, private-account visibility, follower-only visibility, blocks, and conversation membership server-side.
- Use short-lived upload authorization; never expose R2 credentials in the Android app.
- Add rate limits, upload validation, abuse reporting, moderation, and deletion flows.
- Configure CORS for the AMIZOK app only.
- No production credentials or secrets belong in Git.

## Current limitation
This schema is a foundation, not a deployed backend. Android interactions remain local until the Worker and D1/R2 resources are configured and integrated. Deployment requires a Cloudflare account controlled by the user; no paid plan is required for the intended free-tier design, but usage is capped.
