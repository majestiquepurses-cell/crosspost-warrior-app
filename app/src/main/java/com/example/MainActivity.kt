package com.example

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.*
import com.example.ui.AppWorkspace
import com.example.ui.screens.AuthScreen
import com.example.ui.theme.CrosspostWarriorTheme
import com.example.viewmodel.CrosspostViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

class MainActivity : ComponentActivity() {

    private var pendingSharedVideoUri by mutableStateOf<Uri?>(null)
    private var pendingSharedUrl by mutableStateOf<String?>(null)
    private var pendingOAuthUri by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Mandatory App Check init with launch intent BEFORE setContent, ViewModels, or any Firebase call
        configureAppCheck(this, intent)

        // STEP 2: Full-bleed edge-to-edge UI
        enableEdgeToEdge()

        // STEP 3: Parse share / OAuth callback launch intents
        handleIncomingIntent(intent)

        setContent {
            CrosspostWarriorTheme {
                var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
                var isGuestMode by remember { mutableStateOf(false) }

                DisposableEffect(Unit) {
                    val listener = FirebaseAuth.AuthStateListener { auth ->
                        currentUser = auth.currentUser
                        if (auth.currentUser != null) isGuestMode = false
                    }
                    Firebase.auth.addAuthStateListener(listener)
                    onDispose { Firebase.auth.removeAuthStateListener(listener) }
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
                } else {
                    val uid = currentUser?.uid ?: "guest_local"
                    val guestActive = currentUser == null && isGuestMode
                    val appContext = LocalContext.current.applicationContext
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
