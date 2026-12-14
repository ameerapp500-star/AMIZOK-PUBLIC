# Backend validation

The `AMIZOK Backend Validation` GitHub Actions workflow runs on pushes to the development branch when backend, Android API/UI, or workflow files change. It also supports manual dispatch. Its current checks are:

1. Install the Cloudflare Worker development dependencies.
2. Run the TypeScript type check (`npm run typecheck`).
3. Bundle the Worker with Wrangler in dry-run mode; this does not deploy it.
4. Parse the deployment and Android workflow YAML files.
5. Run `tests/schema_security_test.py`, which creates an in-memory SQLite database, applies migrations `0001` through `0021`, and executes SQL, privacy, idempotency, deletion, and source-contract regression assertions.
6. Run `tests/android_api_contract_test.py`, which checks 50 Android API route markers against their corresponding Worker route handlers to catch accidental client/server contract drift.

The separate `AMIZOK Android Source Validation` workflow compiles Kotlin source with `gradle :app:compileDebugKotlin`; it does not run `assembleDebug` and does not create an APK.

A successful backend run validates the tested source contracts and SQLite migration behavior only. It does **not** contact or migrate a live Cloudflare D1 database, deploy the Worker, exercise Google sign-in on a device, verify real media storage, or replace end-to-end testing against a deployed backend and a physical Android device.
