# Crosspost Warrior

Native Android app built with Kotlin and Jetpack Compose, with a companion FastAPI
extractor backend in `backend/`.

## Build a debug APK

The **Android debug APK** GitHub Actions workflow builds the checked-out project
sources when Android sources/build files or the workflow change. It can also be
started manually from the repository's **Actions** tab. A successful run publishes
the installable `crosspost-warrior-debug-apk` artifact; failed runs upload the
Gradle build log. Configure all four `ANDROID_DEBUG_*` Actions secrets described
in [FIREBASE_SETUP_CHECKLIST.md](FIREBASE_SETUP_CHECKLIST.md); the workflow does
not produce an APK with a temporary signing key.

For a local build, open the repository in Android Studio or run
`bash ./gradlew testDebugUnitTest assembleDebug` with JDK 17 and the Android SDK
platform matching `compileSdk` installed. The APK is written to
`app/build/outputs/apk/debug/app-debug.apk`.

## Integrations and configuration

Firebase Auth, Firestore, App Check, and Firebase AI Logic use the project's
Firebase Android configuration. Gemini access is through Firebase AI Logic; do not
add a Gemini API key to the app. Social-platform publishing requires credentials,
OAuth app setup, and applicable platform permissions. Viral discovery is live only
for supported sources with their required access; the app marks other sources as
restricted or backend-dependent.

Scheduled publish timestamps can be saved and displayed, but this repository does
not include a background worker that automatically publishes at those times.
Analytics displays snapshots available from connected integrations; it does not
run a background polling service.

Video extraction beyond direct HTTPS downloads requires deploying the companion
`backend/` service with `yt-dlp`, FFmpeg, and a securely configured
`EXTRACTOR_API_KEY`. The app stores the backend URL and bearer key in Android
Keystore-backed storage.

The debug APK is intended for development and sideloading, not Play Store release.
Release publishing requires a separately managed upload keystore and credentials.

See [FIREBASE_SETUP_CHECKLIST.md](FIREBASE_SETUP_CHECKLIST.md) for signing secrets,
Google OAuth fingerprints, the in-app App Check debug-token setup, Firebase AI Logic,
and named Firestore setup. [TEST_MATRIX.md](TEST_MATRIX.md) distinguishes automated
coverage from device- and Firebase Console-only checks.
