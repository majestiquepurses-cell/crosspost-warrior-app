# Firebase and Google sign-in setup

The application ID is `com.aistudio.crosspostwarrior.xqvmtk`. `app/google-services.json`
currently targets Firebase project `gen-lang-client-0170959296`. The repository does
not have Firebase Console access, so service enablement, registered fingerprints,
App Check enforcement, and the named Firestore database must be verified by a
project administrator.

## Google Authentication

- [ ] In Firebase Console, confirm **Authentication → Sign-in method → Google** is enabled.
- [ ] Confirm the Google Cloud OAuth consent screen is configured. If it is in
  Testing mode, add each test account to the approved test-user list.
- [ ] In Google Cloud credentials, retain the Web application OAuth client referenced
  by `default_web_client_id` in the generated Android resources. CI verifies it
  matches the type-3 Web client in `google-services.json`.
- [ ] Confirm an Android OAuth client exists for package
  `com.aistudio.crosspostwarrior.xqvmtk`.
- [ ] Keep the Firebase Android API key restricted to the Android application
  identity/SHA-1 where supported. This client API key is not a substitute for an
  OAuth credential or secret.
- [ ] GitHub secret scanning currently reports the existing Android API key in
  `app/google-services.json` as publicly exposed. This key is part of client
  Firebase configuration, not a private OAuth/Gemini credential, but an
  administrator must confirm its API and Android-app restrictions immediately;
  rotate it if it is unrestricted or shows abuse. Do not copy it into logs or
  documentation.
- [ ] The currently checked-in Android OAuth client lists SHA-1
  `E2:F9:A4:3C:BA:41:3C:F2:7E:0C:35:2A:27:CE:39:7A:64:46:67:30`
  (`e2f9a43cba413cf27e0c352a27ce397a64466730`). This is the existing Firebase
  registration, **not** proof that a CI-installed APK is signed with that key.
- [ ] Open the latest successful APK workflow summary and compare its printed APK
  SHA-1 and SHA-256 with Firebase Console → Project settings → Your apps →
  Android app → SHA certificate fingerprints. Register the actual APK SHA-1 and
  SHA-256 there. Download the updated `google-services.json` if Firebase creates
  or changes the OAuth client configuration.
- [ ] A SHA mismatch or incorrect Web client commonly surfaces as an invalid
  credential after the account picker. Provider disabled, unapproved consent-screen
  users, unavailable Play Services, and connectivity failures have separate error
  categories in the app diagnostics.

## Stable CI debug signing key

The workflow accepts one private keystore through GitHub Actions secrets. Never
commit the keystore or put its passwords in Gradle files, `.env`, or workflow YAML.
Generate a private debug key locally (use a strong password when `keytool` prompts).
CI imports it into the expected `debug.keystore` using alias `androiddebugkey` and
store/key password `android`:

```sh
keytool -genkeypair -v \
  -keystore crosspost-warrior-ci-debug.keystore \
  -alias androiddebugkey \
  -keyalg RSA -keysize 2048 -validity 10000
base64 < crosspost-warrior-ci-debug.keystore | tr -d '\n'
```

In the repository's **Settings → Secrets and variables → Actions**, add:

- `ANDROID_DEBUG_KEYSTORE_BASE64`: the base64 output above.
- `ANDROID_DEBUG_KEYSTORE_PASSWORD`: the store password used when generating it.
- `ANDROID_DEBUG_KEY_ALIAS`: `androiddebugkey` (or the alias used to create the key).
- `ANDROID_DEBUG_KEY_PASSWORD`: that key's password.

Alternatively, with `gh` authenticated and repository secret-write permission:

```sh
base64 < crosspost-warrior-ci-debug.keystore | tr -d '\n' |
  gh secret set ANDROID_DEBUG_KEYSTORE_BASE64 -R majestiquepurses-cell/crosspost-warrior-app
```

Set the other three secrets through the GitHub Actions secret settings page (or
pipe each value to its matching `gh secret set` command).

The workflow validates the keystore, imports it into the exact format expected by
Gradle, signs the debug APK, and prints the APK certificate fingerprints. The
workflow fails if any of the four secrets is absent; it never falls back to a
runner-local key. The current CI session cannot read or set repository Actions
secrets.

## Firebase App Check

- [ ] In Firebase Console → App Check, select the Android app with the exact package
  `com.aistudio.crosspostwarrior.xqvmtk`.
- [ ] For debug builds, open **API & Integrations** → **Firebase App Check debug
  setup** → **Load this device's token**, then copy the token into the app's
  Firebase App Check debug-token list in Console. This avoids needing Android
  Studio/Logcat. The in-app action is debug-build-only; do not share the token,
  add it to source, CI output, or a commit.
- [ ] A missing or unregistered debug token normally causes an App Check rejection
  when an enforced Firebase product is called. Register the newly generated token,
  reinstall only if needed, and retry **Integrations → Gemini → Test Connection**.
- [ ] For production builds, the app installs the Play Integrity provider. Register
  the app's signing certificate(s), link the Google Play project as required, and
  configure Play Integrity/API access before enforcing App Check.
- [ ] Enable App Check enforcement only after debug and production clients have been
  registered and verified. CI does not contain a debug token and does not prove a
  live App Check request is accepted.

## Firebase AI Logic / Gemini

- [ ] In Firebase Console, enable Firebase AI Logic and configure the Gemini Developer
  API provider for this Firebase project.
- [ ] Confirm the Google AI API has quota/billing settings appropriate for the
  project. Do not add a Gemini API key to the Android application.
- [ ] Ensure the current debug build's App Check token is registered before enabling
  enforcement for Firebase AI Logic.
- [ ] Install the APK and run **Integrations → Gemini → Test Connection**. A
  successful result requires the real model endpoint to return exactly `READY`;
  a compile or APK build is not an AI connectivity test.
- [ ] For diagnostics, distinguish App Check rejection, project/provider setup,
  model unavailable, quota, network/timeout, and invalid structured output messages.

## Firestore

- [ ] Create/verify the named database configured by
  `firestore_database_id` in `app/src/main/res/values/firebase_applet_config.xml`
  in Firebase project `gen-lang-client-0170959296`. The app does not use the
  default database ID.
- [ ] Deploy `firestore.rules` to that exact named database. The checked-in Firebase
  CLI config associates the rules file with the same database ID.
- [ ] Verify Authenticated users can create and read only their own
  `users/{uid}/...` documents. Guest mode is local state and is not cloud sync.
- [ ] Run a signed-in profile initialization and a video metadata create/read cycle
  on a device with a registered App Check token. Offline/local success is not proof
  of a Firestore write.

## Manual device acceptance

CI checks generated OAuth client configuration, package identity, APK signer
fingerprints, and unit tests. Lint is report-only; the workflow does not run
emulator UI tests. It cannot perform interactive Google account selection or access
private Firebase Console settings. Manually test sign-in, session restart,
sign-out/re-login, App Check, profile sync, and a real Gemini test on a device/account
authorized in the project's OAuth consent-screen configuration.
