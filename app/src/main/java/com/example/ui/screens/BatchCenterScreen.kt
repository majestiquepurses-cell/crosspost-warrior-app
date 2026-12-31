package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.viewmodel.StreamUiState

@Composable
fun BatchCenterScreen(
    videosState: StreamUiState<List<VideoRecord>>,
    batchesState: StreamUiState<List<PublishBatch>>,
    jobsState: StreamUiState<List<PublishingJob>>,
    preselectedVideoIds: List<String>,
    busyBatchId: String?,
    onCreateBatch: (String, List<VideoRecord>, List<Platform>, String, Long?) -> Unit,
    onApproveBatch: (PublishBatch) -> Unit,
    onStartOrRetryBatch: (PublishBatch, Boolean) -> Unit
) {
    val videos = (videosState as? StreamUiState.Success)?.data.orEmpty()
    val batches = (batchesState as? StreamUiState.Success)?.data.orEmpty()
    val jobs = (jobsState as? StreamUiState.Success)?.data.orEmpty()

    var showBuilder by remember(preselectedVideoIds) { mutableStateOf(preselectedVideoIds.isNotEmpty()) }
    var batchToApprove by remember { mutableStateOf<PublishBatch?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        SectionHeader(
            title = "Batch Center",
            subtitle = "Autonomy: BATCH · Explicit approval required before publishing",
            trailing = {
                Button(
                    onClick = { showBuilder = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("new_batch_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New Batch")
                }
            }
        )
        Spacer(Modifier.height(12.dp))

        if (batches.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Default.DynamicFeed,
                title = "No publishing batches yet",
                description = "Bundle one or more videos across YouTube, Facebook Pages, and TikTok. Review everything first, then explicitly approve to launch uploads.",
                actionLabel = if (videos.isNotEmpty()) "Create First Batch" else null,
                onAction = if (videos.isNotEmpty()) { { showBuilder = true } } else null
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 28.dp)
            ) {
                items(batches, key = { it.id }) { batch ->
                    val batchJobs = jobs.filter { it.batchId == batch.id }
                    val state = BatchState.fromRaw(batch.state)
                    val progress = if (batch.totalJobs > 0) batch.completedJobs.toFloat() / batch.totalJobs.toFloat() else 0f
                    val hasRetryable = batchJobs.any {
                        it.state in setOf(BatchState.FAILED.name, BatchState.AUTH_REQUIRED.name, BatchState.REVIEW_REQUIRED.name)
                    }
                    val isBusy = busyBatchId == batch.id

                    StudioCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(batch.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                Text(
                                    "${batch.videoIds.size} video(s) · ${batch.platforms.joinToString(", ")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            StatusPill(state.label, batchStateColor(state))
                        }

                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = ElectricBlue,
                            trackColor = SurfaceLayer3
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${batch.completedJobs}/${batch.totalJobs} succeeded · ${batch.failedJobs} failed/attention",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )

                        if (batchJobs.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                batchJobs.forEach { job ->
                                    val jState = BatchState.fromRaw(job.state)
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = SurfaceLayer2,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    "${Platform.fromRaw(job.platform).label} · ${job.videoTitle}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = TextPrimary,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                StatusPill(jState.label, batchStateColor(jState))
                                            }
                                            if (!job.lastError.isNullOrBlank()) {
                                                Spacer(Modifier.height(4.dp))
                                                Text(job.lastError, style = MaterialTheme.typography.bodySmall, color = StatusAmber)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!batch.approved) {
                                Button(
                                    onClick = { batchToApprove = batch },
                                    colors = ButtonDefaults.buttonColors(containerColor = StatusEmerald, contentColor = ObsidianBackground),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("approve_batch_button")
                                ) {
                                    Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Review & Approve")
                                }
                            } else {
                                Button(
                                    onClick = { onStartOrRetryBatch(batch, false) },
                                    enabled = !isBusy,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("start_batch_upload_button")
                                ) {
                                    if (isBusy) CircularProgressIndicator(Modifier.size(16.dp), color = TextPrimary, strokeWidth = 2.dp)
                                    else Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isBusy) "Uploading..." else "Start Upload")
                                }
                                if (hasRetryable) {
                                    OutlinedButton(
                                        onClick = { onStartOrRetryBatch(batch, true) },
                                        enabled = !isBusy,
                                        modifier = Modifier.heightIn(min = 48.dp).testTag("retry_failed_only_button")
                                    ) {
                                        Text("Retry Failed")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Batch Builder Dialog
    if (showBuilder) {
        var batchName by remember { mutableStateOf("Batch ${batches.size + 1}") }
        var pickedVideoIds by remember { mutableStateOf(preselectedVideoIds.toSet().ifEmpty { videos.take(1).map { it.id }.toSet() }) }
        var pickedPlatforms by remember { mutableStateOf(setOf(Platform.YOUTUBE)) }
        var privacy by remember { mutableStateOf("unlisted") }

        AlertDialog(
            onDismissRequest = { showBuilder = false },
            containerColor = SurfaceLayer2,
            title = { Text("Create Publishing Batch") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = batchName, onValueChange = { batchName = it }, label = { Text("Batch Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Videos", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    if (videos.isEmpty()) {
                        Text("Import videos in Library first.", style = MaterialTheme.typography.bodySmall, color = StatusAmber)
                    } else {
                        Column(modifier = Modifier.heightIn(max = 150.dp)) {
                            videos.forEach { v ->
                                val checked = v.id in pickedVideoIds
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        pickedVideoIds = if (checked) pickedVideoIds - v.id else pickedVideoIds + v.id
                                    }
                                ) {
                                    Checkbox(checked = checked, onCheckedChange = {
                                        pickedVideoIds = if (it) pickedVideoIds + v.id else pickedVideoIds - v.id
                                    })
                                    Text(v.title, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                }
                            }
                        }
                    }
                    Text("Platforms", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Platform.entries.forEach { p ->
                            FilterChip(
                                selected = p in pickedPlatforms,
                                onClick = { pickedPlatforms = if (p in pickedPlatforms) pickedPlatforms - p else pickedPlatforms + p },
                                label = { Text(p.shortLabel) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                    Text("Privacy Setting", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("private", "unlisted", "public").forEach { mode ->
                            FilterChip(
                                selected = privacy == mode,
                                onClick = { privacy = mode },
                                label = { Text(mode.replaceFirstChar { it.uppercase() }) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = pickedVideoIds.isNotEmpty() && pickedPlatforms.isNotEmpty(),
                    onClick = {
                        val selectedVids = videos.filter { it.id in pickedVideoIds }
                        onCreateBatch(batchName, selectedVids, pickedPlatforms.toList(), privacy, null)
                        showBuilder = false
                    }
                ) { Text("Create for Review") }
            },
            dismissButton = { TextButton(onClick = { showBuilder = false }) { Text("Cancel") } }
        )
    }

    // Explicit Approval Gate Dialog
    batchToApprove?.let { b ->
        AlertDialog(
            onDismissRequest = { batchToApprove = null },
            containerColor = SurfaceLayer2,
            title = { Text("Explicit Publishing Approval") },
            text = {
                Text(
                    "You are approving '${b.name}' containing ${b.totalJobs} destination job(s) across ${b.platforms.joinToString(", ")}. Public uploads require your explicit consent and will run independently with duplicate-post protection.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = StatusEmerald, contentColor = ObsidianBackground),
                    onClick = {
                        onApproveBatch(b)
                        batchToApprove = null
                    },
                    modifier = Modifier.testTag("confirm_explicit_batch_approval")
                ) { Text("I Approve This Batch") }
            },
            dismissButton = { TextButton(onClick = { batchToApprove = null }) { Text("Cancel") } }
        )
    }
}
