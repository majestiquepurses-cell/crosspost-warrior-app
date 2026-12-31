package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.viewmodel.signOut
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

@Composable
fun SettingsScreen(
    profile: UserProfile?,
    isGuestMode: Boolean = false,
    onExitGuestMode: () -> Unit = {},
    onUpdateSetting: (Map<String, Any?>) -> Unit,
    onBuildBackupJson: () -> String,
    onNotify: (String) -> Unit,
    onOpenIntegrations: () -> Unit = {},
    connectedIntegrationsCount: Int = 0,
    totalIntegrationsCount: Int = 10,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val user = Firebase.auth.currentUser

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(onBuildBackupJson().toByteArray(Charsets.UTF_8))
                }
                onNotify("Metadata backup exported cleanly.")
            } catch (e: Exception) {
                onNotify("Export failed: ${e.localizedMessage}")
            }
        }
    }

    val autonomy = AutonomyMode.fromRaw(profile?.autonomyMode)
    val aiMode = AiInvolvementMode.fromRaw(profile?.aiInvolvement)
    val quality = ExportQualityPreset.fromRaw(profile?.exportQuality)
    val storageCapMb = profile?.storageCapMb ?: 2048L
    val notifications = profile?.notificationsEnabled ?: true
    val autoRetry = profile?.autoRetryFailed ?: true

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            SectionHeader(title = "Settings", subtitle = "Autonomy, AI mode, storage, privacy & backup")
        }
        Spacer(Modifier.height(10.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            // Account
            item {
                StudioCard {
                    Text("Account", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(user?.displayName ?: profile?.displayName ?: "Creator", style = MaterialTheme.typography.titleSmall, color = ElectricBlueBright)
                    Text(user?.email ?: profile?.email ?: "", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Spacer(Modifier.height(10.dp))
                    if (isGuestMode) {
                        Button(
                            onClick = onExitGuestMode,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("settings_exit_guest_button")
                        ) {
                            Icon(Icons.Default.AccountCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sign in with Google")
                        }
                    } else {
                        OutlinedButton(
                            onClick = { signOut(credentialManager, scope) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("settings_sign_out_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sign Out")
                        }
                    }
                }
            }

            // Centralized API & Platform Integrations Manager entry point
            item {
                StudioCard(
                    containerColor = SurfaceLayer2,
                    borderColor = ElectricBlue.copy(alpha = 0.45f)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("API & Platform Integrations", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                "Manage YouTube, TikTok, Instagram, Facebook, X, Reddit, Pinterest, Vimeo, Gemini & Google Trends.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        StatusPill(
                            text = "$connectedIntegrationsCount / $totalIntegrationsCount TESTED",
                            color = if (connectedIntegrationsCount > 0) StatusEmerald else ElectricBlueBright
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onOpenIntegrations,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("settings_open_integrations_button")
                    ) {
                        Icon(Icons.Default.Hub, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open Integrations Manager")
                    }
                }
            }

            // Autonomy & Safety
            item {
                StudioCard {
                    Text("Autonomy Level", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text("Default: BATCH. Public publishing always requires explicit user approval.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AutonomyMode.entries) { mode ->
                            FilterChip(
                                selected = autonomy == mode,
                                onClick = { onUpdateSetting(mapOf("autonomyMode" to mode.name)) },
                                label = { Text(mode.label) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    StatusPill("PUBLIC APPROVAL LOCK: ALWAYS ON", StatusEmerald)
                }
            }

            // AI Involvement
            item {
                StudioCard {
                    Text("AI Involvement", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text("Powered by Firebase AI Logic (no client API key exposed).", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AiInvolvementMode.entries) { mode ->
                            FilterChip(
                                selected = aiMode == mode,
                                onClick = { onUpdateSetting(mapOf("aiInvolvement" to mode.name)) },
                                label = { Text(mode.label) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            }

            // Video Quality & Storage Budget
            item {
                StudioCard {
                    Text("Default Video Quality & Storage", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text("Optimized for Samsung Galaxy A52 (8 GB RAM).", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ExportQualityPreset.entries) { preset ->
                            FilterChip(
                                selected = quality == preset,
                                onClick = { onUpdateSetting(mapOf("exportQuality" to preset.name)) },
                                label = { Text(preset.label) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    var sliderCapMb by remember(storageCapMb) { mutableStateOf(storageCapMb.toFloat()) }
                    Text("Cache Budget: ${sliderCapMb.toLong()} MB", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                    Slider(
                        value = sliderCapMb,
                        onValueChange = { sliderCapMb = it },
                        onValueChangeFinished = {
                            val snapped = (sliderCapMb / 256f).toLong().coerceIn(2L, 32L) * 256L
                            sliderCapMb = snapped.toFloat()
                            onUpdateSetting(mapOf("storageCapMb" to snapped))
                        },
                        valueRange = 512f..8192f,
                        steps = 29,
                        modifier = Modifier.testTag("settings_storage_slider")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1024L, 2048L, 4096L).forEach { cap ->
                            AssistChip(
                                onClick = {
                                    sliderCapMb = cap.toFloat()
                                    onUpdateSetting(mapOf("storageCapMb" to cap))
                                },
                                label = { Text("${cap / 1024} GB") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            }

            // Preferences
            item {
                StudioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Notifications", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text("Alert on upload errors or auth expiry", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Switch(
                            checked = notifications,
                            onCheckedChange = { onUpdateSetting(mapOf("notificationsEnabled" to it)) }
                        )
                    }
                    HorizontalDivider(color = BorderHairline, modifier = Modifier.padding(vertical = 8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-Retry Transient Errors", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text("Retry failed destinations without repeating succeeded uploads", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Switch(
                            checked = autoRetry,
                            onCheckedChange = { onUpdateSetting(mapOf("autoRetryFailed" to it)) }
                        )
                    }
                    HorizontalDivider(color = BorderHairline, modifier = Modifier.padding(vertical = 8.dp))
                    Text("Timezone: ${profile?.timezone ?: java.util.TimeZone.getDefault().id}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }

            // Backup & Privacy
            item {
                StudioCard {
                    Text("Data Backup & Security", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Export your video metadata, batch counts, and research summary as JSON via Android Storage Access Framework. Raw videos and OAuth tokens are never included.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { exportBackupLauncher.launch("crosspost_warrior_backup.json") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("export_backup_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Export Metadata Backup (JSON)")
                    }
                }
            }
        }
    }
}
