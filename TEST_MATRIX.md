# Test matrix

**Status terms:** `CI` means exercised by the checked-in workflow; `Manual` requires
an authorized device/provider; `Not implemented` identifies a missing product
capability. Do not treat successful compilation as a live Firebase test.

| Journey / risk | Automated coverage | Live/manual coverage and current status |
|---|---|---|
| Fresh install, sign-in screen, guest choice | No Compose instrumentation is run by the APK workflow | Manual: verify Google and guest entry on a device; real account picker remains Manual |
| Firebase project package / Web OAuth client | Workflow checks Gradle applicationId, `google-services.json`, generated `default_web_client_id`, and APK package | Firebase Console OAuth client/consent configuration remains Manual |
| Google account selection, multiple accounts, returning account | Auth failure classifier unit tests; account UI is not faked as successful auth | Manual: select each authorized account on a device with Play Services |
| Cancel picker / no account / provider unavailable | Cancellation and no-credential messages have unit tests; interactive cancellation is surfaced in the sign-in screen | Manual: device-specific Play Services and picker behavior |
| Invalid ID token, wrong client ID/SHA-1, disabled provider, consent test user | Firebase invalid-credential/user failure messages have unit tests | Manual: change one Firebase OAuth setting at a time; CI reports APK SHA-1/256 |
| Auth network failure, timeout, Firebase rejection | Timeout and Firebase error categories are handled; unit classifier tests cover representative errors | Manual: airplane mode, constrained network, invalid/disabled test user |
| Firebase profile initialization and session restore | Main activity gates workspace on ID-token and profile init; compilation/unit coverage | Manual: authorized Firebase user, server profile read/write, force-stop/restart, sign-out/re-login |
| App Check debug and production mode selection | Unit tests assert debug vs Play Integrity provider selection; debug builds can load/copy the SDK-generated token in API & Integrations without Logcat | Manual: register the device's token; verify production Play Integrity attestation/enforcement |
| AI live connection probe | Fake-client tests cover exact READY requirement, primary/fallback, cancellation, App Check and error responses | Manual: valid Firebase App Check + enabled provider; no live Firebase credentials in CI |
| AI quota, 403, 404, server, timeout, network | Pure exception classifier and fallback tests cover representative cases | Live HTTP/provider variants depend on service responses and project quota |
| AI metadata/captions/hashtags | Fake-client tests validate real structured metadata and reject missing fields | Manual: real metadata/caption generation with Firebase AI Logic |
| Research assistant / viral analysis | Repository uses a mockable generation client; returned text is not fabricated in failure path | Manual: live provider and real discovery result set |
| Firestore ownership/rules/offline/recovery | `firestore.test.js` contains rule cases but is not wired into CI and has no checked-in Node dependency manifest; Android profile code is unit/build tested only | Manual/emulator: install the Firestore emulator test dependencies, deploy rules to the configured named DB, then test signed-in per-user read/write and offline recovery |
| Library import and media inspection | Existing URL/format/approval unit tests | Manual: select a permitted local video, deny storage access, low storage, rotate, kill/restart |
| Direct link security | Existing URL tests cover HTTPS, private/metadata hosts, social watch pages, redirects and magic bytes | Manual: valid authorized media URL, real protected URL and backend outage |
| Backend extraction / FFmpeg | Backend source and Dockerfile are present; Android CI does not deploy backend | Manual: deploy with secure `EXTRACTOR_API_KEY`, then test real permitted source and FFmpeg availability |
| Batch approval / public publish | Existing unit tests exercise publishing approval and idempotency gates | Manual: verify real provider connection and actual remote publish result; never publish without explicit approval |
| Scheduled publishing | Scheduled timestamps are stored/rendered | Not implemented: no scheduler/worker triggers publication at the scheduled time |
| Analytics | Empty and populated snapshot UI are implemented | Manual: obtain actual API snapshots; no background metrics poller is implemented |
| Compose/navigation/runtime stability | No instrumentation tests are run by the APK workflow | AuthScreen, guest entry, back, rotation, process death, repeated requests and full signed-in navigation require manual device testing |
| APK, unit tests, lint | Workflow builds the checked-out source, runs unit tests, verifies package/OAuth client/signing certificate, uploads the APK and reports; lint is report-only | Requires Actions runner, configured Android SDK, and all four signing secrets; live auth/AI are intentionally excluded |

## Required manual acceptance before calling integrations operational

1. Configure Firebase OAuth SHA-1, Web client, Google provider, and consent-screen
   test user(s); install the exact artifact and complete Google sign-in.
2. Verify a cloud profile document and a sample metadata write/read under the signed
   in UID, then force-stop and restart to verify the same authenticated session.
3. Use **API & Integrations → Firebase App Check debug setup** to copy and register
   the device's debug token, then run Gemini Test Connection and a real
   metadata optimization. A successful CI build is not sufficient.
4. Configure provider credentials/scopes and test remote publishing only with an
   explicitly approved batch.
5. Test direct media imports and backend-required URLs only with content the tester
   owns or is authorized to access.
