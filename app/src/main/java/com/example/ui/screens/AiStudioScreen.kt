package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.viewmodel.AiOperationState
import com.example.viewmodel.StreamUiState

@Composable
fun AiStudioScreen(
    videosState: StreamUiState<List<VideoRecord>>,
    metadataState: StreamUiState<List<MetadataPackage>>,
    selectedVideoId: String?,
    aiState: AiOperationState,
    onSelectVideo: (String) -> Unit,
    onGenerateForPlatform: (VideoRecord, Platform, String) -> Unit,
    onSaveMetadata: (MetadataPackage, Boolean) -> Unit,
    batchVideoIds: List<String> = emptyList(),
    batchAiProgress: Pair<Int, Int>? = null,
    onGenerateBatchMetadata: (List<VideoRecord>, Platform, String) -> Unit = { _, _, _ -> },
    onClearBatchSelection: () -> Unit = {},
    onOpenResearchAssistant: () -> Unit = {}
) {
    val videos = (videosState as? StreamUiState.Success)?.data.orEmpty()
    val packages = (metadataState as? StreamUiState.Success)?.data.orEmpty()
    val video = videos.firstOrNull { it.id == selectedVideoId } ?: videos.firstOrNull()

    var selectedPlatform by remember { mutableStateOf(Platform.YOUTUBE) }
    var selectedTone by remember { mutableStateOf("Engaging") }
    val tones = listOf("Engaging", "Educational", "Professional", "Concise", "Storytelling")

    val existingPkg = remember(video?.id, selectedPlatform, packages) {
        if (video == null) null
        else packages.firstOrNull { it.videoId == video.id && it.platform == selectedPlatform.name }
    }

    var title by remember(existingPkg?.id, existingPkg?.updatedAt, selectedPlatform, video?.id) {
        mutableStateOf(existingPkg?.title ?: video?.title.orEmpty())
    }
    var description by remember(existingPkg?.id, existingPkg?.updatedAt, selectedPlatform, video?.id) {
        mutableStateOf(existingPkg?.description.orEmpty())
    }
    var hashtagsCsv by remember(existingPkg?.id, existingPkg?.updatedAt, selectedPlatform, video?.id) {
        mutableStateOf(existingPkg?.hashtags?.joinToString(" ").orEmpty())
    }
    var shortCaption by remember(existingPkg?.id, existingPkg?.updatedAt, selectedPlatform, video?.id) {
        mutableStateOf(existingPkg?.shortCaption.orEmpty())
    }
    var longCaption by remember(existingPkg?.id, existingPkg?.updatedAt, selectedPlatform, video?.id) {
        mutableStateOf(existingPkg?.longCaption.orEmpty())
    }

    val previewPainter = if (LocalInspectionMode.current) painterResource(R.drawable.img_ai_banner) else null

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(132.dp)
                    .clip(MaterialTheme.shapes.extraLarge)
            ) {
                AsyncImage(
                    model = R.drawable.img_ai_banner,
                    contentDescription = "Gemini AI Studio banner",
                    placeholder = previewPainter,
                    error = previewPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(ObsidianBackground.copy(alpha = 0.9f), Color.Transparent)
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    StatusPill("FIREBASE AI LOGIC · FREE-TIER PRIORITIZED", StudioVioletBright)
                    Text("Gemini AI Studio", style = MaterialTheme.typography.headlineLarge, color = TextPrimary)
                    Text("Platform-optimized metadata & quality scoring", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onOpenResearchAssistant,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ai_studio_open_assistant_button")
            ) {
                Icon(Icons.Default.Psychology, contentDescription = null, tint = StudioVioletBright, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Open Gemini Research Assistant")
            }
        }

        if (batchVideoIds.isNotEmpty()) {
            val batchVideos = videos.filter { it.id in batchVideoIds }
            item {
                StudioCard(containerColor = SurfaceLayer2, borderColor = StudioViolet.copy(alpha = 0.55f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Batch AI Metadata (${batchVideos.size} video(s))", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                "Generates ${selectedPlatform.label} copy ($selectedTone tone) for every selected video as drafts pending your review.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        IconButton(onClick = onClearBatchSelection) {
                            Icon(Icons.Default.Close, contentDescription = "Clear batch selection", tint = TextSecondary)
                        }
                    }
                    batchAiProgress?.let { (done, total) ->
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { if (total > 0) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                            color = StudioVioletBright,
                            trackColor = SurfaceLayer3
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("Optimizing $done of $total...", style = MaterialTheme.typography.labelSmall, color = StudioVioletBright)
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { onGenerateBatchMetadata(batchVideos, selectedPlatform, selectedTone) },
                        enabled = !aiState.running && batchVideos.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = StudioViolet),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ai_batch_generate_button")
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Generate Batch ${selectedPlatform.label} Metadata")
                    }
                }
            }
        }

        if (videos.isEmpty() || video == null) {
            item {
                EmptyStatePanel(
                    icon = Icons.Default.AutoAwesome,
                    title = "Select a video to optimize",
                    description = "Import an authorized video in Library first. Gemini will generate tailored titles, descriptions, hashtags, captions, and explainable quality scores."
                )
            }
            return@LazyColumn
        }

        // Video picker
        item {
            Text("Target Video", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(videos, key = { it.id }) { item ->
                    FilterChip(
                        selected = item.id == video.id,
                        onClick = { onSelectVideo(item.id) },
                        label = { Text(item.title.take(22)) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
        }

        // Platform selector tabs
        item {
            TabRow(
                selectedTabIndex = selectedPlatform.ordinal,
                containerColor = SurfaceLayer1,
                contentColor = ElectricBlueBright,
                modifier = Modifier.clip(MaterialTheme.shapes.medium)
            ) {
                Platform.entries.forEach { p ->
                    Tab(
                        selected = selectedPlatform == p,
                        onClick = { selectedPlatform = p },
                        text = { Text(p.label, maxLines = 1) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            var formatPreview by remember { mutableStateOf("YouTube Shorts") }
            val formats = listOf("YouTube Shorts", "TikTok", "Instagram Reels", "Facebook Reels")
            val formatHint = when (formatPreview) {
                "YouTube Shorts" -> "9:16 · ≤60s · Hook in title (<60 chars) · Stored under YouTube"
                "TikTok" -> "9:16 · Short punchy caption + 3–5 relevant hashtags"
                "Instagram Reels" -> "9:16 · Cover-text hook + clean caption (direct IG publish requires Meta Business review)"
                else -> "9:16 · Page Reels description + clear call-to-action"
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(formats) { fmt ->
                    AssistChip(
                        onClick = { formatPreview = fmt },
                        label = { Text(fmt) },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = if (formatPreview == fmt) StudioViolet.copy(alpha = 0.25f) else SurfaceLayer2
                        ),
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
            Text(formatHint, style = MaterialTheme.typography.labelSmall, color = TextTertiary, modifier = Modifier.padding(top = 4.dp))
        }

        // Tone & Generate action
        item {
            StudioCard {
                Text("Tone", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(tones) { tone ->
                        FilterChip(
                            selected = selectedTone == tone,
                            onClick = { selectedTone = tone },
                            label = { Text(tone) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { onGenerateForPlatform(video, selectedPlatform, selectedTone) },
                    enabled = !aiState.running,
                    colors = ButtonDefaults.buttonColors(containerColor = StudioViolet),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("ai_generate_metadata_button")
                ) {
                    if (aiState.running) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = TextPrimary, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Streaming Gemini (${aiState.streamedChars} chars)...")
                    } else {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (aiState.lastError != null) "Retry ${selectedPlatform.label} Optimization" else "Optimize for ${selectedPlatform.label}")
                    }
                }
                if (aiState.lastError != null) {
                    Spacer(Modifier.height(10.dp))
                    Surface(shape = MaterialTheme.shapes.small, color = StatusCoralContainer) {
                        Text(
                            text = "Gemini Error: ${aiState.lastError}",
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusCoral,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                if (aiState.lastSuccessMessage != null) {
                    Spacer(Modifier.height(10.dp))
                    StatusPill(aiState.lastSuccessMessage, StatusEmerald)
                }
            }
        }

        // Quality Score Gauge & Breakdown
        if (existingPkg != null) {
            item {
                StudioCard(containerColor = SurfaceLayer2) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        QualityScoreGauge(score = existingPkg.qualityScore.toInt())
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Quality Score", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                StatusPill(
                                    text = if (existingPkg.sourceType == "GEMINI_AI_LOGIC") "GEMINI" else "USER",
                                    color = if (existingPkg.sourceType == "GEMINI_AI_LOGIC") StudioVioletBright else ElectricBlueBright
                                )
                            }
                            Text(
                                text = existingPkg.scoreRationale.ifBlank { "No rationale recorded." },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                            if (existingPkg.approved) {
                                StatusPill("APPROVED FOR PUBLISHING", StatusEmerald)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    ScoreBarRow("Title Clarity", existingPkg.titleScore.toInt())
                    ScoreBarRow("Description Relevance", existingPkg.descriptionScore.toInt())
                    ScoreBarRow("Keyword Relevance", existingPkg.keywordScore.toInt())
                    ScoreBarRow("Audience Suitability", existingPkg.audienceScore.toInt())
                    ScoreBarRow("Completeness", existingPkg.completenessScore.toInt())

                    if (existingPkg.subjectSummary.isNotBlank() || existingPkg.targetAudience.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(color = BorderHairline)
                        Spacer(Modifier.height(10.dp))
                        Text("Subject: ${existingPkg.subjectSummary}", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                        Text("Audience: ${existingPkg.targetAudience}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Text("Category: ${existingPkg.recommendedCategory}", style = MaterialTheme.typography.bodySmall, color = ElectricBlueBright)
                    }
                }
            }
        }

        // Editable Metadata Package
        item {
            StudioCard {
                Text("Editable ${selectedPlatform.label} Package", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title (${title.length} chars)") },
                    modifier = Modifier.fillMaxWidth()
                )
                if (!existingPkg?.alternateTitles.isNullOrEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(existingPkg!!.alternateTitles) { alt ->
                            AssistChip(
                                onClick = { title = alt },
                                label = { Text(alt.take(30)) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = hashtagsCsv,
                    onValueChange = { hashtagsCsv = it },
                    label = { Text("Hashtags (space separated)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = shortCaption,
                    onValueChange = { shortCaption = it },
                    label = { Text("Short Caption") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = longCaption,
                    onValueChange = { longCaption = it },
                    label = { Text("Long Caption") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val tags = hashtagsCsv.split(Regex("[\\s,]+")).filter { it.isNotBlank() }.take(30)
                            val pkg = (existingPkg ?: MetadataPackage(videoId = video.id, platform = selectedPlatform.name)).copy(
                                videoId = video.id,
                                platform = selectedPlatform.name,
                                title = title,
                                description = description,
                                hashtags = tags,
                                shortCaption = shortCaption,
                                longCaption = longCaption,
                                tone = selectedTone,
                                sourceType = existingPkg?.sourceType ?: "USER_AUTHORED"
                            )
                            onSaveMetadata(pkg, false)
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("Save Draft") }
                    Button(
                        onClick = {
                            val tags = hashtagsCsv.split(Regex("[\\s,]+")).filter { it.isNotBlank() }.take(30)
                            val pkg = (existingPkg ?: MetadataPackage(videoId = video.id, platform = selectedPlatform.name)).copy(
                                videoId = video.id,
                                platform = selectedPlatform.name,
                                title = title,
                                description = description,
                                hashtags = tags,
                                shortCaption = shortCaption,
                                longCaption = longCaption,
                                tone = selectedTone,
                                sourceType = existingPkg?.sourceType ?: "USER_AUTHORED"
                            )
                            onSaveMetadata(pkg, true)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StatusEmerald, contentColor = ObsidianBackground),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("approve_metadata_button")
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Approve Copy")
                    }
                }
            }
        }
    }
}

@Composable
private fun ScoreBarRow(label: String, score: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary, modifier = Modifier.width(140.dp))
        LinearProgressIndicator(
            progress = { (score / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = if (score >= 75) StatusEmerald else ElectricBlueBright,
            trackColor = SurfaceLayer3
        )
        Text("$score", style = MaterialTheme.typography.labelSmall, color = TextPrimary, modifier = Modifier.width(26.dp))
    }
}
