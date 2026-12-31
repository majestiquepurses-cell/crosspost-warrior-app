package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.viewmodel.StreamUiState
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun AnalyticsScreen(
    analyticsState: StreamUiState<List<AnalyticsSnapshot>>,
    jobsState: StreamUiState<List<PublishingJob>>,
    onOpenIntegrations: () -> Unit,
    onBack: () -> Unit
) {
    val snapshots = (analyticsState as? StreamUiState.Success)?.data.orEmpty()
    val jobs = (jobsState as? StreamUiState.Success)?.data.orEmpty()
    val dateFmt = SimpleDateFormat("MMM d · h:mm a", Locale.getDefault())

    val totalViews = snapshots.sumOf { it.views }
    val totalLikes = snapshots.sumOf { it.likes }
    val totalComments = snapshots.sumOf { it.comments }
    val totalShares = snapshots.sumOf { it.shares }
    val totalWatchMin = snapshots.sumOf { it.watchTimeSeconds } / 60L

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
            SectionHeader(title = "Analytics", subtitle = "Source-attributed metrics · Zero fabricated data")
        }
        Spacer(Modifier.height(10.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        KpiTile("Views", if (snapshots.isEmpty()) "—" else "$totalViews", Icons.Default.Visibility, ElectricBlueBright, Modifier.weight(1f))
                        KpiTile("Likes", if (snapshots.isEmpty()) "—" else "$totalLikes", Icons.Default.ThumbUp, StatusEmerald, Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        KpiTile("Comments", if (snapshots.isEmpty()) "—" else "$totalComments", Icons.Default.Comment, StudioVioletBright, Modifier.weight(1f))
                        KpiTile("Shares", if (snapshots.isEmpty()) "—" else "$totalShares", Icons.Default.Share, StatusAmber, Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        KpiTile("Watch Time", if (snapshots.isEmpty()) "—" else "${totalWatchMin}m", Icons.Default.Timer, ElectricBlue, Modifier.weight(1f))
                        KpiTile("Published Posts", "${jobs.count { it.state == BatchState.PUBLISHED.name }}", Icons.Default.CloudDone, StatusEmerald, Modifier.weight(1f))
                    }
                }
            }

            if (snapshots.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Default.Analytics,
                        title = "No live metrics collected yet",
                        description = "Connect verified YouTube, Facebook Pages, or TikTok APIs and publish videos. Real views, likes, comments, shares, and watch time appear here with exact endpoint provenance and timestamps.",
                        actionLabel = "Configure Integrations",
                        onAction = onOpenIntegrations
                    )
                }
            } else {
                item {
                    StudioCard {
                        Text("Views by Platform", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Spacer(Modifier.height(10.dp))
                        val bars = Platform.entries.map { p ->
                            p.shortLabel to snapshots.filter { it.platform == p.name }.sumOf { it.views }.toFloat()
                        }
                        StudioBarChart(bars = bars, barColor = ElectricBlue)
                    }
                }
                item {
                    StudioCard {
                        Text("Engagement by Category", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Spacer(Modifier.height(10.dp))
                        val byCat = snapshots.groupBy { it.category ?: "General" }
                            .entries.take(5)
                            .map { (cat, list) -> cat.take(8) to list.sumOf { it.likes + it.comments + it.shares }.toFloat() }
                        StudioBarChart(bars = byCat, barColor = StudioViolet)
                    }
                }
                item {
                    SectionHeader(title = "Metric Snapshots & Provenance")
                }
                items(snapshots.sortedByDescending { it.views }, key = { it.id }) { snap ->
                    StudioCard(containerColor = SurfaceLayer2, contentPadding = PaddingValues(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(snap.videoTitle ?: snap.platform, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text(
                                    "${snap.views} views · ${snap.likes} likes · ${snap.comments} comments · ${snap.shares} shares",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Text(
                                    "Source: ${snap.sourceEndpoint} · ${snap.createdAt?.toDate()?.let { dateFmt.format(it) } ?: "pending"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextTertiary
                                )
                            }
                            StatusPill(Platform.fromRaw(snap.platform).shortLabel, platformColor(Platform.fromRaw(snap.platform)))
                        }
                    }
                }
            }
        }
    }
}
