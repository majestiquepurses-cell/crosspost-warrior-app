package com.example.viewmodel

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun authenticationFailureMessage(error: Throwable): String {
    val chain = generateSequence(error) { it.cause }.toList()
    val firebaseError = chain.filterIsInstance<FirebaseAuthException>().firstOrNull()
    val firestoreError = chain.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
    val type = chain.firstOrNull { it is androidx.credentials.exceptions.CredentialException }
        ?.let { (it as androidx.credentials.exceptions.CredentialException).type }
    val (category, action) = when {
        chain.any { it is GetCredentialCancellationException } ->
            "CANCELLED" to "Google account selection was cancelled. Choose an account to continue."
        chain.any { it is NoCredentialException } ->
            "NO_CREDENTIAL" to "No Google account is available. Add an account in Android Settings and retry."
        error is TimeoutCancellationException ->
            "TIMEOUT" to "Sign-in timed out. Check your connection and retry."
        firebaseError?.errorCode?.contains("NETWORK", ignoreCase = true) == true ->
            "NETWORK" to "Firebase Authentication could not reach the service. Check your connection and retry."
        firebaseError?.errorCode?.contains("INVALID_CREDENTIAL", ignoreCase = true) == true ->
            "INVALID_CREDENTIAL" to "Google rejected this sign-in credential. Check the Web OAuth client ID and Android SHA-1 in Firebase."
        firebaseError?.errorCode?.contains("USER_DISABLED", ignoreCase = true) == true ->
            "USER_DISABLED" to "This Firebase account is disabled. Contact the project administrator."
        firebaseError?.errorCode?.contains("TOKEN_EXPIRED", ignoreCase = true) == true ||
            firebaseError?.errorCode?.contains("INVALID_USER_TOKEN", ignoreCase = true) == true ->
            "SESSION_EXPIRED" to "The Firebase session expired. Sign in with Google again."
        firebaseError?.errorCode?.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) == true ->
            "PROVIDER_DISABLED" to "Google sign-in is disabled in Firebase Authentication."
        firestoreError?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ->
            "FIRESTORE_PERMISSION" to "Firebase Authentication succeeded, but Firestore denied profile setup. Deploy rules for the configured database and verify users/{uid} access."
        firestoreError?.code == FirebaseFirestoreException.Code.UNAUTHENTICATED ->
            "FIRESTORE_AUTHENTICATION" to "Firestore did not accept the Firebase session. Sign in again and verify the configured Firebase project."
        firestoreError?.code == FirebaseFirestoreException.Code.UNAVAILABLE ->
            "FIRESTORE_UNAVAILABLE" to "Firebase Authentication succeeded, but Firestore is unavailable. Check connectivity and retry."
        firestoreError != null ->
            "FIRESTORE_PROFILE" to "Firebase Authentication succeeded, but Firestore profile setup failed. Verify the named database and deployed rules."
        firebaseError != null ->
            "FIREBASE_AUTH" to "Firebase Authentication rejected sign-in. Verify the Google provider, OAuth clients, and consent-screen test users."
        chain.any { it is androidx.credentials.exceptions.GetCredentialProviderConfigurationException } ->
            "PROVIDER_CONFIGURATION" to "Google Credential Manager is not configured. Update Google Play Services and verify the Android OAuth client."
        chain.any { it is androidx.credentials.exceptions.GetCredentialUnsupportedException } ->
            "UNSUPPORTED" to "This device does not support Google Credential Manager sign-in. Update Google Play Services or use another device."
        else ->
            "CREDENTIAL" to "Google sign-in failed. Check Play Services, internet access, and the Firebase OAuth configuration."
    }
    val errorCode = firebaseError?.errorCode?.let { " Firebase code=$it." }.orEmpty()
        .ifBlank { firestoreError?.code?.let { " Firestore code=$it." }.orEmpty() }
    val credentialType = type?.let { " Credential type=$it." }.orEmpty()
    return "$category: $action$errorCode$credentialType"
}

interface GoogleIdTokenProvider {
    suspend fun getIdToken(activity: Activity, clientId: String, interactive: Boolean): String
}

class CredentialManagerGoogleIdTokenProvider(
    private val credentialManager: CredentialManager
) : GoogleIdTokenProvider {
    override suspend fun getIdToken(activity: Activity, clientId: String, interactive: Boolean): String {
        val option = if (interactive) {
            GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        } else {
            GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(true)
                .setServerClientId(clientId)
                .setAutoSelectEnabled(true)
                .build()
        }
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val credential = credentialManager.getCredential(activity, request).credential
        if (credential !is CustomCredential || credential.type != TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw IllegalStateException("Credential Manager returned an unsupported credential type.")
        }
        return GoogleIdTokenCredential.createFrom(credential.data).idToken
    }
}

interface FirebaseAccountGateway {
    suspend fun signInWithGoogleIdToken(idToken: String): String
    suspend fun verifySessionAndInitializeProfile(): String
}

class FirebaseAuthAccountGateway(private val context: Context) : FirebaseAccountGateway {
    override suspend fun signInWithGoogleIdToken(idToken: String): String {
        val result = Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await()
        return result.user?.uid
            ?: throw IllegalStateException("Firebase Authentication completed without a user.")
    }

    override suspend fun verifySessionAndInitializeProfile(): String {
        val user = Firebase.auth.currentUser
            ?: throw IllegalStateException("Firebase Authentication returned no current user.")
        val token = user.getIdToken(false).await().token
        if (token.isNullOrBlank()) {
            throw IllegalStateException("Firebase Authentication returned an empty ID token.")
        }
        com.example.data.FirestoreRepository(context.applicationContext)
            .ensureUserProfileInitialized()
            .getOrElse { throw it }
        return user.uid
    }
}

