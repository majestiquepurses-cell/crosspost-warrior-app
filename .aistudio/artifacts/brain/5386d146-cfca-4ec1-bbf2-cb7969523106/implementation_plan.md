# Crosspost Warrior

Crosspost Warrior is a native Android application built in Kotlin and Jetpack Compose for creators who import authorized videos, prepare and optimize them with Gemini AI, and manage multi-platform publishing to YouTube, Facebook Pages, and TikTok from a single mobile-first workspace. It is engineered specifically for smooth, memory-conscious performance on mid-range Android 14 devices like the Samsung Galaxy A52 (8 GB RAM).

## User Review & Critical Decisions

> [!IMPORTANT]
> The four key product and architectural choices below reflect your confirmed selections and govern the build. Please confirm this plan to begin Firebase provisioning and implementation.

- **Confirmed Decision 1 — Native Android Platform**: Build Crosspost Warrior natively in Kotlin and Jetpack Compose (Material 3) optimized for the Samsung Galaxy A52 running Android 14, with adaptive layout support (`NavigationRail` and fluid max widths) on larger screens and tablets. Because this workspace builds native Android APKs directly, React/PWA packaging is replaced with native Android installation and Android `SEND` share-intent support.
- **Confirmed Decision 2 — Firebase Backend & AI Logic**: Use Firebase Authentication (Google Sign-In via Jetpack Credential Manager), Cloud Firestore (multi-user isolated cloud persistence for metadata, batches, publishing jobs, integrations status, analytics, research, and logs), and Firebase AI Logic (`Firebase.ai` protected by App Check) for all Gemini AI Studio features. Large video files stay on-device via persistent content URIs and app-private storage—never uploaded into Firestore documents.
- **Confirmed Decision 3 — Real Social Platform API Clients**: Implement independent, production-structured Retrofit/OkHttp integration modules for **YouTube Data API v3** (resumable `videos.insert`), **Meta Graph API** (Facebook Page video and Reels publishing via `/{page_id}/video_reels`), and **TikTok Content Posting API v2** (creator info query, Direct Post `/v2/post/publish/video/init/`, and Inbox Draft `/v2/post/publish/inbox/video/init/` fallback). Each service exposes real OAuth 2.0 authorization with CSRF `state` verification, token lifecycle management, connection testing, clear credential setup instructions, and honest status reporting—no connection is ever marked active until an authenticated API check succeeds.
- **Confirmed Decision 4 — Mobile Navigation Structure**: Organize all 10 sections behind a **compact 5-tab bottom navigation bar** plus a **More hub sheet/screen** so primary daily actions remain one thumb-tap away without crowding the bottom bar:
  - *Primary Bottom Tabs (5)*: **Dashboard**, **Library**, **AI Studio**, **Batch**, **More**
  - *Inside More Hub*: **Video Editor**, **Publishing Center** (Queue & Calendar), **Analytics**, **Research Center**, **Integrations**, and **Settings**.

> [!NOTE]
> **Platform Approval & Developer Credentials**: Because YouTube, Meta, and TikTok require your own registered developer apps (and Meta App Review / TikTok Direct Post audit for public posting), the app ships with complete OAuth/API client pipelines and an in-app Integration Management Center to enter or manage your Client IDs, redirect URIs, and scopes securely using Android Keystore-backed encrypted storage. Gemini AI Studio runs natively through Firebase AI Logic with no manual API key required once Firebase provisioning completes.

---

## 1. Overview & Core Concept

- **What It Does**: Unifies the entire creator distribution pipeline—zero-permission video import, on-device inspection and preparation, Gemini-powered platform-tailored metadata generation, batch review with mandatory public-publish approval, independent multi-platform upload execution with resumable recovery, publishing calendar, real-source analytics, content research, and self-improvement proposals.
- **Target Audience / Persona**: Solo video creators, educators, and social media operators working primarily from Android phones (such as the Samsung Galaxy A52) who want one disciplined cockpit to repurpose authorized content across YouTube, Facebook Pages, and TikTok without juggling three separate apps or risking accidental public posts.
- **Key Value**: Cuts manual metadata rewriting and cross-posting errors through structured batch automation (`BATCH` autonomy default, `OPTIMIZE` AI involvement default) while enforcing explicit creator sign-off before anything goes live.

