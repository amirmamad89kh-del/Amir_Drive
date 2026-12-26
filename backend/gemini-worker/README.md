# AI Amir — Gemini gateway

This folder contains the server-side Gemini proxy. It keeps the Google API key off the Android APK.

## Required server secrets

Set these in the Cloudflare Worker settings (or with Wrangler secrets):
- `GEMINI_API_KEY`: Google AI Studio API key. Never commit it or put it in the Android app.
- `APP_ACCESS_TOKEN`: a long random app-to-server token. Treat it as a secret.
- Optional `GEMINI_MODEL`: defaults to `gemini-2.5-flash`.

## Routes

- `GET /health`: reports whether server secrets are configured.
- `POST /v1/chat`: requires `Authorization: Bearer <APP_ACCESS_TOKEN>`.

Request:
```json
{
  "messages": [
    { "role": "user", "text": "سلام" },
    { "role": "model", "text": "سلام، چطور کمک کنم؟" },
    { "role": "user", "text": "خودت را معرفی کن" }
  ]
}
```

Response:
```json
{ "answer": "متن پاسخ", "model": "gemini-2.5-flash" }
```

The proxy limits each request to 12 messages and 16,000 input characters. Provider quotas and pricing are controlled by Google and can change; do not assume unlimited free use.

## Deployment

A parent/guardian should create and manage the Google AI Studio and Cloudflare accounts and review their terms and billing settings. Do not share API keys in chat, source code, screenshots, or APK files. Deploy this folder as a Cloudflare Worker, then set the two secrets above. The Android app must call the deployed Worker URL; it is not connected until that app-side integration is completed and tested.
