# Crosspost Warrior feature implementation audit

This audit distinguishes code paths present in the repository from services that
require Firebase, platform credentials, user approval, or a separately deployed
backend. CI compilation is not proof of a live provider integration.

| Area | Source implementation | Current limitation / verification boundary |
|---|---|---|
| Launch and navigation | Kotlin/Jetpack Compose `MainActivity` and `AppWorkspace`; Firebase auth listener and guest route | Cloud route now waits for an ID token and Firestore profile initialization. Device process-death, slow-network, and live Firebase cases need device testing. |
| Google authentication | Credential Manager Google ID token, Firebase `signInWithCredential`, session token check, profile bootstrap | Requires exact application ID, Web OAuth client, a registered signer SHA-1, Google provider enabled, consent-screen account approval, and network. CI can validate config identity but cannot select a real account. |
| Dashboard | Live ViewModel state for jobs, videos, and service connections | Depends on Firestore for signed-in cloud state; guest state is local and is not cloud sync. |
| Discover / research | Live YouTube Data API, public Reddit JSON, and Google Trends RSS implementations; other source-specific API hooks and restrictions are labeled | TikTok/Instagram/Facebook/X/Vimeo/Pinterest discovery is restricted, approval-dependent, or requires credentials/backend access. No public scraping bypass is implemented. |
| Content library | Search/filter and metadata persistence; media inspection and duplicate hashing | Cloud records contain local device URIs, not uploaded media blobs. Guest data is in-memory state and is not durable across process death. |
| Direct video URLs | HTTPS validation, redirect/DNS checks, size/MIME/magic-byte validation, local save | Works only for permitted direct media URLs and required storage access. Social/watch pages are not direct media URLs. |
| Social video extraction | Companion FastAPI `yt-dlp` backend; queue, status, retry/resume/cancel; FFmpeg merging in backend | Requires deploying backend, HTTPS endpoint, configured bearer key, and source access. Backend is not deployed by Android CI. |
| Video editing | Editor UI and media metadata/trim/export-preset state | This is not a full on-device FFmpeg renderer; export/transcode capabilities are limited to implemented media operations. |
| AI Studio | Firebase AI Logic generation for metadata, captions, hashtags, and scores; strict field validation; retry UI | Requires Firebase AI Logic/Gemini provider enabled and a valid App Check token. No live request can be validated without Firebase Console/device access. |
| Research assistant / viral analysis | Gemini prompts use actual loaded discovery/library records and do not synthesize video metrics | AI requires working Firebase AI Logic; grounded research requires live discovery results. |
| Batch / approval | Batch records, jobs, explicit approval flag, and publishing engine refuse unapproved public publish | Scheduled timestamps are persisted/displayed only; there is no background scheduler/worker that publishes them at that time. |
| Publishing integrations | API upload code exists for YouTube, Facebook Pages, and TikTok; upload responses determine job state | Requires platform OAuth/access tokens, valid permissions, app review/approval and, where required, a secure OAuth code-exchange/refresh backend. The in-app OAuth callback validates state but does not exchange authorization codes itself. |
| Analytics | Renders persisted source-attributed snapshots and published-job counts | No background metric polling/refresh worker is present. Empty state is honest; connected metrics require working provider APIs and stored snapshots. |
| Integrations/settings | Encrypted local credential vault, connection tests and health state | Providers without valid credentials or approvals remain disconnected/restricted. Firebase database and App Check settings are external project state. |

## Key defects fixed in this change

- Replaced unsupported Gemini model identifiers with supported stable model IDs
  (`gemini-2.5-flash` and `gemini-2.5-flash-lite`) and explicitly selected the
  Firebase AI Logic Google AI backend.
- Gemini connection status now requires the real endpoint to return exactly
  `READY`; quota/App Check/configuration failures are not disguised as successful
  connectivity or retried blindly.
- Structured generation rejects absent required fields, malformed JSON, and invalid
  scores rather than displaying source-title/default/fabricated fallback values.
- Google sign-in now verifies Firebase's current user and ID token, initializes the
  signed-in profile, logs categorized failures, and gates cloud navigation until
  profile bootstrap succeeds.
- Debug App Check no longer accepts/injects tokens from launch intents. Debug uses
  the SDK debug provider; release uses Play Integrity.
- CI validates the generated Web OAuth client and APK package, reports signer
  fingerprints, consumes an optional stable keystore secret, and runs emulator tests.

## External acceptance still required

See `FIREBASE_SETUP_CHECKLIST.md`. The checked-in Firebase project and rules can be
inspected, but this session cannot verify live project settings, add OAuth
fingerprints, register App Check tokens, create/verify the named Firestore database,
or set repository Actions secrets.
