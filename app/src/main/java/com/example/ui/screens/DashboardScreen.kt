package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.viewmodel.StreamUiState

@Composable
fun DashboardScreen(
    videosState: StreamUiState<List<VideoRecord>>,
    batchesState: StreamUiState<List<PublishBatch>>,
    jobsState: StreamUiState<List<PublishingJob>>,
    connectionsState: StreamUiState<List<PlatformConnection>>,
    analyticsState: StreamUiState<List<AnalyticsSnapshot>>,
    proposalsState: StreamUiState<List<ImprovementProposal>>,
    logsState: StreamUiState<List<ActivityLog>>,
    onQuickImport: () -> Unit,
    onOpenImportLink: () -> Unit = {},
    onOpenAiStudio: () -> Unit,
    onOpenBatchCenter: () -> Unit,
    onOpenIntegrations: () -> Unit,
    onOpenResearch: () -> Unit,
    bulkQueueCount: Int = 0,
    onOpenViralDiscovery: () -> Unit = {},
    onOpenBulkDownloads: () -> Unit = {},
    onOpenAiResearch: () -> Unit = {}
) {
    val videos = (videosState as? StreamUiState.Success)?.data.orEmpty()
    val batches = (batchesState as? StreamUiState.Success)?.data.orEmpty()
    val jobs = (jobsState as? StreamUiState.Success)?.data.orEmpty()
    val connections = (connectionsState as? StreamUiState.Success)?.data.orEmpty()
    val analytics = (analyticsState as? StreamUiState.Success)?.data.orEmpty()
    val proposals = (proposalsState as? StreamUiState.Success)?.data.orEmpty()
    val logs = (logsState as? StreamUiState.Success)?.data.orEmpty()

    val readyCount = videos.count { it.processingStatus == "READY" }
    val publishedCount = jobs.count { it.state == BatchState.PUBLISHED.name }
    val pendingCount = jobs.count {
        it.state in setOf(
            BatchState.QUEUED.name,
            BatchState.READY_FOR_REVIEW.name,
            BatchState.APPROVED.name,
            BatchState.UPLOADING.name,
            BatchState.PROCESSING_ON_PLATFORM.name
        )
    }
    val failedCount = jobs.count {
        it.state in setOf(BatchState.FAILED.name, BatchState.AUTH_REQUIRED.name, BatchState.REVIEW_REQUIRED.name)
    }
    val totalViews = analytics.sumOf { it.views }
    val totalEngagements = analytics.sumOf { it.likes + it.comments + it.shares }

    val previewPainter = if (LocalInspectionMode.current) painterResource(R.drawable.img_hero_studio) else null

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Hero Command Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .clip(MaterialTheme.shapes.extraLarge)
            ) {
                AsyncImage(
                    model = R.drawable.img_hero_studio,
                    contentDescription = "Broadcast studio banner",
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
                                listOf(ObsidianBackground.copy(alpha = 0.92f), ObsidianBackground.copy(alpha = 0.45f))
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(text = "AUTONOMY: BATCH", color = ElectricBlueBright)
                        StatusPill(text = "AI: OPTIMIZE", color = StudioVioletBright)
                    }
                    Column {
                        Text(
                            text = "Command Dashboard",
                            style = MaterialTheme.typography.headlineLarge,
                            color = TextPrimary
                        )
                        Text(
                            text = "Live cloud state · Public publishing requires your approval",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        // Prominent Direct Link Import CTA + Quick Actions
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onOpenImportLink,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("dashboard_import_link_button")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Import from Link")
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        QuickActionPill("Viral Discovery", Icons.Default.Whatshot, StatusCoral, "quick_discovery_button", onOpenViralDiscovery)
                    }
                    item {
                        QuickActionPill(
                            if (bulkQueueCount > 0) "Bulk Queue ($bulkQueueCount)" else "Bulk Queue",
                            Icons.Default.Downloading,
                            ElectricBlueBright,
                            "quick_bulk_queue_button",
                            onOpenBulkDownloads
                        )
                    }
                    item {
                        QuickActionPill("AI Research", Icons.Default.Psychology, StudioVioletBright, "quick_ai_research_button", onOpenAiResearch)
                    }
                    item {
                        QuickActionPill("Import Video", Icons.Default.AddCircle, ElectricBlue, "quick_import_button", onQuickImport)
                    }
                    item {
                        QuickActionPill("AI Studio", Icons.Default.AutoAwesome, StudioViolet, "quick_ai_button", onOpenAiStudio)
                    }
                    item {
                        QuickActionPill("New Batch", Icons.Default.DynamicFeed, StatusEmerald, "quick_batch_button", onOpenBatchCenter)
                    }
                    item {
                        QuickActionPill("Integrations", Icons.Default.Hub, StatusAmber, "quick_integrations_button", onOpenIntegrations)
                    }
                }
            }
        }

        // KPI Grid (real stored counts only)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiTile("Imported Videos", "${videos.size}", Icons.Default.VideoLibrary, ElectricBlueBright, Modifier.weight(1f))
                    KpiTile("Ready to Publish", "$readyCount", Icons.Default.CheckCircle, StatusEmerald, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiTile("Published Jobs", "$publishedCount", Icons.Default.CloudDone, StatusEmerald, Modifier.weight(1f))
                    KpiTile("Pending Uploads", "$pendingCount", Icons.Default.Schedule, StatusAmber, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiTile("Failed / Auth", "$failedCount", Icons.Default.Warning, StatusCoral, Modifier.weight(1f))
                    KpiTile(
                        label = "Collected Views",
                        value = if (analytics.isEmpty()) "—" else "$totalViews",
                        icon = Icons.Default.Visibility,
                        accent = StudioVioletBright,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Platform Connection Status
        item {
            SectionHeader(
                title = "Platform Connections",
                subtitle = "Verified authenticated API status",
                trailing = {
                    TextButton(onClick = onOpenIntegrations) {
                        Text("Manage")
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Manage integrations", modifier = Modifier.size(16.dp))
                    }
                }
            )
            Spacer(Modifier.height(8.dp))
            StudioCard(contentPadding = PaddingValues(14.dp)) {
                if (connections.isEmpty()) {
                    Text("Initializing service connectors...", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ServiceType.entries.forEach { service ->
                            val conn = connections.firstOrNull { it.platform == service.name }
                            val status = ConnectionStatus.fromRaw(conn?.status)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(service.label, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                    val sub = conn?.accountName?.takeIf { it.isNotBlank() } ?: "No verified session"
                                    Text(sub, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                StatusPill(status.label, connectionStatusColor(status))
                            }
                        }
                    }
                }
            }
        }

        // Performance Chart (never fabricated)
        item {
            SectionHeader(
                title = "Platform Performance",
                subtitle = if (analytics.isEmpty()) "No API metrics collected yet" else "Real engagements: $totalEngagements"
            )
            Spacer(Modifier.height(8.dp))
            StudioCard {
                if (analytics.isEmpty()) {
                    Text(
                        text = "Connect YouTube, Facebook Pages, or TikTok and publish videos to populate verified performance charts. Crosspost Warrior never invents analytics.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                } else {
                    val bars = Platform.entries.map { p ->
                        p.shortLabel to analytics.filter { it.platform == p.name }.sumOf { it.views }.toFloat()
                    }
                    StudioBarChart(bars = bars, barColor = ElectricBlue)
                }
            }
        }

        // Active Batch Progress
        if (batches.isNotEmpty()) {
            item {
                val latest = batches.first()
                val progress = if (latest.totalJobs > 0) latest.completedJobs.toFloat() / latest.totalJobs.toFloat() else 0f
                SectionHeader(title = "Latest Batch Progress")
                Spacer(Modifier.height(8.dp))
                StudioCard(modifier = Modifier.clickable { onOpenBatchCenter() }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(latest.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        val st = BatchState.fromRaw(latest.state)
                        StatusPill(st.label, batchStateColor(st))
                    }
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = ElectricBlue,
                        trackColor = SurfaceLayer3
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${latest.completedJobs} of ${latest.totalJobs} completed · ${latest.failedJobs} attention needed",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        // AI Recommendations
        item {
            SectionHeader(
                title = "AI Improvement Proposals",
                subtitle = "${proposals.count { it.status == "PENDING" }} pending review",
                trailing = {
                    TextButton(onClick = onOpenResearch) { Text("Open") }
                }
            )
            Spacer(Modifier.height(8.dp))
            val latestProposal = proposals.firstOrNull()
            StudioCard {
                if (latestProposal == null) {
                    Text(
                        text = "No proposals generated yet. Visit Research Center to run a Gemini optimization audit on your real publishing history.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                } else {
                    Text(latestProposal.problem, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(latestProposal.proposedChange, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Spacer(Modifier.height(8.dp))
                    StatusPill(latestProposal.status, if (latestProposal.status == "APPROVED") StatusEmerald else StudioVioletBright)
                }
            }
        }

        // Recent Activity Log
        item {
            SectionHeader(title = "Recent Activity")
            Spacer(Modifier.height(8.dp))
        }
        if (logs.isEmpty()) {
            item {
                StudioCard {
                    Text("No activity logged yet. Import your first video to get started.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                }
            }
        } else {
            items(logs.take(5), key = { it.id.ifBlank { it.action + it.detail.hashCode() } }) { entry ->
                StudioCard(containerColor = SurfaceLayer2, contentPadding = PaddingValues(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.action.replace('_', ' '), style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                            Text(entry.detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        val color = when (entry.severity) {
                            "SUCCESS" -> StatusEmerald
                            "WARNING" -> StatusAmber
                            "ERROR" -> StatusCoral
                            else -> ElectricBlueBright
                        }
                        StatusPill(entry.category, color)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionPill(
    label: String,
    icon: ImageVector,
    color: Color,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = SurfaceLayer2,
        border = androidx.compose.foundation.BorderStroke(1.dp, color.copy(alpha = 0.4f)),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
        }
    }
}
