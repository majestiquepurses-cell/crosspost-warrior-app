package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*

@Composable
fun BulkDownloadManagerScreen(
    queue: List<BulkQueueItem>,
    queueRunning: Boolean,
    backendUrlConfigured: Boolean,
    onStartQueue: () -> Unit,
    onCancelItem: (String) -> Unit,
    onRetryItem: (String) -> Unit,
    onRemoveItem: (String) -> Unit,
    onClearCompleted: () -> Unit,
    onOpenUniversalDownloader: () -> Unit,
    onOpenIntegrations: () -> Unit,
    onOpenInAi: (List<String>) -> Unit,
    onSendToBatch: (List<String>) -> Unit,
    maxConcurrency: Int = 2,
    onSetConcurrency: (Int) -> Unit = {},
    onPauseItem: (String) -> Unit = {},
    onBack: () -> Unit
) {
    val overall = BulkUrlParser.computeOverallProgress(queue)
    val completedIds = queue.mapNotNull { it.verifiedVideoId }
    val activeCount = queue.count { it.status in setOf(QueueItemStatus.EXTRACTING, QueueItemStatus.DOWNLOADING, QueueItemStatus.PROCESSING_FFMPEG, QueueItemStatus.VERIFYING) }
    val queuedCount = queue.count { it.status == QueueItemStatus.QUEUED }
    val failedCount = queue.count { it.status in setOf(QueueItemStatus.FAILED, QueueItemStatus.BACKEND_REQUIRED) }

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
            IconButton(onClick = onBack, modifier = Modifier.testTag("bulk_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            SectionHeader(
                title = "Bulk Download Manager",
                subtitle = "${queue.size} item(s) · $activeCount active · ${completedIds.size} verified"
            )
        }
        Spacer(Modifier.height(10.dp))

        // Overall Progress Summary Card
        StudioCard(containerColor = SurfaceLayer2) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Overall Queue Progress", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                StatusPill(
                    text = if (queueRunning) "RUNNING" else "${(overall * 100).toInt()}%",
                    color = if (queueRunning) ElectricBlueBright else StatusEmerald
                )
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { overall },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp)),
                color = ElectricBlueBright,
                trackColor = SurfaceLayer3
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Queued: $queuedCount", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Text("Verified: ${completedIds.size}", style = MaterialTheme.typography.labelSmall, color = StatusEmerald)
                Text("Attention: $failedCount", style = MaterialTheme.typography.labelSmall, color = if (failedCount > 0) StatusCoral else TextTertiary)
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Concurrency:", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                listOf(1, 2, 3).forEach { n ->
                    FilterChip(
                        selected = maxConcurrency == n,
                        onClick = { onSetConcurrency(n) },
                        label = { Text("$n×") },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onStartQueue,
                    enabled = queuedCount > 0 && !queueRunning,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("bulk_start_queue_button")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Start Queue")
                }
                OutlinedButton(
                    onClick = onOpenUniversalDownloader,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("bulk_add_links_button")
                ) {
                    Icon(Icons.Default.AddLink, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Links")
                }
            }
            if (queue.any { it.status == QueueItemStatus.COMPLETED || it.status == QueueItemStatus.SKIPPED_DUPLICATE }) {
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = onClearCompleted,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("bulk_clear_completed_button")
                ) {
                    Text("Clear Completed / Duplicates")
                }
            }
        }

        if (completedIds.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            StudioCard(
                containerColor = ElectricBlueContainer.copy(alpha = 0.7f),
                borderColor = StatusEmerald.copy(alpha = 0.5f),
                contentPadding = PaddingValues(12.dp)
            ) {
                Text(
                    "${completedIds.size} verified video(s) ready in Video Library",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onOpenInAi(completedIds) },
                        colors = ButtonDefaults.buttonColors(containerColor = StudioViolet),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("bulk_verified_to_ai_button")
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Batch AI Meta")
                    }
                    OutlinedButton(
                        onClick = { onSendToBatch(completedIds) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("bulk_verified_to_batch_button")
                    ) {
                        Icon(Icons.Default.DynamicFeed, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Batch Publish")
                    }
                }
            }
        }

        if (!backendUrlConfigured) {
            var hideNotice by remember { mutableStateOf(false) }
            if (!hideNotice) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = SurfaceLayer2,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, BorderHairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Extractor Not Configured · Optional",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                        Text(
                            "Direct HTTPS links download natively on-device right now. Connect a deployed Cloud Run backend later when you want yt-dlp/FFmpeg extraction.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = onOpenIntegrations, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Setup")
                            }
                            TextButton(
                                onClick = { hideNotice = true },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("bulk_configure_later_button")
                            ) {
                                Text("Configure Later", color = TextSecondary)
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        if (queue.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Default.QueuePlayNext,
                title = "Download queue is empty",
                description = "Paste multiple direct HTTPS URLs, import a .txt link list in Universal Link Downloader, or select videos in Viral Discovery.",
                actionLabel = "Open Link Downloader",
                onAction = onOpenUniversalDownloader
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(queue, key = { it.id }) { item ->
                    val statusColor = when (item.status) {
                        QueueItemStatus.COMPLETED -> StatusEmerald
                        QueueItemStatus.DOWNLOADING, QueueItemStatus.EXTRACTING, QueueItemStatus.PROCESSING_FFMPEG, QueueItemStatus.VERIFYING -> ElectricBlueBright
                        QueueItemStatus.PAUSED, QueueItemStatus.SKIPPED_DUPLICATE, QueueItemStatus.CANCELLED, QueueItemStatus.BACKEND_REQUIRED -> StatusAmber
                        QueueItemStatus.FAILED -> StatusCoral
                        QueueItemStatus.QUEUED -> TextSecondary
                    }
                    val isBusy = item.status in setOf(
                        QueueItemStatus.EXTRACTING,
                        QueueItemStatus.DOWNLOADING,
                        QueueItemStatus.PROCESSING_FFMPEG,
                        QueueItemStatus.VERIFYING
                    )

                    StudioCard(contentPadding = PaddingValues(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title.ifBlank { item.url }, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${item.sourceLabel} · ${item.qualityLabel}", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                            }
                            StatusPill(item.status.label.uppercase(), statusColor)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(item.statusMessage, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 2)

                        if (isBusy || item.status == QueueItemStatus.COMPLETED) {
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { item.progressFraction },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                color = statusColor,
                                trackColor = SurfaceLayer3
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                val sizeStr = if (item.totalBytes > 0L) {
                                    "${formatFileSize(item.bytesDownloaded)} / ${formatFileSize(item.totalBytes)}"
                                } else formatFileSize(item.bytesDownloaded)
                                Text(sizeStr, style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                                Text(formatDownloadSpeed(item.speedBytesPerSec), style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                            }
                        }

                        item.errorMessage?.let { err ->
                            Spacer(Modifier.height(4.dp))
                            Text(err, style = MaterialTheme.typography.bodySmall, color = StatusCoral)
                        }

                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (isBusy) {
                                TextButton(onClick = { onPauseItem(item.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text("Pause", color = StatusAmber)
                                }
                                TextButton(onClick = { onCancelItem(item.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text("Cancel", color = StatusCoral)
                                }
                            }
                            if (item.status in setOf(QueueItemStatus.PAUSED, QueueItemStatus.FAILED, QueueItemStatus.CANCELLED, QueueItemStatus.BACKEND_REQUIRED)) {
                                TextButton(onClick = { onRetryItem(item.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text(if (item.status == QueueItemStatus.PAUSED) "Resume" else "Retry / Resume", color = ElectricBlueBright)
                                }
                            }
                            item.verifiedVideoId?.let { vidId ->
                                TextButton(onClick = { onOpenInAi(listOf(vidId)) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text("AI Studio", color = StudioVioletBright)
                                }
                                TextButton(onClick = { onSendToBatch(listOf(vidId)) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text("Batch")
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { onRemoveItem(item.id) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Remove from queue", tint = TextTertiary)
                            }
                        }
                    }
                }
            }
        }
    }
}
