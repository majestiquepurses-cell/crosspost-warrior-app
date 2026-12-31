package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*

@Composable
fun GeminiResearchAssistantScreen(
    discoveredCount: Int,
    analysis: ViralAnalysisResult?,
    analysisRunning: Boolean,
    messages: List<AiResearchMessage>,
    chatRunning: Boolean,
    onRunAnalysis: () -> Unit,
    onAskQuestion: (String) -> Unit,
    onSaveInsightToResearch: (String, String, String) -> Unit,
    onOpenDiscovery: () -> Unit,
    onBack: () -> Unit
) {
    var question by remember { mutableStateOf("") }
    val quickPrompts = listOf(
        "Best viral niches from these videos",
        "Winning title hook patterns",
        "SEO keywords & hashtag pack",
        "Original video ideas for my library"
    )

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
            IconButton(onClick = onBack, modifier = Modifier.testTag("ai_research_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            SectionHeader(
                title = "Gemini Research Assistant",
                subtitle = "Grounded in $discoveredCount real retrieved video(s)"
            )
        }
        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusPill("FIREBASE AI LOGIC · FREE-TIER PRIORITIZED", StudioVioletBright)
            if (discoveredCount == 0) {
                TextButton(onClick = onOpenDiscovery, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Fetch Trends")
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            // Structured Viral Analysis Trigger & Output
            item {
                StudioCard(containerColor = SurfaceLayer2, borderColor = StudioViolet.copy(alpha = 0.5f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Discovered Video Analysis", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                if (discoveredCount > 0) "Analyze $discoveredCount real video(s) for hooks, niches & keywords."
                                else "Load real videos in Viral Discovery first so Gemini never invents statistics.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Button(
                            onClick = onRunAnalysis,
                            enabled = discoveredCount > 0 && !analysisRunning,
                            colors = ButtonDefaults.buttonColors(containerColor = StudioViolet),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("ai_research_analyze_button")
                        ) {
                            if (analysisRunning) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = TextPrimary)
                            else Text("Analyze")
                        }
                    }

                    analysis?.let { a ->
                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(color = BorderHairline)
                        Spacer(Modifier.height(8.dp))
                        Text(a.summary, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                        Spacer(Modifier.height(6.dp))
                        if (a.winningHooks.isNotEmpty()) {
                            Text("Winning Hooks", style = MaterialTheme.typography.labelLarge, color = ElectricBlueBright)
                            a.winningHooks.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = TextSecondary) }
                            Spacer(Modifier.height(6.dp))
                        }
                        if (a.emergingNiches.isNotEmpty()) {
                            Text("Emerging Niches", style = MaterialTheme.typography.labelLarge, color = StatusEmerald)
                            a.emergingNiches.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = TextSecondary) }
                            Spacer(Modifier.height(6.dp))
                        }
                        if (a.recommendedHashtags.isNotEmpty()) {
                            Text("Hashtags: ${a.recommendedHashtags.joinToString(" ")}", style = MaterialTheme.typography.labelSmall, color = StudioVioletBright)
                        }
                        if (a.recommendedKeywords.isNotEmpty()) {
                            Text("Keywords: ${a.recommendedKeywords.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = ElectricBlueBright)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Strategy: ${a.contentStrategy}", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                        Spacer(Modifier.height(6.dp))
                        TextButton(
                            onClick = {
                                onSaveInsightToResearch(
                                    "TOPIC",
                                    a.emergingNiches.firstOrNull() ?: "Viral Niche Audit",
                                    "${a.summary}\nHooks: ${a.winningHooks.joinToString("; ")}\nHashtags: ${a.recommendedHashtags.joinToString(" ")}"
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save Insight to Research")
                        }
                    }
                }
            }

            // Quick Prompt Suggestions
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(quickPrompts) { prompt ->
                        AssistChip(
                            onClick = { if (!chatRunning) onAskQuestion(prompt) },
                            label = { Text(prompt) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }

            if (messages.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Default.Psychology,
                        title = "Ask your AI Research Assistant",
                        description = "Ask about niches, hooks, SEO keywords, or original content angles. Responses stay grounded strictly in your real Viral Discovery results and Library."
                    )
                }
            } else {
                items(messages, key = { it.id }) { msg ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            color = if (msg.isUser) ElectricBlueContainer else SurfaceLayer2,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.widthIn(max = 320.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (!msg.isUser) {
                                    Text(
                                        "Gemini · ${msg.groundedVideoCount} real video(s) in context",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StudioVioletBright
                                    )
                                }
                                Text(
                                    text = msg.text.ifBlank { "Thinking..." },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary
                                )
                                if (!msg.isUser && msg.text.isNotBlank() && !msg.text.startsWith("Error:")) {
                                    TextButton(
                                        onClick = { onSaveInsightToResearch("IDEA", "Gemini Research Note", msg.text.take(3500)) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("Save Note", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Message Composer
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = question,
                onValueChange = { question = it },
                placeholder = { Text("Ask about viral niches, hooks, keywords...") },
                singleLine = true,
                enabled = !chatRunning,
                modifier = Modifier
                    .weight(1f)
                    .testTag("ai_research_input"),
                shape = MaterialTheme.shapes.medium
            )
            Button(
                onClick = {
                    val q = question
                    question = ""
                    onAskQuestion(q)
                },
                enabled = !chatRunning && question.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = StudioViolet),
                modifier = Modifier.heightIn(min = 52.dp).testTag("ai_research_send_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send question", modifier = Modifier.size(18.dp))
            }
        }
    }
}
