package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioCard
import com.example.ui.theme.*

enum class SecondaryDestination(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accent: Color,
    val tag: String
) {
    VIRAL_DISCOVERY("Viral Discovery", "Trending, filters & collections", Icons.Default.Whatshot, StatusCoral, "more_viral_discovery"),
    IMPORT_LINK("Universal Link", "Single, multi-link & .txt URLs", Icons.Default.Download, ElectricBlueBright, "more_import_link"),
    BULK_DOWNLOADS("Bulk Downloads", "Queue, progress & resume", Icons.Default.Downloading, ElectricBlue, "more_bulk_downloads"),
    AI_RESEARCH("AI Research", "Gemini trends & video analysis", Icons.Default.Psychology, StudioVioletBright, "more_ai_research"),
    EDITOR("Video Editor", "Trim, aspect ratio & presets", Icons.Default.VideoSettings, ElectricBlueBright, "more_editor"),
    PUBLISHING("Publishing Center", "Queue, calendar & history", Icons.Default.CalendarMonth, StatusEmerald, "more_publishing"),
    ANALYTICS("Analytics", "Real source-verified metrics", Icons.Default.Analytics, StudioVioletBright, "more_analytics"),
    RESEARCH("Research Center", "Saved searches, niches & ideas", Icons.Default.Lightbulb, StatusAmber, "more_research"),
    INTEGRATIONS("Integrations", "YouTube, Facebook, TikTok, AI", Icons.Default.Hub, ElectricBlue, "more_integrations"),
    SETTINGS("Settings", "Autonomy, storage & backup", Icons.Default.Settings, TextSecondary, "more_settings"),
    HELP_STATUS("Help & Status", "Deploy guide & feature registry", Icons.Default.HelpOutline, ElectricBlueBright, "more_help_status")
}

@Composable
fun MoreHubScreen(
    onOpenDestination: (SecondaryDestination) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SectionHeader(
            title = "Studio Modules",
            subtitle = "Access editing, publishing, analytics, research, APIs & settings"
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 155.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(SecondaryDestination.entries) { dest ->
                StudioCard(
                    containerColor = SurfaceLayer2,
                    modifier = Modifier
                        .heightIn(min = 128.dp)
                        .testTag(dest.tag)
                        .clickable { onOpenDestination(dest) }
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(dest.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(dest.icon, contentDescription = dest.title, tint = dest.accent, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(dest.title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(2.dp))
                    Text(dest.subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
        }
    }
}
