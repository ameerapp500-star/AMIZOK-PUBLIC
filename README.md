# AMIZOK

**AMIZOK** is a new, independent short-video social platform project. The first client target is Android, with an architecture that can support additional clients later.

## Product direction

- Vertical, swipe-based short-video feed
- Creator profiles, follow graph, likes, comments and sharing
- Video recording from the phone camera, upload, trim, rotate, zoom, mute, grayscale/inverted filters, and local Duet/Stitch composition with source attribution
- Creator-contributed AMIZOK sound library with search, preview, rights attestation, and sound attribution on published videos
- Search, discovery and trending
- In-app notifications with automatic refresh, direct messaging, and group conversations
- Moderation and administration tools
- Monetization foundations for eligible creators, subject to provider availability, legal requirements and platform policies

## Project boundaries

This repository is dedicated to AMIZOK. It must not modify or depend on the user's AMEER CAR PLAY, AMEER COMMUNITY, or Lolo repositories.

## Development principles

1. Build in small, reviewable milestones.
2. Keep secrets, signing keys and service credentials out of Git.
3. Treat privacy, security, moderation and abuse prevention as core product requirements.
4. Do not promise creator earnings or withdrawals until payment providers, eligibility, fraud controls and compliance are implemented.
5. Validate the Android app on real devices before calling a milestone complete.

## Project status

Android client and Cloudflare Worker backend are implemented in the development branch. Current functionality includes account registration/login, Google sign-in flow, short-video feed and uploads, camera capture, expanded local video editing, Duet/Stitch composition, the creator-contributed AMIZOK sound library, profiles and avatars, follow requests, likes, comments, saves, reposts, stories, notifications with in-app refresh, direct and group messages, watch history, offline video saves, creator analytics, moderation, and admin APIs.

The Android build and backend validation run through GitHub Actions. A successful CI build does not by itself mean the backend is deployed or the app has been tested on a physical phone and vehicle display.

Deployment remains configuration-dependent: the dedicated Cloudflare D1 database, Worker secrets, and AMIZOK Supabase Storage credentials must be correctly configured. The profile-visit migration must be applied to the live D1 database before visit analytics can be relied on. Gift coins are an internal ledger only; real-money top-ups, creator payouts, and paid subscriptions remain disabled until a payment provider and verified webhook are integrated.

## Release integration boundaries

- Authentication endpoints use hashed IP/identity rate-limit buckets to slow repeated registration and sign-in attempts.
- The sound library accepts creator-contributed audio only after the uploader confirms they own the sound or have permission to share it. This is a user attestation, not independent verification or a blanket commercial music license. The current catalog does not yet provide independent rights verification or a dedicated sound-report review queue, so it must not be marketed as a fully licensed commercial music catalog. External commercial music catalogs require a separate written license before integration. 
- The app refreshes its in-app inbox and messages while those screens are open. Remote push delivery is not claimed as enabled until Firebase Cloud Messaging credentials and device-token registration are configured.
- Live video broadcasting requires a configured real-time media provider and server-side credentials; no fake live stream is exposed.
- Creator coin balances are internal application records. Real cash-out, wallet top-ups, and subscription charging remain disabled until a payment provider and verified payout process are configured.
- Advertiser campaign payments are recorded through the existing admin-reviewed manual payment workflow; campaign delivery remains gated by approval and payment confirmation.