---

## 2. User Experience & Visual Design

### Key User Flows

1. **First Launch & Authentication**: User sees a sleek obsidian sign-in screen explaining Crosspost Warrior's workspace and taps **Sign in with Google** (Jetpack Credential Manager). Existing sessions auto-restore silently. Once authenticated, all data streams strictly under the user's isolated Cloud Firestore workspace.
2. **Import & Inspect Video (Zero-Permission Flow)**: From Library or Quick Actions, user imports via the Android Photo Picker (`PickVisualMedia`), system document picker, Android share sheet (`ACTION_SEND`), or a validated direct HTTPS video URL (with SSRF protection blocking private/local IP ranges). A mandatory rights confirmation toggle verifies ownership/permission before saving. `MediaMetadataRetriever` extracts real resolution, duration, MIME format, aspect ratio, file size, and thumbnail preview.
3. **Prepare Video (Video Editor)**: User selects an imported video to preview playback, inspect portrait/landscape/square framing, pick a custom thumbnail frame, configure start/end trim range, choose crop/aspect preset and quality/export preset (balanced for 8 GB RAM and thermal safety), and verify output metadata before saving the prepared variant.
4. **Optimize with Gemini AI Studio**: User selects a video and generates structured, platform-specific metadata via Firebase AI Logic: multiple non-clickbait titles, keyword-rich descriptions, relevant hashtags, short/long captions by tone, subject/audience/category analysis, and an explainable quality score across title clarity, description relevance, keywords, audience fit, and completeness. User can edit, regenerate, and approve each platform's copy individually.
5. **Batch Review & Explicit Approval**: User multi-selects videos in Library or Batch Center, chooses target platforms (YouTube, Facebook Page, TikTok), attaches prepared metadata packages, and inspects a full preview across every destination. The batch starts in `READY_FOR_REVIEW`; public publishing is strictly blocked until the user explicitly approves (`APPROVED`), preventing unintended live posts.
6. **Upload, Verify & Recover**: Once approved, the Publishing Engine executes each destination independently (resumable session tracking, chunk upload progress, duplicate-post idempotency keys, exponential backoff on 429/503, and independent failure isolation). If a platform returns auth expiry (`AUTH_REQUIRED`), review requirement (`REVIEW_REQUIRED`), or failure (`FAILED`), the user can fix credentials and retry *only* the failed destination without re-uploading succeeded platforms.
7. **Calendar, Analytics & Research**: Users schedule approved posts via platform scheduling (where supported) or local app-side reminders with explicit timezone display, inspect real collected metrics with source and last-updated timestamps (never invented numbers), research topics/keywords/ideas saved to Firestore, and review structured AI Improvement Proposals (problem, proposed change, benefit, risks, testing steps, approve/dismiss).

### Visual Identity & Theme

- **Aesthetic Direction**: **Obsidian Studio Precision** — a refined, high-contrast dark creator command center inspired by professional broadcast suites and mobile editing consoles. Calm, dense-yet-breathable information hierarchy built for AMOLED displays like the Samsung Galaxy A52.
- **Color Palette & Mood**: Deep charcoal and obsidian surfaces layered with subtle luminance separation, energized by electric blue primary controls and violet AI accents, plus crisp semantic status hues:
  - Canvas background: `#0A0C10` (deep obsidian charcoal)
  - Elevated card surface: `#12161E` / `#181D27` (stacked dark slate layers with hairline borders `#252C3A`)
  - Primary electric blue accent: `#3B82F6` (soft glow container `#172554`)
  - Secondary violet AI accent: `#8B5CF6` (AI Studio highlights, quality gauges, smart proposals)
  - Status indicators: Emerald `#10B981` (Published / Connected), Amber `#F59E0B` (Pending / Auth Needed / Draft Uploaded), Coral Red `#EF4444` (Failed / Blocked), Slate `#94A3B8` (Secondary copy & metadata)
