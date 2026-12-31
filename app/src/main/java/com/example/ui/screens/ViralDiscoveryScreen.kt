package com.example.ui.screens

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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*

@Composable
fun ViralDiscoveryScreen(
    filter: DiscoveryFilter,
    results: List<DiscoveredVideo>,
    sourceLabel: String?,
    loading: Boolean,
    error: String?,
    integrations: List<IntegrationState> = emptyList(),
    platformErrors: Map<DiscoverySourcePlatform, String> = emptyMap(),
    onUpdateFilter: ((DiscoveryFilter) -> DiscoveryFilter) -> Unit,
    onRunSearch: (DiscoveryFilter) -> Unit,
    onSearchAllConnected: () -> Unit = {},
    onSendSelectedToQueue: (List<DiscoveredVideo>, Int) -> Unit,
    onAnalyzeSelected: (List<DiscoveredVideo>) -> Unit,
    onSaveSearch: () -> Unit,
    onSaveCollection: (String, List<DiscoveredVideo>) -> Unit,
    onOpenIntegrations: (IntegrationId?) -> Unit,
    searchHistory: List<String> = emptyList(),
    onBack: () -> Unit
) {
    val filteredResults = remember(results, filter) {
        BulkUrlParser.filterAndSortDiscovered(results, filter)
    }

    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var showSaveCollectionDialog by remember { mutableStateOf(false) }
    var selectedHeight by remember { mutableStateOf(720) }

    val countries = listOf("US", "GB", "CA", "PK", "IN", "AU", "DE")
    val languages = listOf("en", "es", "ur", "hi", "de", "fr")
    val minViewsOptions = listOf(0L to "Any views", 10_000L to "10K+", 100_000L to "100K+", 1_000_000L to "1M+")
    val minEngOptions = listOf(0.0 to "Any Eng%", 2.0 to "2%+", 5.0 to "5%+", 8.0 to "8%+")
    val selectedVideos = remember(filteredResults, selectedIds) {
        filteredResults.filter { it.id in selectedIds }
    }
    val hasDemoItems = remember(filteredResults, filter.demoMode) {
        filter.demoMode || filteredResults.any { it.isDemoData }
    }

    val stateForPlatform: (DiscoverySourcePlatform) -> IntegrationState? = { plat ->
        val intId = IntegrationId.fromDiscoveryPlatform(plat)
        integrations.firstOrNull { it.id == intId }
    }

    val connectedCount = remember(integrations) {
        integrations.count { it.id.discoveryPlatform != null && it.isReadyForDiscovery }
    }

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
            IconButton(onClick = onBack, modifier = Modifier.testTag("discovery_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            SectionHeader(
                title = "Viral Discovery",
                subtitle = when {
                    hasDemoItems -> "DEMO DATA active · Sample explore mode"
                    sourceLabel != null -> "Live source: $sourceLabel"
                    else -> "$connectedCount platform(s) ready · Zero fake stats"
                },
                trailing = {
                    IconButton(onClick = onSaveSearch, modifier = Modifier.testTag("discovery_save_search_button")) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = "Save search", tint = ElectricBlueBright)
                    }
                }
            )
        }

        // Prominent Demo Mode Banner when enabled
        if (filter.demoMode) {
            Spacer(Modifier.height(6.dp))
            Surface(
                color = StatusAmber.copy(alpha = 0.16f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "DEMO DATA — Exploring filters & layout with sample items (not live stats).",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusAmber,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            val next = filter.copy(demoMode = false)
                            onUpdateFilter { next }
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Exit Demo", color = TextPrimary) }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Search, Hashtags, Demo Mode & Platform Selection Controls
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item(key = "controls") {
                StudioCard(contentPadding = PaddingValues(12.dp)) {
                    // Keywords + Fetch
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = filter.query,
                            onValueChange = { q ->
                                onUpdateFilter { it.copy(query = q, mode = if (q.isBlank()) DiscoveryMode.TRENDING else DiscoveryMode.SEARCH) }
                            },
                            placeholder = { Text("Keywords (blank = trending)") },
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = ElectricBlueBright) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("discovery_query_input"),
                            shape = MaterialTheme.shapes.medium
                        )
                        Button(
                            onClick = { onRunSearch(filter) },
                            enabled = !loading,
                            modifier = Modifier
                                .heightIn(min = 52.dp)
                                .testTag("discovery_fetch_button")
                        ) {
                            if (loading) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = TextPrimary)
                            else Text("Search")
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    // Hashtags filter
                    OutlinedTextField(
                        value = filter.hashtags,
                        onValueChange = { h -> onUpdateFilter { it.copy(hashtags = h) } },
                        placeholder = { Text("Hashtags (e.g. #ai #shorts)") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Tag, contentDescription = null, tint = StudioVioletBright) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("discovery_hashtags_input"),
                        shape = MaterialTheme.shapes.medium
                    )

                    Spacer(Modifier.height(8.dp))
                    // Search All Connected + Demo Mode Switch
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onSearchAllConnected,
                            enabled = !loading && !filter.demoMode,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("discovery_search_all_connected_button")
                        ) {
                            Icon(Icons.Default.TravelExplore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("All Connected ($connectedCount)")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Demo Mode", style = MaterialTheme.typography.labelSmall, color = if (filter.demoMode) StatusAmber else TextSecondary)
                            Spacer(Modifier.width(6.dp))
                            Switch(
                                checked = filter.demoMode,
                                onCheckedChange = { enabled ->
                                    val next = filter.copy(demoMode = enabled)
                                    onUpdateFilter { next }
                                    if (enabled) onRunSearch(next)
                                },
                                modifier = Modifier.testTag("discovery_demo_mode_switch")
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("Platforms (multi-select · live connection status)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Spacer(Modifier.height(4.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(DiscoverySourcePlatform.entries) { plat ->
                            val st = stateForPlatform(plat)
                            val isSelected = plat in filter.selectedPlatforms
                            val ready = st?.isReadyForDiscovery ?: (plat == DiscoverySourcePlatform.REDDIT || plat == DiscoverySourcePlatform.GOOGLE_TRENDS)
                            val statusTag = when {
                                st?.isConnected == true -> "●"
                                st?.status == ConnectionStatus.CONFIGURED_NOT_TESTED && plat.liveSupported -> "◐"
                                ready -> "●"
                                else -> "○"
                            }
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    onUpdateFilter { current ->
                                        val nextSet = if (isSelected && current.selectedPlatforms.size > 1) {
                                            current.selectedPlatforms - plat
                                        } else {
                                            current.selectedPlatforms + plat
                                        }
                                        current.copy(platform = plat, selectedPlatforms = nextSet)
                                    }
                                },
                                label = { Text("$statusTag ${plat.label}") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = if (ready) ElectricBlueContainer else SurfaceLayer3,
                                    selectedLabelColor = if (ready) ElectricBlueBright else StatusAmber
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("discovery_platform_${plat.name.lowercase()}")
                            )
                        }
                    }

                    // Show Connect Platform action when any selected platform isn't connected
                    val disconnectedSelected = filter.selectedPlatforms.filter { plat ->
                        val st = stateForPlatform(plat)
                        !(st?.isReadyForDiscovery ?: (plat == DiscoverySourcePlatform.REDDIT || plat == DiscoverySourcePlatform.GOOGLE_TRENDS))
                    }
                    if (disconnectedSelected.isNotEmpty() && !filter.demoMode) {
                        Spacer(Modifier.height(6.dp))
                        Surface(
                            color = SurfaceLayer2,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                disconnectedSelected.forEach { plat ->
                                    val intId = IntegrationId.fromDiscoveryPlatform(plat)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "${plat.label} not connected",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StatusAmber,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = { onOpenIntegrations(intId) },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) { Text("Connect Platform") }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text("Niche", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Spacer(Modifier.height(4.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(VIRAL_NICHES) { niche ->
                            FilterChip(
                                selected = filter.niche == niche,
                                onClick = { onUpdateFilter { it.copy(niche = niche) } },
                                label = { Text(niche) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    if (searchHistory.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(searchHistory.take(8)) { term ->
                                AssistChip(
                                    onClick = {
                                        val next = filter.copy(query = term, mode = DiscoveryMode.SEARCH)
                                        onUpdateFilter { next }
                                        onRunSearch(next)
                                    },
                                    label = { Text(term.take(24)) },
                                    leadingIcon = { Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(PublishDateFilter.entries) { df ->
                            FilterChip(
                                selected = filter.dateFilter == df,
                                onClick = { onUpdateFilter { it.copy(dateFilter = df) } },
                                label = { Text(df.label) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                        items(countries) { code ->
                            FilterChip(
                                selected = filter.country == code,
                                onClick = { onUpdateFilter { it.copy(country = code) } },
                                label = { Text(code) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                        items(languages) { lang ->
                            AssistChip(
                                onClick = { onUpdateFilter { it.copy(language = lang) } },
                                label = { Text(lang.uppercase()) },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = if (filter.language == lang) ElectricBlueContainer else SurfaceLayer2
                                ),
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(minViewsOptions) { (minVal, label) ->
                            FilterChip(
                                selected = filter.minViews == minVal,
                                onClick = { onUpdateFilter { it.copy(minViews = minVal) } },
                                label = { Text(label) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                        items(minEngOptions) { (engVal, label) ->
                            FilterChip(
                                selected = filter.minEngagementPercent == engVal,
                                onClick = { onUpdateFilter { it.copy(minEngagementPercent = engVal) } },
                                label = { Text(label) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                        items(DiscoverySort.entries) { sort ->
                            AssistChip(
                                onClick = { onUpdateFilter { it.copy(sortBy = sort) } },
                                label = { Text("Sort: ${sort.label}") },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = if (filter.sortBy == sort) StudioViolet.copy(alpha = 0.28f) else SurfaceLayer2
                                ),
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            }

            // Multi-Video Action Bar
            if (selectedVideos.isNotEmpty()) {
                item(key = "selection_bar") {
                    StudioCard(
                        containerColor = ElectricBlueContainer.copy(alpha = 0.85f),
                        borderColor = ElectricBlueBright,
                        contentPadding = PaddingValues(10.dp)
                    ) {
                        val containsDemo = selectedVideos.any { it.isDemoData }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${selectedVideos.size} selected", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                            if (!containsDemo) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(480, 720, 1080).forEach { h ->
                                        FilterChip(
                                            selected = selectedHeight == h,
                                            onClick = { selectedHeight = h },
                                            label = { Text("${h}p") },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                enabled = !containsDemo,
                                onClick = {
                                    onSendSelectedToQueue(selectedVideos, selectedHeight)
                                    selectedIds = emptySet()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("discovery_queue_selected_button")
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (containsDemo) "Live Only" else "Queue")
                            }
                            Button(
                                onClick = { onAnalyzeSelected(selectedVideos) },
                                colors = ButtonDefaults.buttonColors(containerColor = StudioViolet),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("discovery_analyze_selected_button")
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Gemini")
                            }
                            IconButton(
                                onClick = { showSaveCollectionDialog = true },
                                modifier = Modifier.testTag("discovery_save_collection_button")
                            ) {
                                Icon(Icons.Default.CreateNewFolder, contentDescription = "Save collection", tint = TextPrimary)
                            }
                        }
                    }
                }
            }

            // Per-platform errors when searching multiple platforms
            if (platformErrors.isNotEmpty() && !filter.demoMode) {
                item(key = "errors") {
                    StudioCard(
                        containerColor = SurfaceLayer2,
                        borderColor = StatusAmber.copy(alpha = 0.6f),
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Platform status notes", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            platformErrors.forEach { (plat, msg) ->
                                Text("• ${plat.label}: $msg", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                            TextButton(
                                onClick = {
                                    val firstPlat = platformErrors.keys.firstOrNull()
                                    onOpenIntegrations(firstPlat?.let { IntegrationId.fromDiscoveryPlatform(it) })
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Open Integrations Manager") }
                        }
                    }
                }
            } else if (error != null && !filter.demoMode) {
                item(key = "error_single") {
                    StudioCard(
                        containerColor = SurfaceLayer2,
                        borderColor = StatusAmber.copy(alpha = 0.6f),
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Text(error, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        TextButton(
                            onClick = { onOpenIntegrations(IntegrationId.fromDiscoveryPlatform(filter.platform)) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("Connect Platform") }
                    }
                }
            }

            if (filteredResults.isEmpty() && !loading) {
                item(key = "empty") {
                    EmptyStatePanel(
                        icon = Icons.Default.TrendingUp,
                        title = "No results loaded yet",
                        description = "Tap Search on Reddit or Google Trends for zero-key live discovery, connect YouTube/Vimeo/X/Pinterest in Integrations, or toggle Demo Mode above to explore filters.",
                        actionLabel = "Open Integrations",
                        onAction = { onOpenIntegrations(null) }
                    )
                }
            } else {
                items(filteredResults, key = { it.id }) { vid ->
                    val isSelected = vid.id in selectedIds
                    StudioCard(
                        containerColor = if (isSelected) ElectricBlueContainer.copy(alpha = 0.45f) else SurfaceLayer1,
                        borderColor = when {
                            isSelected -> ElectricBlueBright
                            vid.isDemoData -> StatusAmber.copy(alpha = 0.5f)
                            else -> BorderHairline
                        },
                        contentPadding = PaddingValues(10.dp),
                        modifier = Modifier.clickable {
                            selectedIds = if (isSelected) selectedIds - vid.id else selectedIds + vid.id
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 92.dp, height = 64.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(SurfaceLayer3),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!vid.thumbnailUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = vid.thumbnailUrl,
                                        contentDescription = vid.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        if (vid.isDemoData) Icons.Default.Science else Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        tint = if (vid.isDemoData) StatusAmber else ElectricBlueBright
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                if (vid.isDemoData) {
                                    StatusPill("DEMO DATA", StatusAmber)
                                }
                                Text(
                                    text = vid.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = vid.channelTitle.ifBlank { "Creator" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    val metricLabel = when {
                                        vid.source.contains("REDDIT") -> "${BulkUrlParser.formatCompactCount(vid.viewCount)} up"
                                        vid.source.contains("GOOGLE_TRENDS") -> "${BulkUrlParser.formatCompactCount(vid.viewCount)} searches"
                                        else -> "${BulkUrlParser.formatCompactCount(vid.viewCount)} views"
                                    }
                                    StatusPill(metricLabel, if (vid.isDemoData) StatusAmber else ElectricBlueBright)
                                    if (vid.opportunityScore > 0) {
                                        val scoreColor = if (vid.opportunityScore >= 70) StatusEmerald else if (vid.opportunityScore >= 45) StudioVioletBright else StatusAmber
                                        StatusPill("Score ${vid.opportunityScore}", scoreColor)
                                    }
                                    vid.engagementRate?.let {
                                        Text("%.1f%%".format(it), style = MaterialTheme.typography.labelSmall, color = StatusEmerald)
                                    }
                                }
                                if (vid.opportunityReason.isNotBlank()) {
                                    Text(
                                        text = vid.opportunityReason,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextTertiary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = {
                                    selectedIds = if (it) selectedIds + vid.id else selectedIds - vid.id
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSaveCollectionDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveCollectionDialog = false },
            containerColor = SurfaceLayer2,
            title = { Text("Save Discovery Collection") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Collection Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onSaveCollection(name.ifBlank { "Discovery Collection" }, selectedVideos)
                    showSaveCollectionDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveCollectionDialog = false }) { Text("Cancel") }
            }
        )
    }
}
