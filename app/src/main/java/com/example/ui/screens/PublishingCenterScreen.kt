package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.viewmodel.StreamUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun PublishingCenterScreen(
    jobsState: StreamUiState<List<PublishingJob>>,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val jobs = (jobsState as? StreamUiState.Success)?.data.orEmpty()
    var activeTab by remember { mutableStateOf("QUEUE") }
    val tabs = listOf(
        "QUEUE" to "Queue",
        "CALENDAR" to "Calendar",
        "SCHEDULED" to "Scheduled",
        "DRAFTS" to "Drafts",
        "PUBLISHED" to "Published",
        "FAILED" to "Failed"
    )
    val timezoneId = remember { TimeZone.getDefault().id }
    val dateFmt = remember { SimpleDateFormat("MMM d, yyyy · h:mm a z", Locale.getDefault()) }

    val filtered = remember(jobs, activeTab) {
        when (activeTab) {
            "SCHEDULED" -> jobs.filter { it.scheduledEpochMs != null }
            "DRAFTS" -> jobs.filter { it.state == BatchState.DRAFT_UPLOADED.name }
            "PUBLISHED" -> jobs.filter { it.state == BatchState.PUBLISHED.name }
            "FAILED" -> jobs.filter {
                it.state in setOf(BatchState.FAILED.name, BatchState.AUTH_REQUIRED.name, BatchState.REVIEW_REQUIRED.name)
            }
            "CALENDAR" -> jobs.sortedBy { it.scheduledEpochMs ?: it.createdAt?.toDate()?.time ?: Long.MAX_VALUE }
            else -> jobs
        }
    }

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
            SectionHeader(title = "Publishing Center", subtitle = "Timezone: $timezoneId")
        }
        Spacer(Modifier.height(10.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(tabs) { (key, label) ->
                FilterChip(
                    selected = activeTab == key,
                    onClick = { activeTab = key },
                    label = { Text(label) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        if (filtered.isEmpty()) {
            EmptyStatePanel(
                icon = if (activeTab == "CALENDAR") Icons.Default.CalendarMonth else Icons.Default.Public,
                title = "No items in ${tabs.first { it.first == activeTab }.second}",
                description = "Create and approve batches in Batch Center to populate your queue, calendar agenda, drafts, and verified published history."
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 28.dp)
            ) {
                items(filtered, key = { it.id }) { job ->
                    val state = BatchState.fromRaw(job.state)
                    StudioCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(job.videoTitle, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text(
                                    "${Platform.fromRaw(job.platform).label} · Privacy: ${job.privacyStatus} · Retries: ${job.retryCount}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            StatusPill(state.label, batchStateColor(state))
                        }
                        Spacer(Modifier.height(6.dp))
                        val timestampLabel = job.scheduledEpochMs?.let { "Scheduled: ${dateFmt.format(Date(it))}" }
                            ?: job.verifiedAt?.toDate()?.let { "Verified: ${dateFmt.format(it)}" }
                            ?: "Created in ${job.timezone}"
                        Text(timestampLabel, style = MaterialTheme.typography.bodySmall, color = TextTertiary)
                        Text("Idempotency: ${job.idempotencyKey.take(24)}…", style = MaterialTheme.typography.labelSmall, color = TextTertiary)

                        if (!job.remoteId.isNullOrBlank()) {
                            Text("Remote ID: ${job.remoteId}", style = MaterialTheme.typography.bodySmall, color = StatusEmerald)
                        }
                        if (!job.lastError.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(job.lastError, style = MaterialTheme.typography.bodySmall, color = StatusAmber)
                        }
                        if (!job.publishedUrl.isNullOrBlank()) {
                            Spacer(Modifier.height(6.dp))
                            OutlinedButton(
                                onClick = {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(job.publishedUrl)))
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Open Published Post")
                                Spacer(Modifier.width(6.dp))
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