- **Typography & Hierarchy**: Pair a sharp, geometric display font (**Space Grotesk** bundled locally in `res/font/`) for section headers, KPI counters, and status badges with a crisp, highly legible body font (**Inter** bundled locally in `res/font/`). Use tabular numerals on metrics, upload progress percentages, durations, and file sizes so live progress stays rock steady.
- **Component Styling & Layout**: Rounded Material 3 cards (`16.dp`–`20.dp` corners), tonal surface contrast instead of heavy drop shadows, full-bleed `enableEdgeToEdge()` with safe status/navigation bar insets, `48.dp × 48.dp` minimum touch targets on every icon button, filter chip, and stepper, and custom subtle dark radial atmosphere accents on Dashboard and AI Studio hero headers.

### Interactive Feedback & Motion

- Smooth spring-based transitions (`spring()`) and subtle `AnimatedVisibility` reveals under 300ms for sheet openings, batch selection bars, and AI streaming output.
- Real-time streaming indicators in Gemini AI Studio so titles and analyses populate progressively without blank waits.
- Polished empty states with meaningful iconography and direct next-step actions across Library, Batch Center, Analytics, and Publishing Calendar (never blank screens or fabricated sample analytics).
- Confirmation dialogs and snackbar/toast feedback for destructive actions, rights confirmations, connection test results, and approval gates.

---

## 3. Key Product Decisions & Trade-Offs

- **Decision 1 — Hybrid Local Media + Cloud Metadata Storage**
  - *Chosen Approach*: Keep raw video binaries strictly on-device (via Android Photo Picker URIs with persistable grants and app-private cache/export files) while storing all structured metadata, thumbnails (small compressed previews), batches, jobs, analytics snapshots, research items, and logs in Cloud Firestore.
  - *Why*: Protects Firestore document limits, avoids massive upload bandwidth on mobile data, respects Galaxy A52 RAM/storage limits, and ensures user-authored records sync durably across sessions.
  - *Alternatives Considered*: Uploading raw videos to Firebase Storage (not provisioned by this environment and prohibitively slow/costly for multi-hundred-MB mobile clips); Room-only storage (loses cloud persistence and multi-session sync).

- **Decision 2 — Firebase AI Logic (`Firebase.ai`) Over Direct API Keys**
  - *Chosen Approach*: Route every Gemini AI Studio call through Firebase AI Logic with App Check (`gemini-4-hydrogen` with `ThinkingLevel.LOW` primary, automatic failover to `gemini-3.5-flash-lite` with `ThinkingLevel.MINIMAL` on transient 429/503/timeout errors).
  - *Why*: Zero client-side API keys bundled in the APK, native App Check protection, structured JSON schema enforcement (`Schema.obj`), streaming support, and transparent error reporting (real failures surface cleanly rather than silently inventing fake AI text).
  - *Alternatives Considered*: Hardcoded `GEMINI_API_KEY` or REST calls in Android source code (insecure and explicitly discouraged when Firebase AI Logic is available).

- **Decision 3 — Android Keystore-Backed Token Vault & Honest API Connectors**
  - *Chosen Approach*: Store platform OAuth client configuration and access/refresh tokens encrypted via Android Keystore (`AES/GCM/NoPadding`) + DataStore Preferences. Launch OAuth 2.0 via Custom Tabs / system browser with PKCE and cryptographic `state` validation routed back to a registered custom redirect URI scheme.
  - *Why*: Prevents plaintext credential storage on device, meets OAuth security standards for mobile clients, and cleanly separates unconfigured platforms from connected accounts.
  - *Alternatives Considered*: Plaintext `SharedPreferences` (insecure); mock "Connected" toggles (violates the core requirement never to pretend unconnected APIs work).

- **Decision 4 — Explicit Two-Stage Batch Publishing Engine**
  - *Chosen Approach*: Enforce a strict state machine (`QUEUED` → `PROCESSING` → `READY_FOR_REVIEW` → `APPROVED` → `UPLOADING` → `PROCESSING_ON_PLATFORM` → `PUBLISHED` / `DRAFT_UPLOADED` / `FAILED` / `AUTH_REQUIRED` / `REVIEW_REQUIRED`) with WorkManager/coroutine-safe retry logic and per-destination idempotency keys.
  - *Why*: Protects creators from accidental public posts, keeps TikTok Direct Post vs. Inbox Draft differences transparent, and isolates partial platform failures so successful uploads are never duplicated.

