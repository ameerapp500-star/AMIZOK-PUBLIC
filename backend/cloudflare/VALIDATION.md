# Backend validation

GitHub Actions runs the backend validation workflow when files under this directory change. It checks TypeScript types and executes the initial D1 migration against SQLite to catch SQL syntax and foreign-key definition errors. This does not deploy the Worker or replace integration tests against a real Cloudflare D1 database.
