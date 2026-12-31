package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.viewmodel.AiOperationState
import com.example.viewmodel.StreamUiState

@Composable
fun ResearchCenterScreen(
    researchState: StreamUiState<List<ResearchItem>>,
    proposalsState: StreamUiState<List<ImprovementProposal>>,
    aiState: AiOperationState,
    onAddResearch: (String, String, String, List<String>) -> Unit,
    onDeleteResearch: (String) -> Unit,
    onBrainstorm: (String) -> Unit,
    onGenerateProposal: () -> Unit,
    onUpdateProposalStatus: (String, String) -> Unit,
    onOpenDiscovery: () -> Unit = {},
    onOpenAiResearch: () -> Unit = {},
    onBack: () -> Unit
) {
    val itemsList = (researchState as? StreamUiState.Success)?.data.orEmpty()
    val proposals = (proposalsState as? StreamUiState.Success)?.data.orEmpty()

    var activeTab by remember { mutableStateOf(0) }
    var search by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var brainstormTopic by remember { mutableStateOf("") }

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
            SectionHeader(title = "Research & Optimization", subtitle = "Saved searches, niches & AI proposals")
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onOpenDiscovery,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("research_open_discovery_button")
            ) {
                Icon(Icons.Default.Whatshot, contentDescription = null, tint = StatusCoral, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Viral Discovery", maxLines = 1)
            }
            OutlinedButton(
                onClick = onOpenAiResearch,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("research_open_ai_button")
            ) {
                Icon(Icons.Default.Psychology, contentDescription = null, tint = StudioVioletBright, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("AI Assistant", maxLines = 1)
            }
        }
        Spacer(Modifier.height(10.dp))

        TabRow(
            selectedTabIndex = activeTab,
            containerColor = SurfaceLayer1,
            contentColor = ElectricBlueBright,
            modifier = Modifier.clip(MaterialTheme.shapes.medium)
        ) {
            Tab(selected = activeTab == 0, onClick = { activeTab = 0 }, text = { Text("Research DB") }, modifier = Modifier.heightIn(min = 48.dp))
            Tab(selected = activeTab == 1, onClick = { activeTab = 1 }, text = { Text("Proposals (${proposals.size})") }, modifier = Modifier.heightIn(min = 48.dp))
        }
        Spacer(Modifier.height(12.dp))

        if (activeTab == 0) {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 28.dp)
            ) {
                // Gemini Brainstorm Card
                item {
                    StudioCard(containerColor = SurfaceLayer2) {
                        Text("Gemini Idea Brainstorm", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = brainstormTopic,
                                onValueChange = { brainstormTopic = it },
                                placeholder = { Text("e.g., Galaxy A52 camera tips") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = { onBrainstorm(brainstormTopic) },
                                enabled = !aiState.running,
                                colors = ButtonDefaults.buttonColors(containerColor = StudioViolet),
                                modifier = Modifier.heightIn(min = 52.dp).testTag("research_brainstorm_button")
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = "Brainstorm", modifier = Modifier.size(18.dp))
                            }
                        }
                        if (aiState.streamText.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Text(aiState.streamText, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                        }
                        if (aiState.lastError != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(aiState.lastError, style = MaterialTheme.typography.bodySmall, color = StatusCoral)
                        }
                    }
                }

                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            placeholder = { Text("Search saved research...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = { showAddDialog = true }, modifier = Modifier.heightIn(min = 52.dp).testTag("add_research_button")) {
                            Icon(Icons.Default.Add, contentDescription = "Add topic")
                        }
                    }
                }

                val filtered = itemsList.filter {
                    search.isBlank() || it.title.contains(search, ignoreCase = true) || it.notes.contains(search, ignoreCase = true)
                }

                if (filtered.isEmpty()) {
                    item {
                        EmptyStatePanel(
                            icon = Icons.Default.Lightbulb,
                            title = "No saved topics yet",
                            description = "Save keywords, topics, content ideas, or trends to plan your publishing calendar.",
                            actionLabel = "Add Topic",
                            onAction = { showAddDialog = true }
                        )
                    }
                } else {
                    items(filtered, key = { it.id }) { item ->
                        StudioCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    StatusPill(item.itemType, StatusAmber)
                                    Text(item.title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                    if (item.notes.isNotBlank()) {
                                        Text(item.notes, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    }
                                    if (item.platforms.isNotEmpty()) {
                                        Text("Fit: ${item.platforms.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = ElectricBlueBright)
                                    }
                                }
                                IconButton(onClick = { onDeleteResearch(item.id) }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete research item", tint = StatusCoral)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 28.dp)
            ) {
                item {
                    Button(
                        onClick = onGenerateProposal,
                        enabled = !aiState.running,
                        colors = ButtonDefaults.buttonColors(containerColor = StudioViolet),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("generate_proposal_button")
                    ) {
                        if (aiState.running) CircularProgressIndicator(Modifier.size(18.dp), color = TextPrimary, strokeWidth = 2.dp)
                        else Icon(Icons.Default.Psychology, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Analyze Real History & Propose Improvement")
                    }
                }
                if (aiState.lastError != null) {
                    item {
                        Text(aiState.lastError, style = MaterialTheme.typography.bodySmall, color = StatusCoral)
                    }
                }
                if (proposals.isEmpty()) {
                    item {
                        EmptyStatePanel(
                            icon = Icons.Default.AutoFixHigh,
                            title = "No improvement proposals yet",
                            description = "Run a Gemini audit based on your real library, publishing results, and collected metrics. All changes require your explicit approval."
                        )
                    }
                } else {
                    items(proposals, key = { it.id }) { p ->
                        StudioCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StatusPill(p.targetPlatform, ElectricBlueBright)
                                StatusPill(
                                    p.status,
                                    when (p.status) {
                                        "APPROVED" -> StatusEmerald
                                        "DISMISSED" -> TextTertiary
                                        else -> StudioVioletBright
                                    }
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text("Problem: ${p.problem}", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Spacer(Modifier.height(4.dp))
                            Text("Proposed Change: ${p.proposedChange}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            Spacer(Modifier.height(4.dp))
                            Text("Expected Benefit: ${p.expectedBenefit}", style = MaterialTheme.typography.bodySmall, color = StatusEmerald)
                            Spacer(Modifier.height(4.dp))
                            Text("Risks: ${p.risks}", style = MaterialTheme.typography.bodySmall, color = StatusAmber)
                            Spacer(Modifier.height(4.dp))
                            Text("Testing Procedure: ${p.testingProcedure}", style = MaterialTheme.typography.bodySmall, color = TextTertiary)
                            if (p.status == "PENDING") {
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { onUpdateProposalStatus(p.id, "APPROVED") },
                                        colors = ButtonDefaults.buttonColors(containerColor = StatusEmerald, contentColor = ObsidianBackground),
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                    ) { Text("Approve") }
                                    OutlinedButton(
                                        onClick = { onUpdateProposalStatus(p.id, "DISMISSED") },
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                    ) { Text("Dismiss") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var type by remember { mutableStateOf("IDEA") }
        var title by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        var platforms by remember { mutableStateOf(setOf("YOUTUBE", "TIKTOK")) }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = SurfaceLayer2,
            title = { Text("Add Research Entry") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf("KEYWORD", "TOPIC", "IDEA", "TREND")) { k ->
                            FilterChip(selected = type == k, onClick = { type = k }, label = { Text(k) }, modifier = Modifier.heightIn(min = 48.dp))
                        }
                    }
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title / Keyword") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes / Angle") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Platform.entries.forEach { p ->
                            FilterChip(
                                selected = p.name in platforms,
                                onClick = { platforms = if (p.name in platforms) platforms - p.name else platforms + p.name },
                                label = { Text(p.shortLabel) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = title.isNotBlank(), onClick = {
                    onAddResearch(type, title, notes, platforms.toList())
                    showAddDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } }
        )
    }
}
