# Crosspost Warrior — FastAPI Extractor Backend (`yt-dlp` + `FFmpeg`)

This is the single canonical extraction backend for Crosspost Warrior. It powers `yt-dlp` format extraction, `FFmpeg` stream merging, HTTP Range resumable file streaming, persistent SQLite job tracking, and backend video discovery.

## Security Policy
- **`EXTRACTOR_API_KEY` (Recommended & Required by default)**: Protected `/api/*` endpoints refuse requests unless `EXTRACTOR_API_KEY` is configured and sent as `Authorization: Bearer <key>`.
- **Local-only open testing**: Only for private localhost testing, you may set `CW_ALLOW_UNAUTHENTICATED=true`. Never use that setting on a public URL.
- **No secrets in logs or images**: Structured JSON logs omit `Authorization` and secret fields. `.dockerignore` prevents copying `.env` or temp DBs.
- **SSRF & DRM guards**: Blocks private, loopback, link-local, metadata, and DRM-protected domains before invoking `yt-dlp`.
- **Storage note**: `/tmp/crosspost_warrior_jobs` is ephemeral on Cloud Run (suitable for short-lived downloads transferred straight to your Android device). To keep jobs across container restarts, mount a Cloud Storage FUSE volume or persistent disk at `CW_WORK_DIR`.

## Beginner-Friendly Deployment from an Android Phone (Google Cloud Shell)
1. Open [https://shell.cloud.google.com](https://shell.cloud.google.com) in Chrome on your Android phone and sign in with your Google Cloud account (billing must be enabled for Cloud Run; free tier covers light personal use).
2. Enable required APIs:
   ```bash
   gcloud services enable run.googleapis.com cloudbuild.googleapis.com artifactregistry.googleapis.com
   ```
3. Upload or clone this repository and enter the `backend` folder:
   ```bash
   cd backend
   ```
4. Generate a strong random `EXTRACTOR_API_KEY` (save it safely—you'll paste it into the app):
   ```bash
   openssl rand -hex 24
   ```
5. Deploy to Google Cloud Run (replace `YOUR_GENERATED_KEY`):
   ```bash
   gcloud run deploy crosspost-warrior-extractor \
     --source . \
     --region europe-west2 \
     --platform managed \
     --allow-unauthenticated \
     --memory 1Gi \
     --timeout 600 \
     --set-env-vars EXTRACTOR_API_KEY="YOUR_GENERATED_KEY",CW_MAX_FILESIZE=500M,CW_MAX_CONCURRENT_JOBS=2
   ```
   *(Note: `--allow-unauthenticated` lets the Android app reach HTTPS, while `EXTRACTOR_API_KEY` enforces real Bearer authentication inside FastAPI.)*
6. Copy the `https://...run.app` **Service URL** printed by `gcloud run deploy`.

## Verify Before Connecting
```bash
# 1. Public health check (must return "ok": true, "ffmpegAvailable": true, "authRequired": true)
curl -s https://YOUR-SERVICE-URL/health

# 2. Protected auth check without key (must return 401)
curl -i https://YOUR-SERVICE-URL/api/auth-check

# 3. Protected auth check with valid key (must return 200 {"ok":true,"authVerified":true})
curl -s -H "Authorization: Bearer YOUR_GENERATED_KEY" https://YOUR-SERVICE-URL/api/auth-check
```

## Connect Inside Crosspost Warrior
1. Open **Integrations → Connect Extractor Backend**.
2. Paste your exact **Cloud Run HTTPS URL** (never the Google AI Studio preview URL).
3. Paste your **`EXTRACTOR_API_KEY`** into **Bearer API Key** (never paste a Gemini API key here).
4. Tap **Save & Test**. Both values are encrypted locally with **Android Keystore (AES-256-GCM)**.

## Keeping `yt-dlp` Up to Date
Rebuild/redeploy from `backend/` periodically (`gcloud run deploy --source .`) so `pip` pulls the latest `yt-dlp>=2025.1.26` release.

## Troubleshooting
- **`503 EXTRACTOR_API_KEY is not configured`**: Redeploy with `--set-env-vars EXTRACTOR_API_KEY="..."`.
- **`401` / `403`**: The Bearer API Key in the app doesn't match `EXTRACTOR_API_KEY` on Cloud Run.
- **`422 Extraction failed`**: The source site may restrict extraction, require login, use DRM, or need a newer `yt-dlp` version.
- **`504 Timed out`**: Large videos may exceed `CW_EXTRACT_TIMEOUT_SEC` or Cloud Run `--timeout 600`.