- **Decision 5 — Safe URL Import & Input Hardening**
  - *Chosen Approach*: Validate imported URLs strictly for `https://`, resolve DNS prior to connection and reject loopback, link-local, RFC 1918 private, and multicast IP ranges (preventing SSRF/DNS rebinding), enforce MIME allowlisting (`video/mp4`, `video/webm`, `video/quicktime`) and configurable max file size limits.
  - *Why*: Keeps direct URL importing resilient and secure against malicious redirects or oversized payloads on an 8 GB device.

---

## 4. Technical Architecture & Data Strategy *(Technical Reference)*

### Architecture & Component Diagram

```text
┌────────────────────────────────────────────────────────────────────────┐
│                    Crosspost Warrior (Android / Compose)               │
│  MainActivity (enableEdgeToEdge, App Check, Share Intent Receiver)     │
│  Auth Gate: Credential Manager Google Sign-In  ──►  key(uid) Workspace │
└─────────────────────────────────┬──────────────────────────────────────┘
                                  │
       ┌──────────────────────────┼──────────────────────────┐
       ▼                          ▼                          ▼
┌──────────────────┐   ┌─────────────────────┐   ┌───────────────────────┐
│  5-Tab + More UI │   │  State & ViewModels │   │  On-Device Media &    │
│  • Dashboard     │◄──┤  • Library / Editor │   │  Security Engine      │
│  • Library       │   │  • AI Studio        │   │  • Photo Picker / SAF │
│  • AI Studio     │   │  • Batch / Publish  │   │  • MediaMetadata      │
│  • Batch Center  │   │  • Integrations     │   │  • Trim/Export Presets│
│  • More Hub:     │   │  • Analytics        │   │  • Android Keystore   │
│    Editor, Queue,│   │  • Research/Improve │   │    AES-GCM Token Vault│
│    Analytics,    │   │  • Settings         │   │  • Safe URL Validator │
│    Research,     │   └──────────┬──────────┘   └───────────────────────┘
│    Integrations, │              │
│    Settings      │              │
└──────────────────┘              ▼
       ┌──────────────────────────┴──────────────────────────────────────┐
       │                       Repository Layer                          │
       ├──────────────────────────┬──────────────────────┬───────────────┤
       ▼                          ▼                      ▼
┌──────────────────┐   ┌─────────────────────┐   ┌───────────────────────┐
│ Firebase Cloud   │   │ Firebase AI Logic   │   │ Platform API Clients  │
│ Firestore        │   │ (Gemini + AppCheck) │   │ (Retrofit + OkHttp)   │
│ Scoped under     │   │ • gemini-4-hydrogen │   │ • YouTube Data v3     │
│ users/{uid}/...  │   │   (LOW) primary     │   │   (Resumable Upload)  │
│ Strict rules +   │   │ • gemini-3.5-flash- │   │ • Meta Graph API      │
│ serverTimestamp  │   │   lite fallback     │   │   (Page Video/Reels)  │
│                  │   │ • Structured JSON   │   │ • TikTok v2 API       │
│                  │   │   responseSchema    │   │   (Direct + Draft)    │
└──────────────────┘   └─────────────────────┘   └───────────────────────┘
```

### Data Model & State (Cloud Firestore, Isolated per `users/{uid}`)

All user-authored records live under `users/{uid}/...` protected by zero-trust Firestore security rules verifying `request.auth != null && request.auth.uid == uid`, strict field validation, and server timestamps:

