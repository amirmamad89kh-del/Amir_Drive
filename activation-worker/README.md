# AI Amir activation backend

This folder contains a Cloudflare Worker + D1 implementation for a 24-hour trial and one-use activation codes.

## Important
- Do not put `ADMIN_SECRET` in the Android app or commit it to Git.
- Use an adult-managed Cloudflare account and payment arrangement. The app does not collect card details or verify payments; the owner confirms payment independently and then issues a code.
- The API is not active until a Worker is deployed, a D1 database is created/bound, and the Android app is configured with the deployed HTTPS URL.
- Trial identity currently uses an app-provided device ID. Reinstalling or changing devices can reset identity; stronger account-based identity would be needed for robust abuse prevention.

## Deploy
1. Create a Cloudflare D1 database named `amir-activation`.
2. Run `schema.sql` against that database.
3. Put its database ID into `wrangler.toml`.
4. From this folder, run `wrangler secret put ADMIN_SECRET` and enter a long random secret (at least 32 characters). Never put that value in source control or the APK.
5. Deploy with `wrangler deploy`.
6. Configure the Android app's activation API base URL to the resulting Worker URL before building the APK.

## API
- `POST /v1/status`: `{ "device_id": "..." }`
- `POST /v1/redeem`: `{ "device_id": "...", "code": "..." }`
- `POST /v1/admin/issue`: header `X-Admin-Secret`, body `{ "duration_days": 7|30|90|365|0, "count": 1..50 }`
- `GET /v1/admin/list`: header `X-Admin-Secret`
- `POST /v1/admin/revoke`: header `X-Admin-Secret`, body `{ "code_ref": "first-10-hash-characters" }`

Duration `0` means permanent. Codes are one-time and are stored only as SHA-256 hashes.
