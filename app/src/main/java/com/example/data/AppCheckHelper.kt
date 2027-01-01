package com.example.data

import android.content.Context
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

private const val TAG = "AppCheckInit"

enum class AppCheckMode { DEBUG, PLAY_INTEGRITY }

fun appCheckMode(isDebugBuild: Boolean): AppCheckMode =
    if (isDebugBuild) AppCheckMode.DEBUG else AppCheckMode.PLAY_INTEGRITY

fun configureAppCheck(context: Context): Result<Unit> = try {
    val app = FirebaseApp.getApps(context).firstOrNull()
        ?: FirebaseApp.initializeApp(context)
        ?: throw IllegalStateException("Firebase default app configuration is missing.")
    val appCheck = FirebaseAppCheck.getInstance(app)
    when (appCheckMode(BuildConfig.DEBUG)) {
        AppCheckMode.DEBUG -> {
            appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
            Log.i(TAG, "Debug App Check provider installed. Register the SDK-generated debug token in Firebase Console.")
        }
        AppCheckMode.PLAY_INTEGRITY -> {
            appCheck.installAppCheckProviderFactory(PlayIntegrityAppCheckProviderFactory.getInstance())
            Log.i(TAG, "Play Integrity App Check provider installed.")
        }
    }
    Result.success(Unit)
} catch (e: Exception) {
    if (e is CancellationException) throw e
    Log.e(TAG, "App Check provider initialization failed (${e.javaClass.simpleName}).", e)
    Result.failure(e)
}

suspend fun loadAppCheckDebugToken(context: Context): String {
    check(BuildConfig.DEBUG) { "App Check debug tokens are available only in debug builds." }
    val app = FirebaseApp.getInstance()
    FirebaseAppCheck.getInstance(app).getAppCheckToken(false).await()

    // Firebase's debug provider persists the registration secret under this SDK-defined key.
    val persistenceKey = listOf(app.name, app.options.applicationId)
        .joinToString("+") { value ->
            Base64.encodeToString(
                value.toByteArray(Charsets.UTF_8),
                Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
            )
        }
    val preferencesName = "com.google.firebase.appcheck.debug.store.$persistenceKey"
    val debugToken = context.applicationContext
        .getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        .getString("com.google.firebase.appcheck.debug.DEBUG_SECRET", null)
    return debugToken?.takeIf(String::isNotBlank)
        ?: throw IllegalStateException(
            "Firebase App Check did not save a debug token. Confirm this is a debug build using the Debug provider."
        )
}
