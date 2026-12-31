package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*

@Composable
fun HelpAndStatusScreen(
    backendUrlDisplay: String?,
    backendHealth: BackendHealthInfo?,
    onOpenIntegrations: () -> Unit,
    onBack: () -> Unit
) {
    val backendConnected = backendHealth?.ok == true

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
            IconButton(onClick = onBack, modifier = Modifier.testTag("help_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            SectionHeader(
                title = "Help & System Status",
                subtitle = "Cloud Run deploy guide & canonical feature registry"
            )
        }
        Spacer(Modifier.height(10.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            // Live Extractor Backend Status
            item {
                StudioCard(
                    containerColor = SurfaceLayer2,
                    borderColor = if (backendConnected) StatusEmerald.copy(alpha = 0.5f) else BorderHairline
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Extractor Backend Status", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        StatusPill(
                            text = when {
                                backendConnected -> "CONNECTED"
                                !backendUrlDisplay.isNullOrBlank() -> "AWAITING CHECK"
                                else -> "EXTRACTOR NOT CONFIGURED"
                            },
                            color = when {
                                backendConnected -> StatusEmerald
                                !backendUrlDisplay.isNullOrBlank() -> StatusAmber
                                else -> TextSecondary
                            }
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when {
                            backendConnected -> "Connected · yt-dlp ${backendHealth?.ytDlpVersion ?: "ready"} · FFmpeg ${if (backendHealth?.ffmpegAvailable == true) "ready" else "missing"} · Persistent job DB: ${if (backendHealth?.persistentJobDb == true) "active" else "ephemeral"}"
                            !backendUrlDisplay.isNullOrBlank() -> backendHealth?.error ?: "Tap Test in Integrations whenever you're ready to verify connectivity."
                            else -> "Optional — Direct HTTPS downloads, Discovery (Reddit & Google Trends), Video Library, Gemini AI Studio, and Batch Center all work without a backend."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onOpenIntegrations,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("help_open_integrations_button")
                        ) {
                            Text("Open Extractor Setup")
                        }
                        OutlinedButton(
                            onClick = onBack,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("help_configure_later_button")
                        ) {
                            Text("Configure Later")
                        }
                    }
                }
            }

            // Beginner-friendly Android Phone Cloud Run Deploy Steps
            item {
                StudioCard {
                    Text("Deploy Backend from Your Android Phone", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Follow these steps inside Google Cloud Shell (shell.cloud.google.com) in Chrome:",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    val steps = listOf(
                        "1. Open shell.cloud.google.com and sign in to your Google Cloud account (Cloud Run billing enabled).",
                        "2. Enable services: gcloud services enable run.googleapis.com cloudbuild.googleapis.com artifactregistry.googleapis.com",
                        "3. Open the /backend folder from this project.",
                        "4. Generate a secret token: openssl rand -hex 24",
                        "5. Deploy: gcloud run deploy crosspost-warrior-extractor --source . --region europe-west2 --allow-unauthenticated --memory 1Gi --timeout 600 --set-env-vars EXTRACTOR_API_KEY=\"YOUR_TOKEN\"",
                        "6. Paste the returned https://...run.app URL and YOUR_TOKEN into Integrations → Connect Extractor Backend. Never paste the AI Studio preview URL or a Gemini API key."
                    )
                    steps.forEach { step ->
                        Text(
                            text = step,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            modifier = Modifier.padding(vertical = 3.dp)
                        )
                    }
                }
            }

            // Feature Registry Header
            item {
                SectionHeader(
                    title = "Canonical Feature Registry",
                    subtitle = "One implementation per capability · Honest live status"
                )
            }

            items(CANONICAL_FEATURE_REGISTRY, key = { it.name }) { entry ->
                val pillColor = when {
                    entry.status.contains("Tested", ignoreCase = true) -> StatusEmerald
                    entry.status.contains("Waiting", ignoreCase = true) -> StatusAmber
                    else -> ElectricBlueBright
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SurfaceLayer1,
                    border = BorderStroke(1.dp, BorderHairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(entry.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary, modifier = Modifier.weight(1f))
                            StatusPill(entry.status.uppercase(), pillColor)
                        }
                        Text("${entry.screen} · ${entry.canonicalService}", style = MaterialTheme.typography.labelSmall, color = ElectricBlueBright)
                        Text(entry.notes, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
            }
        }
    }
}
