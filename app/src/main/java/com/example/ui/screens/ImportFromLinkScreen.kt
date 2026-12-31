package com.example.ui.screens

import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*

@Composable
fun ImportFromLinkScreen(
    state: LinkDownloadState,
    availableStorageBytes: Long,
    onValidateLink: (String) -> Unit,
    onStartDownload: (String, String, String, Boolean) -> Unit,
    onCancelDownload: () -> Unit,
    onRetryDownload: () -> Unit,
    onReset: () -> Unit,
    onSelectStorageTarget: (DownloadStorageTarget, Uri?, String?) -> Unit,
    onOpenInAi: (String) -> Unit,
    onSendToBatch: (String) -> Unit,
    onOpenInLibrary: () -> Unit,
    bulkQueueCount: Int = 0,
    backendConfigured: Boolean = false,
    extractedPreview: BackendExtractedInfo? = null,
    isExtracting: Boolean = false,
    onExtractQualities: (String) -> Unit = {},
    onEnqueueBulkUrls: (List<String>, String?, Int, String, Boolean) -> Unit = { _, _, _, _, _ -> },
    onOpenBulkQueue: () -> Unit = {},
    onOpenIntegrations: () -> Unit = {},
    prefilledSharedUrl: String? = null,
    onConsumeSharedUrl: () -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var activeMode by remember { mutableStateOf(0) } // 0 = Single Link, 1 = Multi-Link / .txt
    var urlInput by remember { mutableStateOf(state.validation?.originalUrl.orEmpty()) }
    LaunchedEffect(prefilledSharedUrl) {
        if (!prefilledSharedUrl.isNullOrBlank()) {
            activeMode = 0
            urlInput = prefilledSharedUrl
            onConsumeSharedUrl()
        }
    }
    var multiUrlInput by remember { mutableStateOf("") }
    var titleInput by remember { mutableStateOf("") }
    var categoryInput by remember { mutableStateOf("General") }
    var rightsConfirmed by remember { mutableStateOf(false) }
    var selectedQualityHeight by remember { mutableStateOf(720) }
    var selectedFormatId by remember { mutableStateOf<String?>(null) }

    val parsedBulkUrls = remember(multiUrlInput) {
        BulkUrlParser.parseLines(multiUrlInput)
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            val label = treeUri.lastPathSegment?.substringAfterLast(':')?.ifBlank { "Selected Folder" }
                ?: "Selected Folder"
            onSelectStorageTarget(DownloadStorageTarget.AUTHORIZED_FOLDER, treeUri, label)
        }
    }

    val txtPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { fileUri ->
        if (fileUri != null) {
            runCatching {
                context.contentResolver.openInputStream(fileUri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { content ->
                multiUrlInput = if (multiUrlInput.isBlank()) content else "$multiUrlInput\n$content"
            }
        }
    }

    val isBusy = state.phase in setOf(
        DownloadPhase.VALIDATING,
        DownloadPhase.DOWNLOADING,
        DownloadPhase.VERIFYING,
        DownloadPhase.SAVING
    )

    val phaseColor = when (state.phase) {
        DownloadPhase.COMPLETED -> StatusEmerald
        DownloadPhase.VALIDATED -> ElectricBlueBright
        DownloadPhase.VALIDATING,
        DownloadPhase.DOWNLOADING,
        DownloadPhase.VERIFYING,
        DownloadPhase.SAVING -> StudioVioletBright
        DownloadPhase.CANCELLED -> StatusAmber
        DownloadPhase.FAILED -> StatusCoral
        DownloadPhase.IDLE -> TextTertiary
    }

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
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("link_screen_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            SectionHeader(
                title = "Universal Link Downloader",
                subtitle = if (backendConfigured) "Direct HTTPS + yt-dlp/FFmpeg ready" else "Direct HTTPS active · Extractor Not Configured",
                trailing = {
                    if (state.phase != DownloadPhase.IDLE && !isBusy) {
                        TextButton(
                            onClick = {
                                urlInput = ""
                                titleInput = ""
                                rightsConfirmed = false
                                onReset()
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Clear")
                        }
                    }
                }
            )
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TabRow(
                selectedTabIndex = activeMode,
                containerColor = SurfaceLayer1,
                contentColor = ElectricBlueBright,
                modifier = Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
            ) {
                Tab(selected = activeMode == 0, onClick = { activeMode = 0 }, text = { Text("Single Link") }, modifier = Modifier.heightIn(min = 48.dp))
                Tab(selected = activeMode == 1, onClick = { activeMode = 1 }, text = { Text("Multi / .txt") }, modifier = Modifier.heightIn(min = 48.dp))
            }
            OutlinedButton(
                onClick = onOpenBulkQueue,
                modifier = Modifier.heightIn(min = 48.dp).testTag("universal_open_queue_button")
            ) {
                Icon(Icons.Default.Downloading, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Queue ($bulkQueueCount)")
            }
        }

        Spacer(Modifier.height(10.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            if (activeMode == 1) {
                item {
                    StudioCard(containerColor = SurfaceLayer2, borderColor = ElectricBlue.copy(alpha = 0.35f)) {
                        Text("Bulk Link Import & .txt Lists", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Paste one HTTPS URL per line or import a .txt list. Direct video files download natively; supported platform pages route to your configured /backend (yt-dlp + FFmpeg). Duplicates are skipped automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = multiUrlInput,
                            onValueChange = { multiUrlInput = it },
                            placeholder = { Text("https://cdn.example.com/clip1.mp4\nhttps://cdn.example.com/clip2.mp4") },
                            minLines = 5,
                            maxLines = 10,
                            modifier = Modifier.fillMaxWidth().testTag("bulk_urls_input")
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { txtPickerLauncher.launch(arrayOf("text/plain", "text/*")) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("import_txt_urls_button")
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Import .txt")
                            }
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(ClipboardManager::class.java)
                                    val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                                    if (!clipText.isNullOrBlank()) {
                                        multiUrlInput = if (multiUrlInput.isBlank()) clipText else "$multiUrlInput\n$clipText"
                                    }
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Paste List")
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("Preferred Max Quality", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(480, 720, 1080).forEach { h ->
                                FilterChip(
                                    selected = selectedQualityHeight == h,
                                    onClick = { selectedQualityHeight = h },
                                    label = { Text("${h}p MP4") },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { rightsConfirmed = !rightsConfirmed },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = rightsConfirmed, onCheckedChange = { rightsConfirmed = it })
                            Text(
                                "I own or have explicit permission to download these videos.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                onEnqueueBulkUrls(
                                    parsedBulkUrls,
                                    null,
                                    selectedQualityHeight,
                                    "${selectedQualityHeight}p MP4",
                                    rightsConfirmed
                                )
                                multiUrlInput = ""
                                onOpenBulkQueue()
                            },
                            enabled = parsedBulkUrls.isNotEmpty() && rightsConfirmed,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("enqueue_bulk_urls_button")
                        ) {
                            Icon(Icons.Default.Queue, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Add ${parsedBulkUrls.size} Link(s) to Queue")
                        }
                    }
                }
                if (parsedBulkUrls.isNotEmpty()) {
                    item {
                        StudioCard {
                            Text("Detected Sources (${parsedBulkUrls.size})", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Spacer(Modifier.height(6.dp))
                            parsedBulkUrls.take(12).forEach { u ->
                                val (cls, label) = BulkUrlParser.classifyUrl(u)
                                val pillColor = when (cls) {
                                    SourceClassification.DIRECT_HTTPS -> StatusEmerald
                                    SourceClassification.BACKEND_YTDLP -> if (backendConfigured) ElectricBlueBright else StatusAmber
                                    SourceClassification.UNSUPPORTED_DRM, SourceClassification.INVALID -> StatusCoral
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        u,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )
                                    StatusPill(label, pillColor)
                                }
                            }
                            if (!backendConfigured && parsedBulkUrls.any { BulkUrlParser.classifyUrl(it).first == SourceClassification.BACKEND_YTDLP }) {
                                Spacer(Modifier.height(6.dp))
                                TextButton(onClick = onOpenIntegrations, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text("Optional: Setup Extractor for non-direct sources")
                                }
                            }
                        }
                    }
                }
                return@LazyColumn
            }
            // Supported Sources & Safeguards Card
            item {
                StudioCard(
                    containerColor = SurfaceLayer2,
                    borderColor = ElectricBlue.copy(alpha = 0.35f),
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(ElectricBlueContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Shield, contentDescription = "Security safeguards", tint = ElectricBlueBright, modifier = Modifier.size(20.dp))
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Authorized Direct Links Only", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                "Supports direct HTTPS video files (MP4, WebM, MOV, MKV, 3GP), official download APIs, and permitted cloud-storage links. Social-media page scraping, DRM bypass, and authentication bypass are blocked.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            // URL Input & Action Controls
            item {
                StudioCard {
                    Text("Video URL", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        placeholder = { Text("https://example.com/path/video.mp4") },
                        singleLine = true,
                        enabled = !isBusy,
                        leadingIcon = { Icon(Icons.Default.Link, contentDescription = null, tint = ElectricBlueBright) },
                        trailingIcon = {
                            if (urlInput.isNotEmpty() && !isBusy) {
                                IconButton(onClick = { urlInput = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear URL")
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("link_url_input"),
                        shape = MaterialTheme.shapes.medium
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(ClipboardManager::class.java)
                                val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                                if (!clipText.isNullOrBlank()) {
                                    urlInput = clipText
                                }
                            },
                            enabled = !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("link_paste_button")
                        ) {
                            Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Paste Link")
                        }
                        Button(
                            onClick = { onValidateLink(urlInput) },
                            enabled = !isBusy && urlInput.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = StudioViolet),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("link_validate_button")
                        ) {
                            Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Validate Link")
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onExtractQualities(urlInput) },
                        enabled = !isBusy && !isExtracting && urlInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("link_extract_qualities_button")
                    ) {
                        if (isExtracting) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Default.HighQuality, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isExtracting) "Checking source & formats..." else "Detect Source & Qualities")
                    }
                    extractedPreview?.let { preview ->
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SurfaceLayer2,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(preview.title.ifBlank { "Extracted Media" }, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${preview.extractor.ifBlank { "yt-dlp" }} · ${formatDuration(preview.durationMs)} · ${preview.formats.size} option(s)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ElectricBlueBright
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    preview.formats.take(3).forEach { fmt ->
                                        FilterChip(
                                            selected = selectedFormatId == fmt.formatId,
                                            onClick = {
                                                selectedFormatId = fmt.formatId
                                                selectedQualityHeight = fmt.height ?: 720
                                            },
                                            label = { Text(fmt.label, maxLines = 1) },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        )
                                    }
                                }
                                Button(
                                    onClick = {
                                        onEnqueueBulkUrls(
                                            listOf(urlInput),
                                            selectedFormatId,
                                            selectedQualityHeight,
                                            "${selectedQualityHeight}p MP4",
                                            rightsConfirmed
                                        )
                                        onOpenBulkQueue()
                                    },
                                    enabled = rightsConfirmed,
                                    colors = ButtonDefaults.buttonColors(containerColor = StudioViolet),
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("send_extracted_to_queue_button")
                                ) {
                                    Text(if (rightsConfirmed) "Send to Bulk Queue" else "Confirm Rights Below First")
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text("Custom Title (optional)") },
                        singleLine = true,
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("link_title_input"),
                        shape = MaterialTheme.shapes.medium
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = categoryInput,
                        onValueChange = { categoryInput = it },
                        label = { Text("Category") },
                        singleLine = true,
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("link_category_input"),
                        shape = MaterialTheme.shapes.medium
                    )
                }
            }

            // Storage Destination Picker
            item {
                StudioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Save Location", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        StatusPill(
                            text = if (availableStorageBytes > 0) "Free: ${formatFileSize(availableStorageBytes)}" else "Storage ready",
                            color = ElectricBlueBright
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DownloadStorageTarget.entries.forEach { target ->
                            val selected = state.storageTarget == target
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) ElectricBlueContainer.copy(alpha = 0.6f) else SurfaceLayer2,
                                border = BorderStroke(1.dp, if (selected) ElectricBlueBright else BorderHairline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag(if (target == DownloadStorageTarget.APP_LOCAL) "storage_local_option" else "storage_folder_option")
                                    .clickable(enabled = !isBusy) {
                                        if (target == DownloadStorageTarget.AUTHORIZED_FOLDER && state.authorizedFolderLabel == null) {
                                            folderPickerLauncher.launch(null)
                                        } else {
                                            onSelectStorageTarget(target, null, null)
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    RadioButton(
                                        selected = selected,
                                        onClick = {
                                            if (target == DownloadStorageTarget.AUTHORIZED_FOLDER && state.authorizedFolderLabel == null) {
                                                folderPickerLauncher.launch(null)
                                            } else {
                                                onSelectStorageTarget(target, null, null)
                                            }
                                        },
                                        enabled = !isBusy
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(target.label, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                        val sub = if (target == DownloadStorageTarget.AUTHORIZED_FOLDER && state.authorizedFolderLabel != null) {
                                            "Folder: ${state.authorizedFolderLabel}"
                                        } else target.subtitle
                                        Text(sub, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    }
                                    if (target == DownloadStorageTarget.AUTHORIZED_FOLDER) {
                                        TextButton(
                                            onClick = { folderPickerLauncher.launch(null) },
                                            enabled = !isBusy,
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Text(if (state.authorizedFolderLabel == null) "Pick" else "Change")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Rights Confirmation & Download CTA
            item {
                StudioCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !isBusy) { rightsConfirmed = !rightsConfirmed }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = rightsConfirmed,
                            onCheckedChange = { rightsConfirmed = it },
                            enabled = !isBusy,
                            modifier = Modifier.testTag("link_rights_checkbox")
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "I own or have explicit permission to download and distribute this video.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            onStartDownload(
                                urlInput,
                                titleInput,
                                categoryInput,
                                rightsConfirmed
                            )
                        },
                        enabled = !isBusy && urlInput.isNotBlank() && rightsConfirmed,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("link_download_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                state.validation?.hasPartialResumeFile == true -> "Resume Download"
                                else -> "Download & Verify Video"
                            }
                        )
                    }
                }
            }

            // Validation Details Card
            state.validation?.let { valRes ->
                item {
                    StudioCard(
                        containerColor = SurfaceLayer2,
                        borderColor = if (valRes.valid) StatusEmerald.copy(alpha = 0.45f) else StatusCoral.copy(alpha = 0.55f)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Link Inspection", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            StatusPill(
                                text = if (valRes.valid) "HTTPS VERIFIED" else "BLOCKED",
                                color = if (valRes.valid) StatusEmerald else StatusCoral
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        if (valRes.valid) {
                            DetailRow("Filename", valRes.filename.ifBlank { "video.mp4" })
                            DetailRow("MIME Type", valRes.mimeType ?: "video/mp4")
                            DetailRow("File Size", if (valRes.contentLengthBytes > 0) formatFileSize(valRes.contentLengthBytes) else "Unknown (limit enforced)")
                            DetailRow("Resume Support", if (valRes.supportsResume) "Yes (HTTP Range)" else "Not advertised")
                            DetailRow("Redirects Checked", "${valRes.redirectCount} hop(s)")
                            if (valRes.availableStorageBytes > 0) {
                                DetailRow("Available Storage", formatFileSize(valRes.availableStorageBytes))
                            }
                            if (valRes.hasPartialResumeFile) {
                                Spacer(Modifier.height(6.dp))
                                StatusPill("PARTIAL FILE: ${formatFileSize(valRes.partialBytesOnDisk)}", StatusAmber)
                            }
                            valRes.warning?.let { warn ->
                                Spacer(Modifier.height(8.dp))
                                Surface(
                                    color = StatusAmber.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = warn,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StatusAmber,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = valRes.error ?: "Validation failed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusCoral
                            )
                        }
                    }
                }
            }

            // Live Download Status / Progress / Cancel / Retry Card
            if (state.phase != DownloadPhase.IDLE) {
                item {
                    val progressKnown = state.totalBytes > 0L
                    val fraction = if (progressKnown) {
                        (state.bytesDownloaded.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    val percent = (fraction * 100f).toInt()

                    StudioCard(borderColor = phaseColor.copy(alpha = 0.5f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Download Status", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            StatusPill(state.phase.label.uppercase(), phaseColor)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(state.statusMessage, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Spacer(Modifier.height(10.dp))

                        if (isBusy && !progressKnown && state.phase == DownloadPhase.DOWNLOADING) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp)),
                                color = ElectricBlueBright,
                                trackColor = SurfaceLayer3
                            )
                        } else if (state.phase in setOf(DownloadPhase.VALIDATING, DownloadPhase.VERIFYING, DownloadPhase.SAVING)) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp)),
                                color = StudioVioletBright,
                                trackColor = SurfaceLayer3
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { if (state.phase == DownloadPhase.COMPLETED) 1f else fraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp)),
                                color = phaseColor,
                                trackColor = SurfaceLayer3
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            MetricMini(
                                label = "Size",
                                value = if (progressKnown) {
                                    "${formatFileSize(state.bytesDownloaded)} / ${formatFileSize(state.totalBytes)}"
                                } else formatFileSize(state.bytesDownloaded)
                            )
                            MetricMini(
                                label = "Speed",
                                value = formatDownloadSpeed(state.speedBytesPerSec)
                            )
                            MetricMini(
                                label = if (progressKnown) "Progress" else "ETA",
                                value = if (progressKnown) {
                                    if (state.phase == DownloadPhase.DOWNLOADING && state.etaSeconds != null) {
                                        "$percent% · ${formatEta(state.etaSeconds)}"
                                    } else "$percent%"
                                } else formatEta(state.etaSeconds)
                            )
                        }

                        state.errorMessage?.let { err ->
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                color = StatusCoral.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusCoral,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        // Cancel & Retry Controls
                        if (isBusy || state.canRetry) {
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (isBusy) {
                                    OutlinedButton(
                                        onClick = onCancelDownload,
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusCoral),
                                        border = BorderStroke(1.dp, StatusCoral.copy(alpha = 0.6f)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("link_cancel_button")
                                    ) {
                                        Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Cancel")
                                    }
                                }
                                if (state.canRetry && !isBusy) {
                                    Button(
                                        onClick = onRetryDownload,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("link_retry_button")
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            if (state.validation?.supportsResume == true && state.bytesDownloaded > 0L)
                                                "Resume / Retry"
                                            else "Retry"
                                        )
                                    }
                                }
                            }
                        }

                        // Strict Verification Pipeline Checklist
                        Spacer(Modifier.height(14.dp))
                        HorizontalDivider(color = BorderHairline)
                        Spacer(Modifier.height(10.dp))
                        Text("Verification Pipeline", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                        Spacer(Modifier.height(6.dp))
                        VerificationRow("1. File exists & signature verified", state.verification.fileExists)
                        VerificationRow("2. Media info inspected (duration & size)", state.verification.mediaInspected)
                        VerificationRow("3. Thumbnail generated", state.verification.thumbnailGenerated)
                        VerificationRow("4. Metadata saved", state.verification.metadataSaved)
                        VerificationRow("5. Added to Video Library", state.verification.addedToLibrary)
                    }
                }
            }

            // Completed Verified Video Card
            state.completedVideo?.let { video ->
                item {
                    StudioCard(
                        containerColor = SurfaceLayer2,
                        borderColor = StatusEmerald.copy(alpha = 0.6f)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            VideoThumbnailBox(
                                base64Thumb = video.thumbnailBase64,
                                modifier = Modifier.size(width = 96.dp, height = 68.dp)
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = video.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${AspectRatioPreset.fromRaw(video.aspectRatio).ratioText} · ${formatDuration(video.durationMs)} · ${formatFileSize(video.fileSizeBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StatusPill("VERIFIED", StatusEmerald)
                                    if (state.duplicateHashDetected) {
                                        StatusPill("DUPLICATE HASH", StatusAmber)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onOpenInAi(video.id) },
                                colors = ButtonDefaults.buttonColors(containerColor = StudioViolet),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("link_open_ai_button")
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("AI Studio")
                            }
                            OutlinedButton(
                                onClick = { onSendToBatch(video.id) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("link_open_batch_button")
                            ) {
                                Icon(Icons.Default.DynamicFeed, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Batch")
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        TextButton(
                            onClick = onOpenInLibrary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("link_open_library_button")
                        ) {
                            Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("View in Video Library")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Text(value, style = MaterialTheme.typography.labelLarge, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MetricMini(label: String, value: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextTertiary)
        Text(value, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
    }
}

@Composable
private fun VerificationRow(label: String, done: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (done) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
            contentDescription = if (done) "Verified" else "Pending",
            tint = if (done) StatusEmerald else TextTertiary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = if (done) TextPrimary else TextSecondary
        )
    }
}
