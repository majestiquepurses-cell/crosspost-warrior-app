package com.example.ui.screens

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.viewmodel.StreamUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoEditorScreen(
    videosState: StreamUiState<List<VideoRecord>>,
    selectedVideoId: String?,
    onSelectVideo: (String) -> Unit,
    onSavePrep: (VideoRecord, AspectRatioPreset, ExportQualityPreset, Long, Long, Long?) -> Unit,
    onBack: () -> Unit
) {
    val videos = (videosState as? StreamUiState.Success)?.data.orEmpty()
    val video = videos.firstOrNull { it.id == selectedVideoId } ?: videos.firstOrNull()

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
            SectionHeader(title = "Video Editor", subtitle = "Trim, aspect presets & Galaxy A52 export prep")
        }
        Spacer(Modifier.height(10.dp))

        if (videos.isEmpty() || video == null) {
            EmptyStatePanel(
                icon = Icons.Default.VideoSettings,
                title = "No video selected",
                description = "Import a video in Library first to preview, trim, capture a thumbnail frame, and verify export presets."
            )
            return
        }

        // Video selector pills
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(videos, key = { it.id }) { item ->
                FilterChip(
                    selected = item.id == video.id,
                    onClick = { onSelectVideo(item.id) },
                    label = { Text(item.title.take(20)) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        var aspectPreset by remember(video.id) { mutableStateOf(AspectRatioPreset.fromRaw(video.aspectRatio)) }
        var qualityPreset by remember(video.id) { mutableStateOf(ExportQualityPreset.fromRaw(video.exportPreset)) }
        val maxMs = video.durationMs.coerceAtLeast(1000L).toFloat()
        var trimRange by remember(video.id) {
            val start = (video.trimStartMs ?: 0L).toFloat().coerceIn(0f, maxMs)
            val end = (video.trimEndMs ?: maxMs.toLong()).toFloat().coerceIn(start, maxMs)
            mutableStateOf(start..end)
        }
        var thumbPositionMs by remember(video.id) { mutableStateOf(minOf(1000L, video.durationMs / 2L).toFloat()) }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            // Live Preview Player
            item {
                StudioCard(contentPadding = PaddingValues(10.dp)) {
                    if (video.localUri.startsWith("content://") ||
                        video.localUri.startsWith("file://") ||
                        video.localUri.startsWith("https://")
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(210.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(ObsidianBackground)
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        val controller = MediaController(ctx)
                                        controller.setAnchorView(this)
                                        setMediaController(controller)
                                        setVideoURI(Uri.parse(video.localUri))
                                        setOnPreparedListener { mp ->
                                            mp.isLooping = false
                                            seekTo(500)
                                        }
                                    }
                                },
                                update = { view ->
                                    if (view.tag != video.localUri) {
                                        view.tag = video.localUri
                                        view.setVideoURI(Uri.parse(video.localUri))
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    } else {
                        VideoThumbnailBox(video.thumbnailBase64, Modifier.fillMaxWidth().height(180.dp))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${video.width}×${video.height} · ${video.mimeType}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Text(formatFileSize(video.fileSizeBytes), style = MaterialTheme.typography.labelMedium, color = ElectricBlueBright)
                    }
                }
            }

            // Trim Range
            item {
                StudioCard {
                    Text("Trim Window", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${formatDuration(trimRange.start.toLong())} → ${formatDuration(trimRange.endInclusive.toLong())} (of ${formatDuration(video.durationMs)})",
                        style = MaterialTheme.typography.bodySmall,
                        color = ElectricBlueBright
                    )
                    RangeSlider(
                        value = trimRange,
                        onValueChange = { trimRange = it },
                        valueRange = 0f..maxMs,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Thumbnail Frame Scrub
            item {
                StudioCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        VideoThumbnailBox(video.thumbnailBase64, Modifier.size(width = 78.dp, height = 56.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Thumbnail Frame", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text("Capture at ${formatDuration(thumbPositionMs.toLong())}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                    }
                    Slider(
                        value = thumbPositionMs,
                        onValueChange = { thumbPositionMs = it },
                        valueRange = 0f..maxMs
                    )
                }
            }

            // Aspect Ratio Preset
            item {
                StudioCard {
                    Text("Aspect Ratio & Framing Preset", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AspectRatioPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = aspectPreset == preset,
                                onClick = { aspectPreset = preset },
                                label = { Text("${preset.label} ${preset.ratioText}") },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            }

            // Export Quality Preset (Galaxy A52 friendly)
            item {
                StudioCard {
                    Text("Export Quality Preset", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text("Tuned for Android 14 / 8 GB RAM thermal & battery limits.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExportQualityPreset.entries.forEach { preset ->
                            val selected = qualityPreset == preset
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = if (selected) ElectricBlueContainer else SurfaceLayer2,
                                border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) ElectricBlue else BorderHairline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { qualityPreset = preset }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(preset.label, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                        Text(preset.summary, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    }
                                    RadioButton(selected = selected, onClick = { qualityPreset = preset })
                                }
                            }
                        }
                    }
                }
            }

            // Save Button
            item {
                Button(
                    onClick = {
                        onSavePrep(
                            video,
                            aspectPreset,
                            qualityPreset,
                            trimRange.start.toLong(),
                            trimRange.endInclusive.toLong(),
                            thumbPositionMs.toLong()
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("save_editor_prep_button")
                ) {
                    Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Verify & Save Prepared Settings")
                }
            }
        }
    }
}
