package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Single centralized API & Platform Integrations Manager.
 * Covers all 10 platform integrations + optional companion yt-dlp/FFmpeg extractor backend.
 * All secret credentials are encrypted locally using Android Keystore (AES-256-GCM) and
 * displayed masked after saving. Never marks a platform CONNECTED without a live test.
 */
@Composable
fun IntegrationsScreen(
    integrations: List<IntegrationState>,
    onSaveIntegrationCredentials: (IntegrationId, Map<String, String>) -> Unit,
    onRemoveIntegrationCredentials: (IntegrationId) -> Unit,
    onTestIntegration: (IntegrationId) -> Unit,
    onLaunchIntegrationOAuth: (IntegrationId, (String) -> Unit) -> Unit,
    backendUrlDisplay: String? = null,
    backendHealth: BackendHealthInfo? = null,
    onSaveBackendConfig: (String, String?) -> Unit = { _, _ -> },
    onTestBackendHealth: () -> Unit = {},
    onClearBackendConfig: () -> Unit = {},
    onOpenHelp: () -> Unit = {},
    focusIntegration: IntegrationId? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()
    var editingIntegration by remember { mutableStateOf<IntegrationId?>(null) }
    var confirmRemoveIntegration by remember { mutableStateOf<IntegrationId?>(null) }
    var showBackendDialog by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf("All") }
    var expandedHelp by remember { mutableStateOf(setOf<IntegrationId>()) }
    var appCheckDebugToken by remember { mutableStateOf<String?>(null) }
    var appCheckTokenLoading by remember { mutableStateOf(false) }
    var appCheckTokenError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(focusIntegration) {
        if (focusIntegration != null) {
            expandedHelp = expandedHelp + focusIntegration
        }
    }

    val categories = listOf("All", "Video & Publishing", "Social & Discovery", "Trends & Research", "AI & Intelligence")
    val filteredIntegrations = remember(integrations, selectedCategory) {
        if (selectedCategory == "All") integrations
        else integrations.filter { it.id.category == selectedCategory }
    }
    val connectedCount = remember(integrations) { integrations.count { it.isConnected } }
    val untestedCount = remember(integrations) { integrations.count { it.status == ConnectionStatus.CONFIGURED_NOT_TESTED } }
    val disconnectedCount = remember(integrations) { integrations.count { it.status == ConnectionStatus.DISCONNECTED } }
    val dateFmt = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("integrations_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            SectionHeader(
                title = "API & Integrations",
                subtitle = "Keystore-encrypted · Verified connections only"
            )
        }
        Spacer(Modifier.height(8.dp))

        // Summary Bar
        StudioCard(containerColor = SurfaceLayer2, contentPadding = PaddingValues(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text("$connectedCount", style = MaterialTheme.typography.titleLarge, color = StatusEmerald)
                    Text("Connected", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text("$untestedCount", style = MaterialTheme.typography.titleLarge, color = StatusAmber)
                    Text("Untested", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text("$disconnectedCount", style = MaterialTheme.typography.titleLarge, color = TextTertiary)
                    Text("Not Set", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(categories) { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                    label = { Text(cat) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            if (BuildConfig.DEBUG) {
                item(key = "app_check_debug_token") {
                    StudioCard(containerColor = SurfaceLayer1) {
                        Text("Firebase App Check debug setup", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Load this device's debug token, then register it in Firebase Console → App Check → your Android app → Debug tokens. Treat it like a password; never share it or add it to source control.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(
                            enabled = !appCheckTokenLoading,
                            onClick = {
                                coroutineScope.launch {
                                    appCheckTokenLoading = true
                                    appCheckTokenError = null
                                    try {
                                        appCheckDebugToken = loadAppCheckDebugToken(context)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        appCheckTokenError = e.localizedMessage
                                            ?: "Could not load the Firebase App Check debug token."
                                    } finally {
                                        appCheckTokenLoading = false
                                    }
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("load_app_check_debug_token")
                        ) {
                            if (appCheckTokenLoading) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Text(if (appCheckDebugToken == null) "Load this device's token" else "Refresh token")
                            }
                        }
                        appCheckDebugToken?.let { token ->
                            Spacer(Modifier.height(8.dp))
                            SelectionContainer {
                                Text(token, style = MaterialTheme.typography.bodySmall, color = ElectricBlueBright)
                            }
                            TextButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(token))
                                    appCheckTokenError = null
                                },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("copy_app_check_debug_token")
                            ) { Text("Copy token") }
                        }
                        appCheckTokenError?.let { message ->
                            Text(message, style = MaterialTheme.typography.bodySmall, color = StatusCoral)
                        }
                    }
                }
            }

            // Optional, non-blocking companion yt-dlp / FFmpeg Extractor Backend Card
            if (selectedCategory == "All") {
                item(key = "extractor_backend") {
                    val backendConfigured = !backendUrlDisplay.isNullOrBlank()
                    val healthOk = backendHealth?.ok == true
                    StudioCard(
                        containerColor = SurfaceLayer2,
                        borderColor = when {
                            healthOk -> StatusEmerald.copy(alpha = 0.5f)
                            backendConfigured -> ElectricBlue.copy(alpha = 0.45f)
                            else -> BorderHairline
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Warrior Extractor Backend", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                Text("Optional self-hosted yt-dlp + FFmpeg (/backend)", style = MaterialTheme.typography.bodySmall, color = ElectricBlueBright)
                            }
                            StatusPill(
                                text = when {
                                    healthOk -> "CONNECTED"
                                    backendConfigured && backendHealth?.error != null -> "CHECK FAILED"
                                    backendConfigured -> "AWAITING TEST"
                                    else -> "EXTRACTOR NOT CONFIGURED"
                                },
                                color = when {
                                    healthOk -> StatusEmerald
                                    backendConfigured && backendHealth?.error != null -> StatusCoral
                                    backendConfigured -> StatusAmber
                                    else -> TextSecondary
                                }
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (!backendConfigured) {
                                "Optional — Direct HTTPS downloads, Discovery (Reddit, Google Trends, YouTube API), Video Library, Gemini AI Studio, and Batch Center all work without it."
                            } else {
                                "Endpoint: $backendUrlDisplay"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        backendHealth?.let { h ->
                            Spacer(Modifier.height(4.dp))
                            if (h.ok) {
                                Text(
                                    "yt-dlp: ${h.ytDlpVersion ?: "installed"} · FFmpeg: ${if (h.ffmpegAvailable) "Ready" else "Missing"} · Jobs DB: ${if (h.persistentJobDb) "SQLite" else "Memory"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (h.ffmpegAvailable) StatusEmerald else StatusAmber
                                )
                            } else if (!h.error.isNullOrBlank() && backendConfigured) {
                                Text(h.error, style = MaterialTheme.typography.bodySmall, color = StatusCoral)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { showBackendDialog = true },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("configure_backend_button")
                            ) { Text(if (backendConfigured) "Edit Extractor" else "Connect Later / Setup") }
                            if (backendConfigured) {
                                OutlinedButton(
                                    onClick = onTestBackendHealth,
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("test_backend_button")
                                ) { Text("Test") }
                                IconButton(onClick = onClearBackendConfig) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Clear backend credentials", tint = StatusCoral)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = onOpenHelp,
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("backend_deploy_guide_button")
                                ) { Text("Deploy Guide") }
                            }
                        }
                        if (!backendConfigured) {
                            TextButton(
                                onClick = onBack,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("backend_configure_later_button")
                            ) { Text("Configure Later — Continue Using App", color = ElectricBlueBright) }
                        }
                    }
                }
            }

            // All 10 Platform Integration Cards
            items(filteredIntegrations, key = { it.id.name }) { state ->
                val id = state.id
                val isExpanded = id in expandedHelp
                val fields = remember(id) { id.credentialFields() }

                StudioCard(
                    containerColor = SurfaceLayer1,
                    borderColor = when {
                        focusIntegration == id -> ElectricBlueBright
                        state.isConnected -> StatusEmerald.copy(alpha = 0.45f)
                        state.status == ConnectionStatus.AUTH_REQUIRED || state.status == ConnectionStatus.ERROR -> StatusCoral.copy(alpha = 0.45f)
                        else -> BorderHairline
                    }
                ) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(id.label, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(id.subtitle, style = MaterialTheme.typography.bodySmall, color = ElectricBlueBright)
                        }
                        StatusPill(state.status.label.uppercase(), connectionStatusColor(state.status))
                    }

                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (!id.requiresCredentials) {
                            StatusPill("NO KEY REQUIRED", StatusEmerald)
                        }
                        if (id.supportsOAuth) {
                            StatusPill("OAUTH", StudioVioletBright)
                        }
                        if (id.approvalRequired) {
                            StatusPill("REVIEW REQUIRED", StatusAmber)
                        }
                    }

                    // Masked saved credentials summary (never shows plaintext secrets!)
                    if (state.configuredFieldMasks.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            color = SurfaceLayer2,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text("Saved in Android Keystore (masked)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                state.configuredFieldMasks.forEach { (key, masked) ->
                                    val fieldLabel = fields.firstOrNull { it.key == key }?.label ?: key
                                    Text(
                                        "$fieldLabel: $masked",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // Verified account / permissions / quota
                    if (state.accountName.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text("Account: ${state.accountName}", style = MaterialTheme.typography.bodySmall, color = StatusEmerald)
                    }
                    if (!state.quotaInfo.isNullOrBlank()) {
                        Text(state.quotaInfo, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                    if (state.grantedPermissions.isNotEmpty()) {
                        Text(
                            "Permissions: ${state.grantedPermissions.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextTertiary
                        )
                    }
                    state.lastTestedAtMs?.let { ts ->
                        Text("Last tested: ${dateFmt.format(Date(ts))}", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                    }

                    // Error box
                    if (!state.lastError.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Surface(shape = MaterialTheme.shapes.small, color = StatusCoralContainer, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = state.lastError,
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusCoral,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    // Collapsible setup instructions, capabilities, and developer console link
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                expandedHelp = if (isExpanded) expandedHelp - id else expandedHelp + id
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            if (isExpanded) "Hide setup instructions & capabilities" else "Setup instructions, limits & developer console",
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricBlueBright
                        )
                        Icon(
                            if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle details",
                            tint = ElectricBlueBright,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    AnimatedVisibility(visible = isExpanded) {
                        Column(
                            modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(id.instructions, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            Text(id.approvalNote, style = MaterialTheme.typography.labelSmall, color = if (id.approvalRequired) StatusAmber else TextTertiary)
                            Spacer(Modifier.height(2.dp))
                            Text("Supported: ${id.supportedCapabilities.joinToString(" · ")}", style = MaterialTheme.typography.labelSmall, color = StatusEmerald)
                            if (id.unsupportedCapabilities.isNotEmpty()) {
                                Text("Limits: ${id.unsupportedCapabilities.joinToString(" · ")}", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                            }
                            TextButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(id.consoleUrl)))
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open ${id.consoleLabel}")
                            }
                        }
                    }

                    // Action Row
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (fields.isNotEmpty()) {
                            Button(
                                onClick = { editingIntegration = id },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("configure_${id.name.lowercase()}_button")
                            ) {
                                Text(if (state.hasCredentials) "Edit Keys" else if (id.requiresCredentials) "Configure" else "Optional Key")
                            }
                        }
                        if (id.supportsOAuth) {
                            OutlinedButton(
                                onClick = {
                                    onLaunchIntegrationOAuth(id) { url ->
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("oauth_${id.name.lowercase()}_button")
                            ) { Text("Connect") }
                        }
                        OutlinedButton(
                            onClick = { onTestIntegration(id) },
                            enabled = !state.isTesting,
                            modifier = Modifier
                                .then(if (fields.isEmpty() && !id.supportsOAuth) Modifier.weight(1f) else Modifier)
                                .heightIn(min = 48.dp)
                                .testTag("test_${id.name.lowercase()}_button")
                        ) {
                            if (state.isTesting) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Test")
                            }
                        }
                        if (state.hasCredentials) {
                            IconButton(
                                onClick = { confirmRemoveIntegration = id },
                                modifier = Modifier.testTag("remove_${id.name.lowercase()}_button")
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Remove ${id.label} credentials", tint = StatusCoral)
                            }
                        }
                    }
                }
            }
        }
    }

    // Per-platform credential editor dialog (shows ONLY fields for that platform, with show/hide toggles!)
    editingIntegration?.let { id ->
        val fields = remember(id) { id.credentialFields() }
        val existingMasks = integrations.firstOrNull { it.id == id }?.configuredFieldMasks.orEmpty()
        val fieldValues = remember(id) { mutableStateMapOf<String, String>() }
        val revealedFields = remember(id) { mutableStateMapOf<String, Boolean>() }

        AlertDialog(
            onDismissRequest = { editingIntegration = null },
            containerColor = SurfaceLayer2,
            title = { Text("Configure ${id.label}") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Stored encrypted locally using Android Keystore (AES-256-GCM). Blank fields keep their currently saved value.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    fields.forEach { field ->
                        val isRevealed = revealedFields[field.key] ?: false
                        val savedMask = existingMasks[field.key]
                        OutlinedTextField(
                            value = fieldValues[field.key].orEmpty(),
                            onValueChange = { fieldValues[field.key] = it },
                            label = { Text(field.label) },
                            placeholder = {
                                Text(
                                    when {
                                        !savedMask.isNullOrBlank() -> "Saved: $savedMask"
                                        field.placeholder.isNotBlank() -> field.placeholder
                                        else -> ""
                                    }
                                )
                            },
                            supportingText = if (field.helper.isNotBlank()) {
                                { Text(field.helper, style = MaterialTheme.typography.labelSmall) }
                            } else null,
                            singleLine = true,
                            visualTransformation = if (field.isSecret && !isRevealed) {
                                PasswordVisualTransformation()
                            } else {
                                VisualTransformation.None
                            },
                            trailingIcon = if (field.isSecret) {
                                {
                                    IconButton(
                                        onClick = { revealedFields[field.key] = !isRevealed },
                                        modifier = Modifier.testTag("toggle_visibility_${id.name.lowercase()}_${field.key}")
                                    ) {
                                        Icon(
                                            if (isRevealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = if (isRevealed) "Hide value" else "Show value",
                                            tint = TextSecondary
                                        )
                                    }
                                }
                            } else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("field_${id.name.lowercase()}_${field.key}")
                        )
                    }
                    if (id.approvalRequired) {
                        Text(id.approvalNote, style = MaterialTheme.typography.labelSmall, color = StatusAmber)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = fieldValues.values.any { it.isNotBlank() },
                    onClick = {
                        onSaveIntegrationCredentials(id, fieldValues.toMap())
                        editingIntegration = null
                    },
                    modifier = Modifier.testTag("save_integration_${id.name.lowercase()}_button")
                ) { Text("Save Encrypted") }
            },
            dismissButton = {
                TextButton(onClick = { editingIntegration = null }) { Text("Cancel") }
            }
        )
    }

    // Confirm remove credentials dialog
    confirmRemoveIntegration?.let { id ->
        AlertDialog(
            onDismissRequest = { confirmRemoveIntegration = null },
            containerColor = SurfaceLayer2,
            title = { Text("Remove ${id.label} Credentials?") },
            text = {
                Text(
                    "All locally encrypted tokens and API keys for ${id.label} will be permanently deleted from Android Keystore on this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = StatusCoral),
                    onClick = {
                        onRemoveIntegrationCredentials(id)
                        confirmRemoveIntegration = null
                    },
                    modifier = Modifier.testTag("confirm_remove_${id.name.lowercase()}_button")
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveIntegration = null }) { Text("Cancel") }
            }
        )
    }

    // Optional Companion Extractor Backend dialog
    if (showBackendDialog) {
        var url by remember { mutableStateOf(backendUrlDisplay.orEmpty()) }
        var apiKey by remember { mutableStateOf("") }
        var showKey by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showBackendDialog = false },
            containerColor = SurfaceLayer2,
            title = { Text("Connect Extractor Backend") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Deploy the included /backend FastAPI service (yt-dlp + FFmpeg), then paste its HTTPS URL and optional EXTRACTOR_API_KEY. Stored encrypted in Android Keystore.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("Backend HTTPS URL") },
                        placeholder = { Text("https://your-extractor.run.app") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("backend_url_input")
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("Bearer API Key (optional)") },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(
                                    if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showKey) "Hide API key" else "Show API key",
                                    tint = TextSecondary
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("backend_api_key_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = url.isNotBlank(),
                    onClick = {
                        onSaveBackendConfig(url, apiKey.takeIf { it.isNotBlank() })
                        showBackendDialog = false
                    },
                    modifier = Modifier.testTag("save_backend_config_button")
                ) { Text("Save & Test") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showBackendDialog = false },
                    modifier = Modifier.testTag("dialog_configure_later_button")
                ) { Text("Configure Later") }
            }
        )
    }
}
