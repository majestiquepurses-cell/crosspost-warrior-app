package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.viewmodel.StreamUiState

@Composable
fun LibraryScreen(
    videosState: StreamUiState<List<VideoRecord>>,
    isImporting: Boolean,
    onImportUri: (Uri, Boolean, String) -> Unit,
    onImportUrl: (String, String, String, Boolean) -> Unit,
    onOpenImportLink: () -> Unit = {},
    onRenameUpdate: (String, String, String, String, String) -> Unit,
    onDeleteVideo: (String, String) -> Unit,
    onOpenInEditor: (String) -> Unit,
    onOpenInAi: (String) -> Unit,
    onSendSelectionToBatch: (List<String>) -> Unit,
    onSendSelectionToAi: (List<String>) -> Unit = {},
    onOpenBulkDownloads: () -> Unit = {}
) {
    val allVideos = (videosState as? StreamUiState.Success)?.data.orEmpty()

    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf("ALL") }
    var sortBy by remember { mutableStateOf("NEWEST") }
    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }

    var showImportSheet by remember { mutableStateOf(false) }
    var showUrlDialog by remember { mutableStateOf(false) }
    var pendingPickedUri by remember { mutableStateOf<Uri?>(null) }
    var rightsChecked by remember { mutableStateOf(false) }
    var importCategory by remember { mutableStateOf("General") }
    var editingVideo by remember { mutableStateOf<VideoRecord?>(null) }
    var deletingVideo by remember { mutableStateOf<VideoRecord?>(null) }

    // Zero-permission Android Photo Picker (Google Play policy compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pendingPickedUri = uri
            rightsChecked = false
            showImportSheet = true
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingPickedUri = uri
            rightsChecked = false
            showImportSheet = true
        }
    }

    val duplicateHashes = remember(allVideos) {
        allVideos.groupingBy { it.sha256Hash }.eachCount().filterValues { it > 1 }.keys
    }

    val filtered = remember(allVideos, searchQuery, activeFilter, sortBy) {
        allVideos
            .filter { v ->
                val matchesQuery = searchQuery.isBlank() ||
                    v.title.contains(searchQuery, ignoreCase = true) ||
                    v.category.contains(searchQuery, ignoreCase = true) ||
                    v.tags.any { it.contains(searchQuery, ignoreCase = true) }
                val matchesFilter = when (activeFilter) {
                    "READY" -> v.processingStatus == "READY"
                    "PORTRAIT" -> v.aspectRatio == AspectRatioPreset.PORTRAIT.name
                    "LANDSCAPE" -> v.aspectRatio == AspectRatioPreset.LANDSCAPE.name
                    "SQUARE" -> v.aspectRatio == AspectRatioPreset.SQUARE.name
                    else -> true
                }
                matchesQuery && matchesFilter
            }
            .let { list ->
                when (sortBy) {
                    "TITLE" -> list.sortedBy { it.title.lowercase() }
                    "SIZE" -> list.sortedByDescending { it.fileSizeBytes }
                    "DURATION" -> list.sortedByDescending { it.durationMs }
                    else -> list
                }
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        SectionHeader(
            title = "Video Library",
            subtitle = "${allVideos.size} authorized asset(s) · Local-first storage",
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = {
                            multiSelectMode = !multiSelectMode
                            if (!multiSelectMode) selectedIds = emptySet()
                        },
                        modifier = Modifier.testTag("library_multiselect_button")
                    ) {
                        Icon(
                            if (multiSelectMode) Icons.Default.Close else Icons.Default.Checklist,
                            contentDescription = "Toggle multi-select",
                            tint = if (multiSelectMode) ElectricBlueBright else TextSecondary
                        )
                    }
                    IconButton(
                        onClick = onOpenImportLink,
                        modifier = Modifier.testTag("library_url_import_button")
                    ) {
                        Icon(Icons.Default.Link, contentDescription = "Import from Link", tint = ElectricBlueBright)
                    }
                }
            }
        )

        Spacer(Modifier.height(10.dp))

        // Import Action Bar
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    },
                    enabled = !isImporting,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("import_photo_picker_button")
                ) {
                    Icon(Icons.Default.VideoCall, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isImporting) "Inspecting..." else "Pick Video")
                }
                OutlinedButton(
                    onClick = { documentPickerLauncher.launch(arrayOf("video/*")) },
                    enabled = !isImporting,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("import_document_button")
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Files")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(
                    onClick = onOpenImportLink,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = ElectricBlueContainer,
                        contentColor = ElectricBlueBright
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("library_import_link_button")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Universal Link")
                }
                OutlinedButton(
                    onClick = onOpenBulkDownloads,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("library_bulk_queue_button")
                ) {
                    Icon(Icons.Default.Downloading, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Queue")
                }
            }
        }

        if (multiSelectMode && selectedIds.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        onSendSelectionToAi(selectedIds.toList())
                        multiSelectMode = false
                        selectedIds = emptySet()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StudioViolet),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("send_selected_to_ai_button")
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Batch AI (${selectedIds.size})")
                }
                Button(
                    onClick = {
                        onSendSelectionToBatch(selectedIds.toList())
                        multiSelectMode = false
                        selectedIds = emptySet()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("send_selected_to_batch_button")
                ) {
                    Icon(Icons.Default.DynamicFeed, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Batch Publish")
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search title, category, or tags...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("library_search_input"),
            shape = MaterialTheme.shapes.medium
        )

        Spacer(Modifier.height(8.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val filters = listOf("ALL" to "All", "READY" to "Ready", "PORTRAIT" to "9:16", "LANDSCAPE" to "16:9", "SQUARE" to "1:1")
            items(filters) { (key, label) ->
                FilterChip(
                    selected = activeFilter == key,
                    onClick = { activeFilter = key },
                    label = { Text(label) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
            val sorts = listOf("NEWEST" to "Newest", "TITLE" to "A–Z", "SIZE" to "Largest", "DURATION" to "Longest")
            items(sorts) { (key, label) ->
                AssistChip(
                    onClick = { sortBy = key },
                    label = { Text("Sort: $label") },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = if (sortBy == key) ElectricBlueContainer else SurfaceLayer2
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        when (videosState) {
            is StreamUiState.Loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ElectricBlue)
                }
            }
            is StreamUiState.Error -> {
                EmptyStatePanel(
                    icon = Icons.Default.ErrorOutline,
                    title = "Unable to load library",
                    description = videosState.message
                )
            }
            is StreamUiState.Success -> {
                if (filtered.isEmpty()) {
                    EmptyStatePanel(
                        icon = Icons.Default.VideoLibrary,
                        title = if (allVideos.isEmpty()) "Your vault is empty" else "No matching videos",
                        description = if (allVideos.isEmpty()) {
                            "Import an authorized video with Android's zero-permission Photo Picker or paste a verified HTTPS URL."
                        } else "Try clearing search or aspect filters.",
                        actionLabel = if (allVideos.isEmpty()) "Pick First Video" else null,
                        onAction = if (allVideos.isEmpty()) {
                            { photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
                        } else null
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        items(filtered, key = { it.id }) { video ->
                            val isSelected = video.id in selectedIds
                            val isDuplicate = video.sha256Hash in duplicateHashes && video.sha256Hash.isNotBlank()
                            StudioCard(
                                containerColor = if (isSelected) ElectricBlueContainer.copy(alpha = 0.55f) else SurfaceLayer1,
                                borderColor = if (isSelected) ElectricBlue else BorderHairline,
                                contentPadding = PaddingValues(12.dp),
                                modifier = Modifier.clickable {
                                    if (multiSelectMode) {
                                        selectedIds = if (isSelected) selectedIds - video.id else selectedIds + video.id
                                    } else {
                                        onOpenInEditor(video.id)
                                    }
                                }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    VideoThumbnailBox(
                                        base64Thumb = video.thumbnailBase64,
                                        modifier = Modifier.size(width = 88.dp, height = 64.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = video.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${AspectRatioPreset.fromRaw(video.aspectRatio).ratioText} · ${formatDuration(video.durationMs)} · ${formatFileSize(video.fileSizeBytes)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            StatusPill(video.processingStatus, if (video.processingStatus == "READY") StatusEmerald else ElectricBlueBright)
                                            if (isDuplicate) StatusPill("DUPLICATE", StatusAmber)
                                        }
                                    }
                                    if (multiSelectMode) {
                                        Checkbox(
                                            checked = isSelected,
                                            onCheckedChange = {
                                                selectedIds = if (it) selectedIds + video.id else selectedIds - video.id
                                            }
                                        )
                                    }
                                }
                                if (!multiSelectMode) {
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        TextButton(onClick = { onOpenInEditor(video.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                            Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Edit")
                                        }
                                        TextButton(onClick = { onOpenInAi(video.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = StudioVioletBright, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("AI Optimize", color = StudioVioletBright)
                                        }
                                        Row {
                                            IconButton(onClick = { editingVideo = video }) {
                                                Icon(Icons.Default.Edit, contentDescription = "Rename or tag video", tint = TextSecondary)
                                            }
                                            IconButton(onClick = { deletingVideo = video }) {
                                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete video", tint = StatusCoral)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Rights Confirmation Dialog for Picked Video
    if (showImportSheet && pendingPickedUri != null) {
        AlertDialog(
            onDismissRequest = { showImportSheet = false; pendingPickedUri = null },
            containerColor = SurfaceLayer2,
            title = { Text("Confirm Distribution Rights") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Crosspost Warrior only processes and distributes content you own or have explicit permission to share.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = importCategory,
                        onValueChange = { importCategory = it },
                        label = { Text("Category") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { rightsChecked = !rightsChecked }) {
                        Checkbox(checked = rightsChecked, onCheckedChange = { rightsChecked = it })
                        Text("I own or have permission to distribute this video.", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = rightsChecked,
                    onClick = {
                        val uri = pendingPickedUri!!
                        showImportSheet = false
                        pendingPickedUri = null
                        onImportUri(uri, true, importCategory.ifBlank { "General" })
                    },
                    modifier = Modifier.testTag("confirm_rights_import_button")
                ) { Text("Import Video") }
            },
            dismissButton = {
                TextButton(onClick = { showImportSheet = false; pendingPickedUri = null }) { Text("Cancel") }
            }
        )
    }

    // Safe HTTPS URL Import Dialog
    if (showUrlDialog) {
        var rawUrl by remember { mutableStateOf("") }
        var urlTitle by remember { mutableStateOf("") }
        var urlCategory by remember { mutableStateOf("General") }
        var urlRights by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            containerColor = SurfaceLayer2,
            title = { Text("Import Authorized HTTPS URL") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Protected by SSRF & DNS-rebinding guards. Private IPs, localhost, and non-HTTPS schemes are blocked.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    OutlinedTextField(value = rawUrl, onValueChange = { rawUrl = it }, label = { Text("https://... video URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = urlTitle, onValueChange = { urlTitle = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = urlCategory, onValueChange = { urlCategory = it }, label = { Text("Category") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { urlRights = !urlRights }) {
                        Checkbox(checked = urlRights, onCheckedChange = { urlRights = it })
                        Text("I confirm permission to distribute this URL.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = urlRights && rawUrl.isNotBlank(),
                    onClick = {
                        onImportUrl(rawUrl, urlTitle, urlCategory, true)
                        showUrlDialog = false
                    }
                ) { Text("Validate & Add") }
            },
            dismissButton = { TextButton(onClick = { showUrlDialog = false }) { Text("Cancel") } }
        )
    }

    // Edit/Rename Video Dialog
    editingVideo?.let { v ->
        var newTitle by remember(v.id) { mutableStateOf(v.title) }
        var newCat by remember(v.id) { mutableStateOf(v.category) }
        var newTags by remember(v.id) { mutableStateOf(v.tags.joinToString(", ")) }
        var newNotes by remember(v.id) { mutableStateOf(v.notes.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editingVideo = null },
            containerColor = SurfaceLayer2,
            title = { Text("Edit Video Details") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = newCat, onValueChange = { newCat = it }, label = { Text("Category") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = newTags, onValueChange = { newTags = it }, label = { Text("Tags (comma separated)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = newNotes, onValueChange = { newNotes = it }, label = { Text("AI Context Notes") }, maxLines = 3, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    onRenameUpdate(v.id, newTitle, newCat, newTags, newNotes)
                    editingVideo = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingVideo = null }) { Text("Cancel") } }
        )
    }

    // Delete Confirmation Dialog
    deletingVideo?.let { v ->
        AlertDialog(
            onDismissRequest = { deletingVideo = null },
            containerColor = SurfaceLayer2,
            title = { Text("Remove from Library?") },
            text = { Text("This deletes the cloud metadata record for '${v.title}'. Your original video file on device is untouched.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = StatusCoral),
                    onClick = {
                        onDeleteVideo(v.id, v.title)
                        deletingVideo = null
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingVideo = null }) { Text("Cancel") } }
        )
    }
}
