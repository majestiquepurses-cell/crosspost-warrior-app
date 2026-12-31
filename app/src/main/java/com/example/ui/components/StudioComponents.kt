package com.example.ui.components

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.BatchState
import com.example.data.ConnectionStatus
import com.example.data.Platform
import com.example.ui.theme.*

@Composable
fun StudioCard(
    modifier: Modifier = Modifier,
    containerColor: Color = SurfaceLayer1,
    borderColor: Color = BorderHairline,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun KpiTile(
    label: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    StudioCard(
        modifier = modifier,
        containerColor = SurfaceLayer2,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(18.dp))
            }
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                color = TextPrimary
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1
        )
    }
}

fun connectionStatusColor(status: ConnectionStatus): Color = when (status) {
    ConnectionStatus.CONNECTED -> StatusEmerald
    ConnectionStatus.CONFIGURED_NOT_TESTED -> ElectricBlueBright
    ConnectionStatus.AUTH_REQUIRED, ConnectionStatus.REQUIRES_APPROVAL -> StatusAmber
    ConnectionStatus.ERROR -> StatusCoral
    ConnectionStatus.DISCONNECTED -> TextTertiary
}

fun batchStateColor(state: BatchState): Color = when (state) {
    BatchState.PUBLISHED -> StatusEmerald
    BatchState.DRAFT_UPLOADED, BatchState.APPROVED, BatchState.UPLOADING, BatchState.PROCESSING_ON_PLATFORM -> ElectricBlueBright
    BatchState.READY_FOR_REVIEW, BatchState.QUEUED, BatchState.PROCESSING, BatchState.AUTH_REQUIRED, BatchState.REVIEW_REQUIRED -> StatusAmber
    BatchState.FAILED -> StatusCoral
}

fun platformColor(platform: Platform): Color = when (platform) {
    Platform.YOUTUBE -> YouTubeRed
    Platform.FACEBOOK -> FacebookBlue
    Platform.TIKTOK -> TikTokCyan
}

@Composable
fun QualityScoreGauge(
    score: Int,
    size: Dp = 84.dp,
    modifier: Modifier = Modifier
) {
    val clamped = score.coerceIn(0, 100)
    val gaugeColor = when {
        clamped >= 80 -> StatusEmerald
        clamped >= 55 -> ElectricBlueBright
        else -> StatusAmber
    }
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 8.dp.toPx()
            drawArc(
                color = SurfaceLayer3,
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
            drawArc(
                brush = Brush.sweepGradient(listOf(ElectricBlue, StudioViolet, gaugeColor)),
                startAngle = 135f,
                sweepAngle = 270f * (clamped / 100f),
                useCenter = false,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$clamped",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
            Text(
                text = "/100",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }
    }
}

@Composable
fun StudioBarChart(
    bars: List<Pair<String, Float>>,
    barColor: Color = ElectricBlue,
    modifier: Modifier = Modifier
        .fillMaxWidth()
        .height(140.dp)
) {
    val maxVal = (bars.maxOfOrNull { it.second } ?: 1f).coerceAtLeast(1f)
    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            if (bars.isEmpty()) return@Canvas
            val count = bars.size
            val slotW = size.width / count
            val barW = (slotW * 0.56f).coerceAtMost(48.dp.toPx())
            bars.forEachIndexed { idx, (_, value) ->
                val ratio = (value / maxVal).coerceIn(0f, 1f)
                val barH = (size.height * ratio).coerceAtLeast(4.dp.toPx())
                val x = idx * slotW + (slotW - barW) / 2f
                val y = size.height - barH
                drawRoundRect(
                    color = SurfaceLayer3,
                    topLeft = Offset(x, 0f),
                    size = Size(barW, size.height),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(barColor, StudioViolet.copy(alpha = 0.8f))),
                    topLeft = Offset(x, y),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            bars.forEach { (label, _) ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun VideoThumbnailBox(
    base64Thumb: String?,
    modifier: Modifier = Modifier
) {
    val bitmap = remember(base64Thumb) {
        if (base64Thumb.isNullOrBlank()) null
        else try {
            val bytes = Base64.decode(base64Thumb, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        } catch (_: Exception) {
            null
        }
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.linearGradient(listOf(SurfaceLayer3, ElectricBlueContainer.copy(alpha = 0.5f)))
            ),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = "Video thumbnail",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = "Video preview placeholder",
                tint = ElectricBlueBright,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
fun EmptyStatePanel(
    icon: ImageVector,
    title: String,
    description: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    StudioCard(
        modifier = modifier,
        containerColor = SurfaceLayer1,
        contentPadding = PaddingValues(24.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(ElectricBlueContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = title, tint = ElectricBlueBright, modifier = Modifier.size(28.dp))
            }
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                Button(onClick = onAction, shape = MaterialTheme.shapes.medium) {
                    Text(actionLabel)
                }
            }
        }
    }
}