- **`users/{uid}`**: Account profile metadata, autonomy preference (`BATCH` default), AI involvement mode (`OPTIMIZE` default), default quality/export preset, storage cap, timezone preference, notification settings.
- **`videos/{videoId}`**: Title, filename, local content URI, thumbnail data/path reference, duration ms, width/height, aspect ratio (`PORTRAIT` / `LANDSCAPE` / `SQUARE`), MIME format, file size bytes, SHA-256 fingerprint (duplicate detection), category, tags, rights confirmation flag & timestamp, processing status, publishing status, trim bounds, export preset, and creation/update server timestamps.
- **`metadataPackages/{packageId}`**: Linked `videoId`, platform (`YOUTUBE`, `FACEBOOK`, `TIKTOK`), AI-generated vs. user-edited title, description, hashtags, short/long captions, tone, audience analysis, quality score breakdown (title, description, keywords, audience, completeness) with explanations, source indicator (`GEMINI_AI_LOGIC` vs. `USER_AUTHORED`), and approval flag.
- **`batches/{batchId}`**: Name, selected `videoId` list, selected platforms, batch state (`QUEUED` through `PUBLISHED`/`FAILED`/`AUTH_REQUIRED`/`REVIEW_REQUIRED`), explicit approval flag, approver UID & timestamp, progress counters, timestamps.
- **`publishingJobs/{jobId}`**: Linked `batchId`, `videoId`, `platform`, idempotency key (prevents duplicates), upload state, bytes uploaded / total bytes, resumable session URI (transient local reference only when sensitive), remote platform video/post ID, published URL, scheduled time + timezone, retry count, last error message, and verification timestamp.
- **`platformConnections/{platform}`**: Connection status (`DISCONNECTED`, `CONFIGURED_NOT_TESTED`, `CONNECTED`, `AUTH_REQUIRED`, `ERROR`, `REQUIRES_APPROVAL`), account/channel/page display name, granted scopes list, required permissions checklist, last verified timestamp, last error detail, and capability flags (e.g., TikTok Direct Post vs. Inbox Draft mode). *Secret tokens themselves remain encrypted locally in the Android Keystore vault—never stored in plaintext in Firestore.*
- **`analyticsSnapshots/{snapshotId}`**: Linked `platform`, optional `videoId`, views, likes, comments, shares, engagement rate, watch time seconds, retention (nullable when API omits it), source endpoint label, and `fetchedAt` timestamp.
- **`researchItems/{itemId}`**: Type (`KEYWORD`, `TOPIC`, `IDEA`, `TREND`), title, notes, platform tags, saved status, target publish date, source reference, timestamp.
- **`improvementProposals/{proposalId}`**: Problem identified, proposed change, expected benefit, risks, testing procedure, target metric/platform, status (`PENDING`, `APPROVED`, `DISMISSED`), generated by Gemini from real historical analytics or manual audit.
- **`activityLogs/{logId}`**: Timestamped audit trail of imports, processing runs, AI optimizations, OAuth checks, approvals, upload attempts, and errors.

### Interactive Component & State Mapping

