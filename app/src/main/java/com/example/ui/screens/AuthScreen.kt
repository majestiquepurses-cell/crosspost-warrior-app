package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.components.StudioCard
import com.example.ui.theme.*
import com.example.viewmodel.GoogleSignInButton
import com.example.viewmodel.attemptAutoSignIn

@Composable
fun AuthScreen(
    onAuthSuccess: () -> Unit,
    onContinueAsGuest: () -> Unit = {},
    attemptAutomaticSignIn: Boolean = true
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isAutoSignInInProgress by remember { mutableStateOf(false) }

    LaunchedEffect(attemptAutomaticSignIn) {
        if (attemptAutomaticSignIn) {
            isAutoSignInInProgress = true
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {
                    isAutoSignInInProgress = false
                    onAuthSuccess()
                },
                onUnauthenticated = { isAutoSignInInProgress = false },
                scope = scope,
                onAuthError = {
                    isAutoSignInInProgress = false
                    errorMessage = it
                }
            )
        }
    }

    val previewPainter = if (LocalInspectionMode.current) painterResource(R.drawable.img_hero_studio) else null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(RoundedCornerShape(24.dp))
            ) {
                AsyncImage(
                    model = R.drawable.img_hero_studio,
                    contentDescription = "Crosspost Warrior studio hero",
                    placeholder = previewPainter,
                    error = previewPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, ObsidianBackground.copy(alpha = 0.88f))
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(18.dp)
                ) {
                    Text(
                        text = "CROSSPOST WARRIOR",
                        style = MaterialTheme.typography.headlineLarge,
                        color = TextPrimary
                    )
                    Text(
                        text = "Optimize once. Approve clearly. Distribute everywhere.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ElectricBlueBright
                    )
                }
            }

            StudioCard(containerColor = SurfaceLayer1) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    AuthFeatureRow(
                        icon = Icons.Default.VideoLibrary,
                        accent = ElectricBlueBright,
                        title = "Local-First Video Vault",
                        desc = "Zero-permission Photo Picker import. Raw video files stay safely on your device."
                    )
                    AuthFeatureRow(
                        icon = Icons.Default.AutoAwesome,
                        accent = StudioVioletBright,
                        title = "Gemini AI Optimization Studio",
                        desc = "Platform-tailored titles, captions, hashtags, and quality scoring via Firebase AI Logic."
                    )
                    AuthFeatureRow(
                        icon = Icons.Default.CloudDone,
                        accent = StatusEmerald,
                        title = "YouTube · Facebook · TikTok APIs",
                        desc = "Independent OAuth connectors with explicit approval before any public publish."
                    )
                    AuthFeatureRow(
                        icon = Icons.Default.Shield,
                        accent = StatusAmber,
                        title = "Zero-Trust Cloud Isolation",
                        desc = "Your metadata, batches, and logs sync strictly inside your private Google account."
                    )
                }
            }

            if (errorMessage != null) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = StatusCoralContainer
                ) {
                    Text(
                        text = errorMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusCoral,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            GoogleSignInButton(
                enabled = !isAutoSignInInProgress,
                onAuthSuccess = {
                    errorMessage = null
                    onAuthSuccess()
                },
                onAuthError = { errorMessage = it }
            )

            if (isAutoSignInInProgress) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Checking saved Google account…", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }

            OutlinedButton(
                onClick = onContinueAsGuest,
                shape = MaterialTheme.shapes.medium,
                border = androidx.compose.foundation.BorderStroke(1.dp, BorderHairline),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("guest_mode_button")
            ) {
                Text(
                    text = "Continue as Guest (Local Preview)",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary
                )
            }

            Text(
                text = "Guest mode uses local in-memory preview data only; it is not backed up or synced and may be cleared when the app process ends. Sign in with Google to use the configured Cloud Firestore workspace.",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary
            )
        }
    }
}

@Composable
private fun AuthFeatureRow(
    icon: ImageVector,
    accent: Color,
    title: String,
    desc: String
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(20.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Text(text = desc, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }
}
