# AMIZOK deployment checklist

This document intentionally lists secret names only. Never commit secret values or paste them into chat.

## GitHub Actions secrets

In the **AMIZOK-PUBLIC** repository, open **Settings → Secrets and variables → Actions** and create these repository secrets:

| Secret | Purpose |
|---|---|
| `CF_API_TOKEN` | Cloudflare API token used by the deployment workflow |
| `CF_ACCOUNT_ID` | Cloudflare account identifier |
| `SESSION_SECRET` | Random session-signing secret (at least 32 characters) |
| `SUPABASE_SECRET_KEY` | AMIZOK Supabase Storage secret key; server-side only |
| `ADMIN_HANDLES` | Comma-separated AMIZOK administrator handles |

The deployment workflow checks all five names before it performs any provisioning. A missing value stops deployment before a Worker is published.

## Deployment sequence

1. Confirm that the Cloudflare and Supabase projects are dedicated to AMIZOK.
2. Keep both services on free tiers. Stop if a dashboard asks to enable billing or upgrade.
3. Open **Actions → AMIZOK Cloudflare Deploy** and run it on `final-release-bundle`.
4. The workflow provisions or reuses the AMIZOK D1 database, creates or verifies the private Supabase `amizok-media` bucket, applies every migration, sets encrypted Worker secrets, deploys the Worker, and checks API health, the sound catalog, and the Google nonce endpoint.
5. Only after the deployment smoke test succeeds does the workflow dispatch the Android build with the deployed API URL.

## Release checks

- `GET /health` must report `ok: true`, `database: connected`, and `media: configured`.
- The Android build must use the same package ID and stable signing certificate as the installed AMIZOK build.
- Confirm the APK version code is greater than the installed version.
- Test registration, sign-in, video upload/playback, sound search/preview/selection, privacy, deletion, and account controls on a real Android phone.
- A successful CI build is not proof of successful live deployment or real-device behavior.

## Music rights

The starter catalog includes nine Audionautix instrumental tracks individually marked CC BY 3.0; required creator, source, license, and change attribution is appended to the video caption. The library also accepts creator-contributed audio after a rights attestation, which is not independent verification. This does not provide a blanket license for chart music or other commercial recordings; those require a separate written license.
