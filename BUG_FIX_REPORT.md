# Runtime repair report

## Findings and changes

1. **Google sign-in stopped at account selection / cloud state could race auth.**
   The flow passed Credential Manager's ID token directly to Firebase but did not
   verify the resulting Firebase user/token or bootstrap Firestore before success.
   Authentication failures were mostly reduced to `localizedMessage`, and auto
   sign-in failures were silently discarded. The flow now validates current UID and
   ID token, initializes the user profile, distinguishes cancellation/no account/
   timeout/Firebase error categories, logs exception class and Firebase error code,
   and only signals success after bootstrap. MainActivity gates the authenticated
   workspace on profile initialization and exposes Retry/Sign out when it fails.

2. **Google account picker could still fail even with a valid source configuration.**
   The app ID and checked-in `google-services.json` package match, and Google
   Services declares a Web OAuth client. The JSON's Android OAuth entry is pinned
   to SHA-1
   `E2:F9:A4:3C:BA:41:3C:F2:7E:0C:35:2A:27:CE:39:7A:64:46:67:30`, while previous
   GitHub-hosted debug builds used runner-generated keys. CI now supports one stable
   private keystore via GitHub Actions secrets and prints the **actual APK** SHA-1
   and SHA-256. The project's current GitHub App session cannot read/write Actions
   secrets; until the four secrets are set, CI warns and the signer is runner-local.
   Firebase Console must register the exact SHA-1 reported for the chosen stable key.

3. **Firebase AI Logic could use nonexistent/unavailable model identifiers.**
   `gemini-4-hydrogen` and `gemini-3.5-flash-lite` were configured. The repository
   now uses `gemini-2.5-flash` with `gemini-2.5-flash-lite` fallback and explicitly
   selects the Google AI Logic backend. AI failures have actionable categories;
   fallback is limited to network, timeout, server, and model-unavailable errors.
   Connection testing only returns success for the live exact `READY` probe. JSON
   generation now rejects malformed/incomplete responses rather than substituting
   defaults.

4. **App Check setup was not suitable for Android production.**
   Debug App Check tokens were injected from an Intent into Firebase's internal
   SharedPreferences key. That brittle path is removed. Debug uses the supported
   SDK debug provider; release installs Play Integrity. The debug token is
   SDK-generated and must be registered manually; it is never stored in repository
   source or CI.

5. **Existing test/platform configuration mismatches.**
   The project now targets compile/target API 36, while Robolectric tests use API
   35 supported by the pinned Robolectric release. CI runs unit tests, lint and
   API 35 emulator Compose instrumentation tests and uploads test reports.

## Verification state

- Auth/AI/App Check behavior has focused mock/failure-classifier tests added.
- Compose instrumentation covers the fresh auth screen and guest-selection callback.
- CI validates package identity, generated OAuth Web client ID, APK signer and
  installable APK; it does not contain Google user credentials or an App Check
  debug token.
- **Live Google sign-in, Firebase profile sync, App Check acceptance, and Gemini
  generation are not verifiable from repository CI.** They require the Firebase
  Console steps and manual device test in `FIREBASE_SETUP_CHECKLIST.md`.
- Scheduled publishing and background analytics polling remain unimplemented.
- Social OAuth code callbacks are state-validated but token exchange requires a
  secure configured backend; platform API approval and credentials are external.