- **Dashboard**: Aggregates live Firestore streams (`videos`, `batches`, `publishingJobs`, `platformConnections`, `analyticsSnapshots`, `improvementProposals`) into real KPI cards (zero fabricated metrics), platform connection pills, active batch progress card, recent publications, activity timeline, performance sparkline/bar charts, and one-tap Quick Actions (Import Video, Open AI Studio, New Batch, Integrations).
- **Video Library**: Multi-select toggle, instant search bar, status/aspect/category filter chips, sort selector (newest, size, duration, title), duplicate SHA-256 badge indicator, rename/edit metadata sheet, delete confirmation dialog, and Photo Picker / Document Picker / Safe HTTPS URL import sheet with mandatory rights checkbox.
- **Video Editor**: Embedded `VideoView`/`Player` preview, frame scrub slider for thumbnail extraction via `MediaMetadataRetriever`, dual-thumb trim range slider, aspect ratio & crop preset selector (`9:16`, `16:9`, `1:1`), quality/bitrate export preset selector optimized for Galaxy A52 RAM limits, output validation summary, and Save Prepared Copy action.
- **AI Studio**: Video selector, tone/platform selector, streaming Gemini generation buttons (**Titles**, **Descriptions**, **Hashtags**, **Captions**, **Full Video Analysis & Quality Score**), side-by-side platform tabs (YouTube / Facebook / TikTok), editable text fields with character counters respecting platform limits, quality score meter with itemized rationale, explicit Gemini vs. User-Edited provenance badge, and **Approve Metadata** action.
- **Batch Center**: Multi-video + multi-platform builder, per-video metadata attachment preview, strict **Approve Batch for Publishing** gate dialog summarizing every destination and privacy setting, live upload progress bars per job, **Retry Failed Only** button (never re-uploads succeeded destinations), and full status filter chips.
- **Publishing Center**: Tabbed **Queue**, **Calendar** (monthly/day agenda view with explicit timezone header), **Scheduled**, **Drafts**, **Published**, and **Failed** lists; displays remote IDs, published URLs (openable externally), and verification state.
- **Analytics**: Platform comparison charts, category breakdown, publishing frequency chart, best-performing videos list, real-data source badge + last-updated timestamp, and explicit empty/unconnected guidance whenever live API metrics are unavailable.
- **Research Center**: Keyword/topic/idea creator form, searchable saved topic library, content calendar assignment, research history log, and optional Gemini brainstorm assistant powered by Firebase AI Logic.
- **Integrations**: Service cards for **YouTube**, **Facebook Pages**, **TikTok**, and **Gemini (Firebase AI Logic)** showing honest status, Connect / Disconnect / Test Connection actions, OAuth Client ID & Redirect URI configuration dialog, granted scopes & review requirements checklist, step-by-step developer console setup guide, and expandable raw error diagnostics.
- **Settings**: Account sign-in/sign-out control, AI involvement selector (`OPTIMIZE` default), Autonomy mode selector (`BATCH` default, public publish approval lock), video export quality & RAM budget preferences, local storage cache usage & clear tool, timezone setting, notification preferences, privacy summary, and JSON metadata backup/export (via Android SAF).

### External Platform Integration Details

| Service | Official Endpoint / Flow | Required Scopes / Mode | Auth & Verification Behavior |
| :--- | :--- | :--- | :--- |
| **YouTube** | `POST https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status` | `youtube.upload` (least privilege) + optional `youtube.readonly` for channel info & stats | OAuth 2.0 + PKCE; fetches `channels.list?mine=true` to verify before marking `CONNECTED` |
| **Facebook Pages** | `POST https://graph.facebook.com/v21.0/{page_id}/video_reels` (init/publish) + `rupload.facebook.com` binary upload | `pages_show_list`, `pages_read_engagement`, `pages_manage_posts` (`CREATE_CONTENT` task) | OAuth 2.0 Page selection; exchanges for Page Access Token & validates `/{page_id}` before marking `CONNECTED` |
| **TikTok** | `POST /v2/post/creator_info/query/`, `POST /v2/post/publish/video/init/` (Direct), `POST /v2/post/publish/inbox/video/init/` (Draft) | `video.publish` (Direct Post, audited apps) or `video.upload` (Inbox Draft fallback) | OAuth 2.0; checks creator info & privacy levels; transparently switches to Draft/Inbox mode if Direct Post is unavailable |
| **Gemini AI** | Firebase AI Logic (`Firebase.ai`) via App Check | No API key required; backend provisioned via Firebase AI Logic | Verified on live generation request; transparent error propagation if App Check or network fails |

### Quality Assurance & Honest Status Verification Plan

- Write automated unit tests (JUnit + Robolectric) covering URL SSRF validator, duplicate SHA-256 detection, batch state machine & explicit approval guard, idempotency key deduplication, retry-failed-only isolation, and JSON metadata serialization.
- Test Firestore security rules locally against unauthenticated denial, cross-user isolation, and valid entity payloads.
- Verify clean compilation via `compile_applet`, verify `app/src/main/` contains zero hardcoded secrets or prohibited auth fallbacks, and verify the adaptive launcher icon, typography, and edge-to-edge layouts.
- Deliver an honest implementation report classifying every required feature as `IMPLEMENTED AND TESTED`, `IMPLEMENTED BUT NOT AUTHENTICATED`, `REQUIRES DEVELOPER APPROVAL`, or `NOT IMPLEMENTED`.
