package com.example

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.*
import com.example.ui.AppWorkspace
import com.example.ui.screens.AuthScreen
import com.example.ui.theme.CrosspostWarriorTheme
import com.example.viewmodel.authenticationFailureMessage
import com.example.viewmodel.signOut
import com.example.viewmodel.CrosspostViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

class MainActivity : ComponentActivity() {

    private var pendingSharedVideoUri by mutableStateOf<Uri?>(null)
    private var pendingSharedUrl by mutableStateOf<String?>(null)
    private var pendingOAuthUri by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Mandatory App Check init with launch intent BEFORE setContent, ViewModels, or any Firebase call
        configureAppCheck(this).onFailure { error ->
            Log.e("MainActivity", "Firebase App Check initialization failed.", error)
        }

        // STEP 2: Full-bleed edge-to-edge UI
        enableEdgeToEdge()

        // STEP 3: Parse share / OAuth callback launch intents
        handleIncomingIntent(intent)

        setContent {
            CrosspostWarriorTheme {
                var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
                var isGuestMode by remember { mutableStateOf(false) }
                var profileReadyUid by remember { mutableStateOf<String?>(null) }
                var profileSetupError by remember { mutableStateOf<String?>(null) }
                var profileRetry by remember { mutableIntStateOf(0) }
                val appContext = LocalContext.current.applicationContext
                val coroutineScope = rememberCoroutineScope()
                val credentialManager = remember(appContext) {
                    androidx.credentials.CredentialManager.create(appContext)
                }

                DisposableEffect(Unit) {
                    val listener = FirebaseAuth.AuthStateListener { auth ->
                        if (currentUser?.uid != auth.currentUser?.uid) {
                            profileReadyUid = null
                            profileSetupError = null
                        }
                        currentUser = auth.currentUser
                        if (auth.currentUser != null) isGuestMode = false
                    }
                    Firebase.auth.addAuthStateListener(listener)
                    onDispose { Firebase.auth.removeAuthStateListener(listener) }
                }

                LaunchedEffect(currentUser?.uid, profileRetry) {
                    val user = currentUser ?: return@LaunchedEffect
                    profileReadyUid = null
                    profileSetupError = null
                    try {
                        withTimeout(30_000L) {
                            val token = user.getIdToken(false).await().token
                            check(!token.isNullOrBlank()) {
                                "Firebase Authentication returned an empty ID token."
                            }
                            FirestoreRepository(appContext).ensureUserProfileInitialized()
                                .getOrElse { throw it }
                        }
                        if (Firebase.auth.currentUser?.uid == user.uid) {
                            profileReadyUid = user.uid
                        }
                    } catch (e: CancellationException) {
                        if (e is TimeoutCancellationException) {
                            Log.e("MainActivity", "Cloud profile initialization timed out.", e)
                            profileSetupError = "TIMEOUT: Cloud profile setup timed out. Check your connection and retry."
                        } else {
                            throw e
                        }
                    } catch (e: Exception) {
                        Log.e(
                            "MainActivity",
                            "Cloud profile initialization failed for uid=${user.uid}: ${authenticationFailureMessage(e)}",
                            e
                        )
                        profileSetupError =
                            "Cloud profile setup failed (${e.javaClass.simpleName}): ${e.localizedMessage ?: "Unknown Firebase error"}"
                    }
                }

                if (currentUser == null && !isGuestMode) {
                    AuthScreen(
                        onAuthSuccess = {
                            isGuestMode = false
                            currentUser = Firebase.auth.currentUser
                        },
                        onContinueAsGuest = {
                            isGuestMode = true
                        }
                    )
                } else if (currentUser != null && profileReadyUid != currentUser?.uid) {
                    CloudProfileSetupScreen(
                        isLoading = profileSetupError == null,
                        error = profileSetupError,
                        onRetry = { profileRetry++ },
                        onSignOut = {
                            signOut(credentialManager, coroutineScope) {
                                currentUser = null
                                profileReadyUid = null
                                profileSetupError = null
                            }
                        }
                    )
                } else {
                    val uid = currentUser?.uid ?: "guest_local"
                    val guestActive = currentUser == null && isGuestMode
                    key(uid) {
                        val vm: CrosspostViewModel = viewModel(
                            key = uid,
                            factory = viewModelFactory {
                                initializer {
                                    val vault = SecureTokenVault(appContext)
                                    val aiRepo = GeminiAiRepository()
                                    val apis = SocialPlatformApis(vault)
                                    val firestore = if (guestActive) null else FirestoreRepository(appContext)
                                    val engine = firestore?.let { PublishingEngine(appContext, it, apis) }
                                    CrosspostViewModel(
                                        appContext = appContext,
                                        currentUserId = uid,
                                        firestore = firestore,
                                        tokenVault = vault,
                                        aiRepo = aiRepo,
                                        socialApis = apis,
                                        publishingEngine = engine,
                                        isGuestMode = guestActive
                                    )
                                }
                            }

                            @Composable
                            private fun CloudProfileSetupScreen(
                                isLoading: Boolean,
                                error: String?,
                                onRetry: () -> Unit,
                                onSignOut: () -> Unit
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    if (isLoading) {
                                        CircularProgressIndicator()
                                        Text("Verifying Firebase session and cloud profile…", modifier = Modifier.padding(top = 16.dp))
                                    } else {
                                        Text("Cloud profile is not ready", style = MaterialTheme.typography.titleLarge)
                                        Text(error.orEmpty(), modifier = Modifier.padding(vertical = 12.dp))
                                        Button(onClick = onRetry) { Text("Retry") }
                                        Button(onClick = onSignOut, modifier = Modifier.padding(top = 8.dp)) {
                                            Text("Sign out")
                                        }
                                    }
                                }
                            }
                        )

                        LaunchedEffect(pendingOAuthUri) {
                            pendingOAuthUri?.let { uri ->
                                vm.handleIncomingOAuthCallback(uri)
                                pendingOAuthUri = null
                            }
                        }

                        LaunchedEffect(pendingSharedVideoUri) {
                            pendingSharedVideoUri?.let { uri ->
                                vm.importVideoFromUri(uri, rightsConfirmed = true, category = "Shared")
                                pendingSharedVideoUri = null
                            }
                        }

                        AppWorkspace(
                            viewModel = vm,
                            sharedUrl = pendingSharedUrl,
                            onConsumeSharedUrl = { pendingSharedUrl = null },
                            onExitGuestMode = { isGuestMode = false }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("video/") == true) {
                    val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }
                    if (uri != null) pendingSharedVideoUri = uri
                } else if (intent.type == "text/plain") {
                    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                    val firstUrl = Regex("""https://\S+""", RegexOption.IGNORE_CASE)
                        .find(sharedText)?.value?.trimEnd('.', ',', ';', ')')
                    if (!firstUrl.isNullOrBlank()) {
                        pendingSharedUrl = firstUrl
                    }
                }
            }
            Intent.ACTION_VIEW -> {
                val data = intent.data
                if (data?.scheme == "crosspostwarrior" && data.host == "oauth") {
                    pendingOAuthUri = data
                }
            }
        }
    }
}