suspend fun completeGoogleSignIn(
    activity: Activity,
    clientId: String,
    interactive: Boolean,
    credentialProvider: GoogleIdTokenProvider,
    accountGateway: FirebaseAccountGateway
): String {
    require(clientId.isNotBlank()) { "Firebase Web OAuth client ID is blank." }
    val idToken = credentialProvider.getIdToken(activity, clientId, interactive)
    require(idToken.isNotBlank()) { "Google returned an empty ID token." }
    val signedInUid = accountGateway.signInWithGoogleIdToken(idToken)
    val verifiedUid = accountGateway.verifySessionAndInitializeProfile()
    check(signedInUid == verifiedUid) {
        "Firebase current user does not match the account returned by sign-in."
    }
    return verifiedUid
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope,
    onAuthError: (String) -> Unit = {}
) {
    val activity = context.findActivity() ?: run {
        onAuthError("ACTIVITY_UNAVAILABLE: Google Sign-In requires an active Android Activity.")
        onUnauthenticated()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (e: Exception) {
        Log.e("Auth", "Auto sign-in configuration missing: default_web_client_id", e)
        onAuthError("CONFIGURATION: Firebase Web OAuth client ID is missing.")
        onUnauthenticated()
        return
    }
    if (clientId.isBlank()) {
        Log.e("Auth", "Auto sign-in configuration is blank: default_web_client_id.")
        onAuthError("CONFIGURATION: Firebase Web OAuth client ID is blank.")
        onUnauthenticated()
        return
    }
    if (Firebase.auth.currentUser != null) {
        scope.launch {
            try {
                withTimeout(60_000L) {
                    FirebaseAuthAccountGateway(context).verifySessionAndInitializeProfile()
                }
                onAuthSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = authenticationFailureMessage(e)
                Log.e("Auth", "Persisted Firebase session validation failed: $message", e)
                onAuthError(message)
                onUnauthenticated()
            }
        }
        return
    }
    scope.launch {
        try {
            withTimeout(60_000L) {
                completeGoogleSignIn(
                    activity = activity,
                    clientId = clientId,
                    interactive = false,
                    credentialProvider = CredentialManagerGoogleIdTokenProvider(credentialManager),
                    accountGateway = FirebaseAuthAccountGateway(context)
                )
            }
            onAuthSuccess()
        } catch (e: GetCredentialCancellationException) {
            Log.i("Auth", "Automatic account selection cancelled by the user.")
            onUnauthenticated()
        } catch (e: NoCredentialException) {
            Log.i("Auth", "No authorized Google credential is available for automatic sign-in.")
            onUnauthenticated()
        } catch (e: TimeoutCancellationException) {
            Log.e("Auth", "Automatic Google Sign-In timed out.", e)
            onAuthError(authenticationFailureMessage(e))
            onUnauthenticated()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = authenticationFailureMessage(e)
            Log.e("Auth", "Auto sign-in failed: $message", e)
            onAuthError(message)
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {},
    onAuthLoading: (Boolean) -> Unit = {}
) {
    val activity = context.findActivity() ?: run {
        onAuthLoading(false)
        onAuthError("Unable to launch Google Sign-In without an Activity context.")
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (e: Exception) {
        Log.e("Auth", "Google Sign-In configuration missing: default_web_client_id", e)
        onAuthLoading(false)
        onAuthError("Google Sign-In configuration missing (default_web_client_id).")
        return
    }
    if (clientId.isBlank()) {
        onAuthLoading(false)
        onAuthError("Google Sign-In configuration missing: default_web_client_id is blank.")
        return
    }
    scope.launch {
        try {
            onAuthLoading(true)
            withTimeout(60_000L) {
                completeGoogleSignIn(
                    activity = activity,
                    clientId = clientId,
                    interactive = true,
                    credentialProvider = CredentialManagerGoogleIdTokenProvider(credentialManager),
                    accountGateway = FirebaseAuthAccountGateway(context)
                )
            }
            onAuthLoading(false)
            onAuthSuccess()
        } catch (e: GetCredentialCancellationException) {
            onAuthLoading(false)
            Log.i("Auth", "Google Sign-In flow cancelled by the user.")
            onAuthCancelled()
        } catch (e: TimeoutCancellationException) {
            onAuthLoading(false)
            Log.e("Auth", "Google Sign-In timed out.", e)
            onAuthError(authenticationFailureMessage(e))
        } catch (e: CancellationException) {
            onAuthLoading(false)
            throw e
        } catch (e: Exception) {
            onAuthLoading(false)
            val message = authenticationFailureMessage(e)
            Log.e("Auth", "Google Sign-In failed: $message", e)
            onAuthError(message)
        }
    }
}

fun signOut(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}

@Composable
fun GoogleSignInButton(
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var isLoading by remember { mutableStateOf(false) }

    Button(
        onClick = {
            isLoading = true
            onGoogleSignInClicked(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {
                    isLoading = false
                    onAuthSuccess()
                },
                onAuthError = { msg ->
                    isLoading = false
                    onAuthError(msg)
                },
                scope = scope,
                onAuthCancelled = { isLoading = false }
            )
        },
        enabled = enabled && !isLoading,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag("google_sign_in_button")
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                color = MaterialTheme.colorScheme.onPrimary,
                strokeWidth = 2.dp
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AccountCircle,
                    contentDescription = "Google account",
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Sign in with Google",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}
