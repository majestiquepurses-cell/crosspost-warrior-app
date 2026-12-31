package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.screens.*
import com.example.ui.theme.*
import com.example.viewmodel.CrosspostViewModel
import kotlinx.coroutines.flow.collectLatest

enum class PrimaryTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    DASHBOARD("Dashboard", Icons.Filled.Dashboard, Icons.Outlined.Dashboard, "nav_dashboard"),
    LIBRARY("Library", Icons.Filled.VideoLibrary, Icons.Outlined.VideoLibrary, "nav_library"),
    AI_STUDIO("AI Studio", Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome, "nav_ai_studio"),
    BATCH("Batch", Icons.Filled.DynamicFeed, Icons.Outlined.DynamicFeed, "nav_batch"),
    MORE("More", Icons.Filled.Menu, Icons.Outlined.Menu, "nav_more")
}

@Composable
fun AppWorkspace(
    viewModel: CrosspostViewModel,
    sharedUrl: String? = null,
    onConsumeSharedUrl: () -> Unit = {},
    onExitGuestMode: () -> Unit = {}
) {
    val profile by viewModel.profileState.collectAsStateWithLifecycle()
    val videosState by viewModel.videosState.collectAsStateWithLifecycle()
    val metadataState by viewModel.metadataState.collectAsStateWithLifecycle()
    val batchesState by viewModel.batchesState.collectAsStateWithLifecycle()
    val jobsState by viewModel.jobsState.collectAsStateWithLifecycle()
    val connectionsState by viewModel.connectionsState.collectAsStateWithLifecycle()
    val analyticsState by viewModel.analyticsState.collectAsStateWithLifecycle()
    val researchState by viewModel.researchState.collectAsStateWithLifecycle()
    val proposalsState by viewModel.proposalsState.collectAsStateWithLifecycle()
    val logsState by viewModel.logsState.collectAsStateWithLifecycle()

    val aiState by viewModel.aiState.collectAsStateWithLifecycle()
    val selectedEditorVideo by viewModel.selectedVideoForEditor.collectAsStateWithLifecycle()
    val selectedAiVideo by viewModel.selectedVideoForAi.collectAsStateWithLifecycle()
    val isImporting by viewModel.isImporting.collectAsStateWithLifecycle()
    val busyService by viewModel.busyService.collectAsStateWithLifecycle()
    val busyBatchId by viewModel.busyBatchId.collectAsStateWithLifecycle()
    val linkDownloadState by viewModel.linkDownloadState.collectAsStateWithLifecycle()

    // V2 StateFlows
    val v2 = remember(viewModel) { viewModel.v2 }
    val backendHealth by v2.backendHealth.collectAsStateWithLifecycle()
    val backendUrlDisplay by v2.backendUrlDisplay.collectAsStateWithLifecycle()
    val ytDataKeyConfigured by v2.ytDataKeyConfigured.collectAsStateWithLifecycle()
    val extractedPreview by v2.extractedPreview.collectAsStateWithLifecycle()
    val isExtracting by v2.isExtracting.collectAsStateWithLifecycle()
    val bulkQueue by v2.bulkQueue.collectAsStateWithLifecycle()
    val queueRunning by v2.queueRunning.collectAsStateWithLifecycle()
    val discoveryFilter by v2.discoveryFilter.collectAsStateWithLifecycle()
    val discoveryResults by v2.discoveryResults.collectAsStateWithLifecycle()
    val discoverySource by v2.discoverySource.collectAsStateWithLifecycle()
    val discoveryLoading by v2.discoveryLoading.collectAsStateWithLifecycle()
    val discoveryError by v2.discoveryError.collectAsStateWithLifecycle()
    val viralAnalysis by v2.viralAnalysis.collectAsStateWithLifecycle()
    val analysisRunning by v2.analysisRunning.collectAsStateWithLifecycle()
    val aiMessages by v2.aiMessages.collectAsStateWithLifecycle()
    val aiChatRunning by v2.aiChatRunning.collectAsStateWithLifecycle()
    val batchAiProgress by v2.batchAiProgress.collectAsStateWithLifecycle()
    val maxConcurrency by v2.maxConcurrency.collectAsStateWithLifecycle()
    val searchHistory by v2.searchHistory.collectAsStateWithLifecycle()
    val integrations by v2.integrations.collectAsStateWithLifecycle()
    val discoveryPlatformErrors by v2.discoveryPlatformErrors.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(PrimaryTab.DASHBOARD) }
    var activeSecondary by remember { mutableStateOf<SecondaryDestination?>(null) }
    var preselectedBatchIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var aiBatchVideoIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var activeSharedUrl by remember { mutableStateOf<String?>(null) }
    var focusIntegration by remember { mutableStateOf<com.example.data.IntegrationId?>(null) }

    LaunchedEffect(sharedUrl) {
        if (!sharedUrl.isNullOrBlank()) {
            activeSharedUrl = sharedUrl
            activeSecondary = SecondaryDestination.IMPORT_LINK
            onConsumeSharedUrl()
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.toastMessage.collectLatest { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        }
    }

    // BackHandler returns from secondary screens to More hub (or Dashboard) cleanly
    BackHandler(enabled = activeSecondary != null || currentTab != PrimaryTab.DASHBOARD) {
        if (activeSecondary != null) {
            activeSecondary = null
        } else {
            currentTab = PrimaryTab.DASHBOARD
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
    ) {
        val useRail = maxWidth >= 840.dp

        Scaffold(
            containerColor = ObsidianBackground,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = SurfaceLayer1,
                        tonalElevation = 0.dp
                    ) {
                        PrimaryTab.entries.forEach { tab ->
                            val selected = currentTab == tab && activeSecondary == null
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    activeSecondary = null
                                    currentTab = tab
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = ElectricBlueBright,
                                    selectedTextColor = ElectricBlueBright,
                                    indicatorColor = ElectricBlueContainer,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                ),
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = SurfaceLayer1
                    ) {
                        Spacer(Modifier.height(12.dp))
                        PrimaryTab.entries.forEach { tab ->
                            val selected = currentTab == tab && activeSecondary == null
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    activeSecondary = null
                                    currentTab = tab
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = ElectricBlueBright,
                                    selectedTextColor = ElectricBlueBright,
                                    indicatorColor = ElectricBlueContainer,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                )
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (viewModel.isGuestMode) {
                        Surface(
                            color = ElectricBlueContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Guest Preview · Local only (not cloud-synced)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ElectricBlueBright,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = onExitGuestMode,
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("guest_banner_sign_in_button")
                                ) {
                                    Text("Sign In", color = TextPrimary)
                                }
                            }
                        }
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (activeSecondary) {
                        SecondaryDestination.VIRAL_DISCOVERY -> ViralDiscoveryScreen(
                            filter = discoveryFilter,
                            results = discoveryResults,
                            sourceLabel = discoverySource,
                            loading = discoveryLoading,
                            error = discoveryError,
                            integrations = integrations,
                            platformErrors = discoveryPlatformErrors,
                            onUpdateFilter = v2::updateDiscoveryFilter,
                            onRunSearch = v2::runViralDiscovery,
                            onSearchAllConnected = v2::searchAllConnectedPlatforms,
                            onSendSelectedToQueue = { selected, maxH ->
                                v2.enqueueUrls(
                                    urls = selected.filterNot { it.isDemoData }.map { it.sourceUrl },
                                    formatId = null,
                                    maxHeight = maxH,
                                    qualityLabel = "${maxH}p MP4",
                                    rightsConfirmed = true,
                                    prefillTitles = selected.associate { it.sourceUrl to it.title },
                                    prefillThumbs = selected.associate { it.sourceUrl to it.thumbnailUrl },
                                    autoStart = true
                                )
                                activeSecondary = SecondaryDestination.BULK_DOWNLOADS
                            },
                            onAnalyzeSelected = { selected ->
                                v2.analyzeDiscoveredVideos(selected)
                                activeSecondary = SecondaryDestination.AI_RESEARCH
                            },
                            onSaveSearch = { v2.saveDiscoverySearch() },
                            onSaveCollection = v2::saveCollectionToResearch,
                            onOpenIntegrations = { targetId ->
                                focusIntegration = targetId
                                activeSecondary = SecondaryDestination.INTEGRATIONS
                            },
                            searchHistory = searchHistory,
                            onBack = { activeSecondary = null }
                        )
                        SecondaryDestination.BULK_DOWNLOADS -> BulkDownloadManagerScreen(
                            queue = bulkQueue,
                            queueRunning = queueRunning,
                            backendUrlConfigured = !backendUrlDisplay.isNullOrBlank(),
                            onStartQueue = v2::startQueueProcessing,
                            onCancelItem = v2::cancelQueueItem,
                            onRetryItem = v2::retryQueueItem,
                            onRemoveItem = v2::removeQueueItem,
                            onClearCompleted = v2::clearCompletedQueueItems,
                            onOpenUniversalDownloader = { activeSecondary = SecondaryDestination.IMPORT_LINK },
                            onOpenIntegrations = { activeSecondary = SecondaryDestination.INTEGRATIONS },
                            onOpenInAi = { ids ->
                                aiBatchVideoIds = ids
                                viewModel.selectVideoForAi(ids.firstOrNull())
                                activeSecondary = null
                                currentTab = PrimaryTab.AI_STUDIO
                            },
                            onSendToBatch = { ids ->
                                preselectedBatchIds = ids
                                activeSecondary = null
                                currentTab = PrimaryTab.BATCH
                            },
                            maxConcurrency = maxConcurrency,
                            onSetConcurrency = v2::setMaxConcurrency,
                            onPauseItem = v2::pauseQueueItem,
                            onBack = { activeSecondary = null }
                        )
                        SecondaryDestination.AI_RESEARCH -> GeminiResearchAssistantScreen(
                            discoveredCount = discoveryResults.size,
                            analysis = viralAnalysis,
                            analysisRunning = analysisRunning,
                            messages = aiMessages,
                            chatRunning = aiChatRunning,
                            onRunAnalysis = { v2.analyzeDiscoveredVideos(discoveryResults) },
                            onAskQuestion = { q -> v2.askResearchAssistant(q, discoveryResults) },
                            onSaveInsightToResearch = { type, title, notes ->
                                viewModel.addResearchItem(type, title, notes, listOf("YOUTUBE"))
                            },
                            onOpenDiscovery = { activeSecondary = SecondaryDestination.VIRAL_DISCOVERY },
                            onBack = { activeSecondary = null }
                        )
                        SecondaryDestination.IMPORT_LINK -> ImportFromLinkScreen(
                            state = linkDownloadState,
                            availableStorageBytes = remember(linkDownloadState.storageTarget, linkDownloadState.phase) {
                                viewModel.getAvailableDownloadStorageBytes()
                            },
                            onValidateLink = viewModel::validateDownloadLink,
                            onStartDownload = viewModel::startLinkDownload,
                            onCancelDownload = viewModel::cancelLinkDownload,
                            onRetryDownload = viewModel::retryLinkDownload,
                            onReset = viewModel::resetLinkDownloadState,
                            onSelectStorageTarget = viewModel::setLinkStorageTarget,
                            onOpenInAi = { vidId ->
                                viewModel.selectVideoForAi(vidId)
                                activeSecondary = null
                                currentTab = PrimaryTab.AI_STUDIO
                            },
                            onSendToBatch = { vidId ->
                                preselectedBatchIds = listOf(vidId)
                                activeSecondary = null
                                currentTab = PrimaryTab.BATCH
                            },
                            onOpenInLibrary = {
                                activeSecondary = null
                                currentTab = PrimaryTab.LIBRARY
                            },
                            bulkQueueCount = bulkQueue.size,
                            backendConfigured = !backendUrlDisplay.isNullOrBlank(),
                            extractedPreview = extractedPreview,
                            isExtracting = isExtracting,
                            onExtractQualities = v2::extractQualityOptions,
                            onEnqueueBulkUrls = { urls, fmtId, maxH, label, rights ->
                                v2.enqueueUrls(urls, fmtId, maxH, label, rights)
                            },
                            onOpenBulkQueue = { activeSecondary = SecondaryDestination.BULK_DOWNLOADS },
                            onOpenIntegrations = { activeSecondary = SecondaryDestination.INTEGRATIONS },
                            prefilledSharedUrl = activeSharedUrl,
                            onConsumeSharedUrl = { activeSharedUrl = null },
                            onBack = { activeSecondary = null }
                        )
                        SecondaryDestination.EDITOR -> VideoEditorScreen(
                            videosState = videosState,
                            selectedVideoId = selectedEditorVideo,
                            onSelectVideo = { viewModel.selectVideoForEditor(it) },
                            onSavePrep = viewModel::saveVideoPrep,
                            onBack = { activeSecondary = null }
                        )
                        SecondaryDestination.PUBLISHING -> PublishingCenterScreen(
                            jobsState = jobsState,
                            onBack = { activeSecondary = null }
                        )
                        SecondaryDestination.ANALYTICS -> AnalyticsScreen(
                            analyticsState = analyticsState,
                            jobsState = jobsState,
                            onOpenIntegrations = { activeSecondary = SecondaryDestination.INTEGRATIONS },
                            onBack = { activeSecondary = null }
                        )
                        SecondaryDestination.RESEARCH -> ResearchCenterScreen(
                            researchState = researchState,
                            proposalsState = proposalsState,
                            aiState = aiState,
                            onAddResearch = viewModel::addResearchItem,
                            onDeleteResearch = viewModel::deleteResearchItem,
                            onBrainstorm = viewModel::brainstormTopics,
                            onGenerateProposal = viewModel::generateImprovementProposal,
                            onUpdateProposalStatus = viewModel::updateProposalStatus,
                            onOpenDiscovery = { activeSecondary = SecondaryDestination.VIRAL_DISCOVERY },
                            onOpenAiResearch = { activeSecondary = SecondaryDestination.AI_RESEARCH },
                            onBack = { activeSecondary = null }
                        )
                        SecondaryDestination.INTEGRATIONS -> IntegrationsScreen(
                            integrations = integrations,
                            onSaveIntegrationCredentials = v2::saveIntegrationCredentials,
                            onRemoveIntegrationCredentials = v2::removeIntegrationCredentials,
                            onTestIntegration = { id ->
                                v2.testIntegration(id) { testedId, result ->
                                    viewModel.syncServiceStatusFromIntegrationTest(testedId, result)
                                }
                            },
                            onLaunchIntegrationOAuth = v2::launchIntegrationOAuth,
                            backendUrlDisplay = backendUrlDisplay,
                            backendHealth = backendHealth,
                            onSaveBackendConfig = v2::saveBackendConfig,
                            onTestBackendHealth = v2::testBackendHealth,
                            onClearBackendConfig = v2::clearBackendConfig,
                            onOpenHelp = { activeSecondary = SecondaryDestination.HELP_STATUS },
                            focusIntegration = focusIntegration,
                            onBack = {
                                focusIntegration = null
                                activeSecondary = null
                            }
                        )
                        SecondaryDestination.HELP_STATUS -> HelpAndStatusScreen(
                            backendUrlDisplay = backendUrlDisplay,
                            backendHealth = backendHealth,
                            onOpenIntegrations = { activeSecondary = SecondaryDestination.INTEGRATIONS },
                            onBack = { activeSecondary = null }
                        )
                        SecondaryDestination.SETTINGS -> SettingsScreen(
                            profile = profile,
                            isGuestMode = viewModel.isGuestMode,
                            onExitGuestMode = onExitGuestMode,
                            onUpdateSetting = viewModel::updateSetting,
                            onBuildBackupJson = viewModel::buildMetadataBackupJson,
                            onNotify = viewModel::emitNotice,
                            onOpenIntegrations = {
                                focusIntegration = null
                                activeSecondary = SecondaryDestination.INTEGRATIONS
                            },
                            connectedIntegrationsCount = integrations.count { it.isConnected },
                            totalIntegrationsCount = integrations.size,
                            onBack = { activeSecondary = null }
                        )
                        null -> when (currentTab) {
                            PrimaryTab.DASHBOARD -> DashboardScreen(
                                videosState = videosState,
                                batchesState = batchesState,
                                jobsState = jobsState,
                                connectionsState = connectionsState,
                                analyticsState = analyticsState,
                                proposalsState = proposalsState,
                                logsState = logsState,
                                onQuickImport = { currentTab = PrimaryTab.LIBRARY },
                                onOpenImportLink = { activeSecondary = SecondaryDestination.IMPORT_LINK },
                                onOpenAiStudio = { currentTab = PrimaryTab.AI_STUDIO },
                                onOpenBatchCenter = { currentTab = PrimaryTab.BATCH },
                                onOpenIntegrations = { activeSecondary = SecondaryDestination.INTEGRATIONS },
                                onOpenResearch = { activeSecondary = SecondaryDestination.RESEARCH },
                                bulkQueueCount = bulkQueue.size,
                                onOpenViralDiscovery = { activeSecondary = SecondaryDestination.VIRAL_DISCOVERY },
                                onOpenBulkDownloads = { activeSecondary = SecondaryDestination.BULK_DOWNLOADS },
                                onOpenAiResearch = { activeSecondary = SecondaryDestination.AI_RESEARCH }
                            )
                            PrimaryTab.LIBRARY -> LibraryScreen(
                                videosState = videosState,
                                isImporting = isImporting,
                                onImportUri = { uri, rights, cat -> viewModel.importVideoFromUri(uri, rights, cat) },
                                onImportUrl = viewModel::importVideoFromUrl,
                                onOpenImportLink = { activeSecondary = SecondaryDestination.IMPORT_LINK },
                                onRenameUpdate = viewModel::renameOrUpdateVideo,
                                onDeleteVideo = viewModel::deleteVideo,
                                onOpenInEditor = { vidId ->
                                    viewModel.selectVideoForEditor(vidId)
                                    activeSecondary = SecondaryDestination.EDITOR
                                },
                                onOpenInAi = { vidId ->
                                    viewModel.selectVideoForAi(vidId)
                                    currentTab = PrimaryTab.AI_STUDIO
                                },
                                onSendSelectionToBatch = { ids ->
                                    preselectedBatchIds = ids
                                    currentTab = PrimaryTab.BATCH
                                },
                                onSendSelectionToAi = { ids ->
                                    aiBatchVideoIds = ids
                                    viewModel.selectVideoForAi(ids.firstOrNull())
                                    currentTab = PrimaryTab.AI_STUDIO
                                },
                                onOpenBulkDownloads = { activeSecondary = SecondaryDestination.BULK_DOWNLOADS }
                            )
                            PrimaryTab.AI_STUDIO -> AiStudioScreen(
                                videosState = videosState,
                                metadataState = metadataState,
                                selectedVideoId = selectedAiVideo,
                                aiState = aiState,
                                onSelectVideo = viewModel::selectVideoForAi,
                                onGenerateForPlatform = viewModel::generateAiMetadata,
                                onSaveMetadata = viewModel::saveAndApproveMetadata,
                                batchVideoIds = aiBatchVideoIds,
                                batchAiProgress = batchAiProgress,
                                onGenerateBatchMetadata = v2::generateBatchMetadata,
                                onClearBatchSelection = { aiBatchVideoIds = emptyList() },
                                onOpenResearchAssistant = { activeSecondary = SecondaryDestination.AI_RESEARCH }
                            )
                            PrimaryTab.BATCH -> BatchCenterScreen(
                                videosState = videosState,
                                batchesState = batchesState,
                                jobsState = jobsState,
                                preselectedVideoIds = preselectedBatchIds,
                                busyBatchId = busyBatchId,
                                onCreateBatch = { name, vids, plats, priv, sched ->
                                    preselectedBatchIds = emptyList()
                                    viewModel.createBatch(name, vids, plats, priv, sched)
                                },
                                onApproveBatch = viewModel::approveBatch,
                                onStartOrRetryBatch = viewModel::startOrRetryBatch
                            )
                            PrimaryTab.MORE -> MoreHubScreen(
                                onOpenDestination = { dest -> activeSecondary = dest }
                            )
                        }
                    }
                    }
                }
            }
        }
    }
}
