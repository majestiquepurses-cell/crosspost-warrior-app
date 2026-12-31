package com.example.viewmodel

import android.content.Context
import android.net.Uri
import com.example.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Coordinates Crosspost Warrior V2 workflows:
 * - Companion yt-dlp / FFmpeg backend config & health checks
 * - Universal single / multi-link / .txt URL inspection & quality extraction
 * - Bulk Download Manager queue (direct HTTPS + backend yt-dlp with cancel/retry/resume & duplicate detection)
 * - Viral Discovery (real YouTube Data API v3 or companion backend — zero fake results)
 * - Gemini AI Research Assistant & real retrieved video analysis
 * - Batch AI Metadata generation for multiple videos together
 */
class V2WorkspaceController(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val tokenVault: SecureTokenVault,
    private val aiRepo: GeminiAiRepository,
    private val linkDownloader: VideoLinkDownloader,
    val backendClient: BackendExtractorClient,
    val integrationsManager: IntegrationsManager,
    private val getExistingVideos: () -> List<VideoRecord>,
    private val getMaxDownloadBytes: () -> Long,
    private val onVerifiedVideoReady: suspend (VideoRecord, String) -> Result<VideoRecord>,
    private val onSaveMetadataPackage: suspend (MetadataPackage) -> Unit,
    private val onSaveResearchItem: (String, String, String, List<String>) -> Unit,
    private val onUpdateAiStatus: (AiOperationState) -> Unit,
    private val onNotify: (String) -> Unit
) {
    private val _integrations = MutableStateFlow<List<IntegrationState>>(
        IntegrationId.entries.map { IntegrationState(id = it) }
    )
    val integrations: StateFlow<List<IntegrationState>> = _integrations.asStateFlow()

    private val _discoveryPlatformErrors = MutableStateFlow<Map<DiscoverySourcePlatform, String>>(emptyMap())
    val discoveryPlatformErrors: StateFlow<Map<DiscoverySourcePlatform, String>> = _discoveryPlatformErrors.asStateFlow()

    private val _backendHealth = MutableStateFlow<BackendHealthInfo?>(null)
    val backendHealth: StateFlow<BackendHealthInfo?> = _backendHealth.asStateFlow()

    private val _backendUrlDisplay = MutableStateFlow<String?>(null)
    val backendUrlDisplay: StateFlow<String?> = _backendUrlDisplay.asStateFlow()

    private val _ytDataKeyConfigured = MutableStateFlow(false)
    val ytDataKeyConfigured: StateFlow<Boolean> = _ytDataKeyConfigured.asStateFlow()

    private val _extractedPreview = MutableStateFlow<BackendExtractedInfo?>(null)
    val extractedPreview: StateFlow<BackendExtractedInfo?> = _extractedPreview.asStateFlow()

    private val _isExtracting = MutableStateFlow(false)
    val isExtracting: StateFlow<Boolean> = _isExtracting.asStateFlow()

    private val _bulkQueue = MutableStateFlow<List<BulkQueueItem>>(emptyList())
    val bulkQueue: StateFlow<List<BulkQueueItem>> = _bulkQueue.asStateFlow()

    private val _queueRunning = MutableStateFlow(false)
    val queueRunning: StateFlow<Boolean> = _queueRunning.asStateFlow()

    private val _discoveryFilter = MutableStateFlow(DiscoveryFilter())
    val discoveryFilter: StateFlow<DiscoveryFilter> = _discoveryFilter.asStateFlow()

    private val _discoveryResults = MutableStateFlow<List<DiscoveredVideo>>(emptyList())
    val discoveryResults: StateFlow<List<DiscoveredVideo>> = _discoveryResults.asStateFlow()

    private val _discoverySource = MutableStateFlow<String?>(null)
    val discoverySource: StateFlow<String?> = _discoverySource.asStateFlow()

    private val _discoveryLoading = MutableStateFlow(false)
    val discoveryLoading: StateFlow<Boolean> = _discoveryLoading.asStateFlow()

    private val _discoveryError = MutableStateFlow<String?>(null)
    val discoveryError: StateFlow<String?> = _discoveryError.asStateFlow()

    private val _viralAnalysis = MutableStateFlow<ViralAnalysisResult?>(null)
    val viralAnalysis: StateFlow<ViralAnalysisResult?> = _viralAnalysis.asStateFlow()

    private val _analysisRunning = MutableStateFlow(false)
    val analysisRunning: StateFlow<Boolean> = _analysisRunning.asStateFlow()

    private val _aiMessages = MutableStateFlow<List<AiResearchMessage>>(emptyList())
    val aiMessages: StateFlow<List<AiResearchMessage>> = _aiMessages.asStateFlow()

    private val _aiChatRunning = MutableStateFlow(false)
    val aiChatRunning: StateFlow<Boolean> = _aiChatRunning.asStateFlow()

    private val _batchAiProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val batchAiProgress: StateFlow<Pair<Int, Int>?> = _batchAiProgress.asStateFlow()

    private val _maxConcurrency = MutableStateFlow(2)
    val maxConcurrency: StateFlow<Int> = _maxConcurrency.asStateFlow()

    private val _searchHistory = MutableStateFlow<List<String>>(emptyList())
    val searchHistory: StateFlow<List<String>> = _searchHistory.asStateFlow()

    private val queueStoreFile: File by lazy { File(appContext.filesDir, "bulk_queue_state.json") }
    private val historyStoreFile: File by lazy { File(appContext.filesDir, "discovery_history.json") }

    private var queueJob: Job? = null
    private val itemJobs = mutableMapOf<String, Job>()

    init {
        refreshConfigSummary()
        refreshIntegrations()
        restorePersistedQueue()
        restoreSearchHistory()
    }

    fun refreshIntegrations() {
        scope.launch {
            _integrations.value = integrationsManager.loadAllStates()
            _ytDataKeyConfigured.value = !tokenVault.getYouTubeDataApiKey().isNullOrBlank()
        }
    }

    fun saveIntegrationCredentials(id: IntegrationId, values: Map<String, String>) {
        scope.launch {
            integrationsManager.saveFields(id, values)
            _integrations.value = integrationsManager.loadAllStates()
            _ytDataKeyConfigured.value = !tokenVault.getYouTubeDataApiKey().isNullOrBlank()
            onNotify("Saved encrypted ${id.label} credentials. Tap Test Connection to verify.")
        }
    }

    fun removeIntegrationCredentials(id: IntegrationId) {
        scope.launch {
            integrationsManager.removeCredentials(id)
            _integrations.value = integrationsManager.loadAllStates()
            _ytDataKeyConfigured.value = !tokenVault.getYouTubeDataApiKey().isNullOrBlank()
            onNotify("Removed ${id.label} credentials from Android Keystore.")
        }
    }

    fun testIntegration(id: IntegrationId, onResult: ((IntegrationId, IntegrationTestResult) -> Unit)? = null) {
        scope.launch {
            _integrations.update { list ->
                list.map { if (it.id == id) it.copy(isTesting = true) else it }
            }
            val res = integrationsManager.testConnection(id)
            _integrations.value = integrationsManager.loadAllStates()
            onResult?.invoke(id, res)
            if (res.ok) {
                onNotify("${id.label} connected: ${res.accountName}")
            } else {
                onNotify(res.error ?: "${id.label} verification failed.")
            }
        }
    }

    fun launchIntegrationOAuth(id: IntegrationId, onOpenUrl: (String) -> Unit) {
        scope.launch {
            integrationsManager.buildOAuthUrl(id)
                .onSuccess { onOpenUrl(it) }
                .onFailure { onNotify(it.localizedMessage ?: "OAuth setup incomplete.") }
        }
    }

    fun setMaxConcurrency(limit: Int) {
        _maxConcurrency.value = limit.coerceIn(1, 3)
        onNotify("Concurrent downloads set to ${_maxConcurrency.value}.")
    }

    private fun persistQueueSnapshot() {
        runCatching {
            val arr = JSONArray()
            _bulkQueue.value.take(100).forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("url", item.url)
                        put("title", item.title)
                        put("classification", item.classification.name)
                        put("sourceLabel", item.sourceLabel)
                        put("formatId", item.formatId ?: "")
                        put("qualityLabel", item.qualityLabel)
                        put("maxHeight", item.maxHeight)
                        put("status", item.status.name)
                        put("bytesDownloaded", item.bytesDownloaded)
                        put("totalBytes", item.totalBytes)
                        put("statusMessage", item.statusMessage)
                        put("errorMessage", item.errorMessage ?: "")
                        put("backendJobId", item.backendJobId ?: "")
                        put("duplicateOfTitle", item.duplicateOfTitle ?: "")
                        put("verifiedVideoId", item.verifiedVideoId ?: "")
                        put("niche", item.niche)
                        put("collection", item.collection)
                        put("createdAtEpochMs", item.createdAtEpochMs)
                    }
                )
            }
            queueStoreFile.writeText(arr.toString())
        }
    }

    private fun restorePersistedQueue() {
        runCatching {
            if (!queueStoreFile.exists()) return
            val arr = JSONArray(queueStoreFile.readText())
            val restored = mutableListOf<BulkQueueItem>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val rawStatus = runCatching { QueueItemStatus.valueOf(o.optString("status")) }
                    .getOrDefault(QueueItemStatus.QUEUED)
                // Recover interrupted in-flight jobs honestly as PAUSED so user can resume/retry
                val recoveredStatus = if (rawStatus in setOf(
                        QueueItemStatus.EXTRACTING,
                        QueueItemStatus.DOWNLOADING,
                        QueueItemStatus.PROCESSING_FFMPEG,
                        QueueItemStatus.VERIFYING
                    )
                ) QueueItemStatus.PAUSED else rawStatus
                val recoveredMsg = if (recoveredStatus != rawStatus) {
                    "Interrupted by app close · Tap Retry / Resume"
                } else o.optString("statusMessage", "Waiting in queue")

                restored += BulkQueueItem(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    url = o.optString("url"),
                    title = o.optString("title"),
                    classification = runCatching { SourceClassification.valueOf(o.optString("classification")) }
                        .getOrDefault(SourceClassification.DIRECT_HTTPS),
                    sourceLabel = o.optString("sourceLabel", "Direct HTTPS"),
                    formatId = o.optString("formatId").takeIf { it.isNotBlank() },
                    qualityLabel = o.optString("qualityLabel", "720p MP4"),
                    maxHeight = o.optInt("maxHeight", 720),
                    status = recoveredStatus,
                    bytesDownloaded = o.optLong("bytesDownloaded", 0L),
                    totalBytes = o.optLong("totalBytes", -1L),
                    statusMessage = recoveredMsg,
                    errorMessage = o.optString("errorMessage").takeIf { it.isNotBlank() },
                    backendJobId = o.optString("backendJobId").takeIf { it.isNotBlank() },
                    duplicateOfTitle = o.optString("duplicateOfTitle").takeIf { it.isNotBlank() },
                    verifiedVideoId = o.optString("verifiedVideoId").takeIf { it.isNotBlank() },
                    niche = o.optString("niche", "General"),
                    collection = o.optString("collection", "Default"),
                    createdAtEpochMs = o.optLong("createdAtEpochMs", System.currentTimeMillis())
                )
            }
            if (restored.isNotEmpty()) _bulkQueue.value = restored
        }
    }

    private fun restoreSearchHistory() {
        runCatching {
            if (!historyStoreFile.exists()) return
            val arr = JSONArray(historyStoreFile.readText())
            _searchHistory.value = List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        }
    }

    private fun recordSearchHistory(term: String) {
        val clean = term.trim()
        if (clean.isBlank()) return
        val next = (listOf(clean) + _searchHistory.value.filterNot { it.equals(clean, ignoreCase = true) }).take(15)
        _searchHistory.value = next
        runCatching {
            val arr = JSONArray()
            next.forEach { arr.put(it) }
            historyStoreFile.writeText(arr.toString())
        }
    }

    fun refreshConfigSummary() {
        scope.launch {
            _backendUrlDisplay.value = tokenVault.getBackendUrl()
            _ytDataKeyConfigured.value = !tokenVault.getYouTubeDataApiKey().isNullOrBlank()
        }
    }

    fun saveBackendConfig(url: String, apiKey: String?) {
        val trimmed = url.trim().trimEnd('/')
        if (trimmed.isNotBlank()) {
            val check = SafeUrlValidator.validateSyntax(trimmed)
            if (!check.valid) {
                onNotify("Backend URL rejected: ${check.error}")
                return
            }
        }
        scope.launch {
            tokenVault.saveBackendConfig(trimmed, apiKey)
            _backendUrlDisplay.value = tokenVault.getBackendUrl()
            onNotify("Saved extraction backend config encrypted in Android Keystore.")
            testBackendHealth()
        }
    }

    fun clearBackendConfig() {
        scope.launch {
            tokenVault.clearBackendConfig()
            _backendUrlDisplay.value = null
            _backendHealth.value = null
            onNotify("Cleared extraction backend credentials.")
        }
    }

    fun saveYouTubeDataApiKey(apiKey: String) {
        scope.launch {
            tokenVault.saveYouTubeDataApiKey(apiKey)
            _ytDataKeyConfigured.value = !tokenVault.getYouTubeDataApiKey().isNullOrBlank()
            onNotify(
                if (_ytDataKeyConfigured.value) "YouTube Data API key saved encrypted in Android Keystore."
                else "YouTube Data API key cleared."
            )
        }
    }

    fun testBackendHealth() {
        scope.launch {
            val info = backendClient.checkHealth()
            _backendHealth.value = info
            if (info.ok) {
                val ff = if (info.ffmpegAvailable) "FFmpeg ready" else "FFmpeg missing"
                onNotify("Backend online · yt-dlp ${info.ytDlpVersion ?: "?"} · $ff")
            } else {
                onNotify(info.error ?: "Backend unreachable.")
            }
        }
    }

    // -----------------------------------------------------------------------
    // Extraction & Quality Preview
    // -----------------------------------------------------------------------

    fun extractQualityOptions(rawUrl: String) {
        val trimmed = rawUrl.trim()
        val (classification, label) = BulkUrlParser.classifyUrl(trimmed)
        if (classification == SourceClassification.INVALID || classification == SourceClassification.UNSUPPORTED_DRM) {
            _extractedPreview.value = null
            onNotify(label)
            return
        }
        scope.launch {
            _isExtracting.value = true
            _extractedPreview.value = null
            try {
                if (classification == SourceClassification.BACKEND_YTDLP) {
                    backendClient.extractMetadata(trimmed)
                        .onSuccess { info ->
                            _extractedPreview.value = info
                            onNotify("Extracted ${info.formats.size} quality option(s) via yt-dlp backend.")
                        }
                        .onFailure { err ->
                            onNotify(err.localizedMessage ?: "Backend extraction failed.")
                        }
                } else {
                    val res = linkDownloader.validateLink(trimmed, getMaxDownloadBytes(), getExistingVideos())
                    if (res.valid) {
                        onNotify("Direct HTTPS video verified (${res.mimeType ?: "video/mp4"} · ${if (res.contentLengthBytes > 0) formatFileSize(res.contentLengthBytes) else "streaming"}). Add to queue or download directly.")
                    } else {
                        onNotify(res.error ?: "Direct URL validation failed.")
                    }
                }
            } finally {
                _isExtracting.value = false
            }
        }
    }

    // -----------------------------------------------------------------------
    // Bulk Download Queue
    // -----------------------------------------------------------------------

    fun enqueueUrls(
        urls: List<String>,
        formatId: String? = null,
        maxHeight: Int = 720,
        qualityLabel: String = "${maxHeight}p MP4",
        rightsConfirmed: Boolean = true,
        prefillTitles: Map<String, String> = emptyMap(),
        prefillThumbs: Map<String, String?> = emptyMap(),
        autoStart: Boolean = true
    ): Int {
        if (!rightsConfirmed) {
            onNotify("Confirm download rights before queuing videos.")
            return 0
        }
        val existingVideos = getExistingVideos()
        val existingQueueUrls = _bulkQueue.value.map { it.url.lowercase() }.toSet()
        val backendConfigured = !_backendUrlDisplay.value.isNullOrBlank()
        val additions = mutableListOf<BulkQueueItem>()

        for (raw in urls) {
            val cleanUrl = raw.trim()
            if (cleanUrl.isBlank() || cleanUrl.lowercase() in existingQueueUrls) continue
            val (classification, sourceLabel) = BulkUrlParser.classifyUrl(cleanUrl)
            val dupTitle = existingVideos.firstOrNull {
                !it.sourceUrl.isNullOrBlank() && it.sourceUrl.equals(cleanUrl, ignoreCase = true)
            }?.title

            val initialStatus = when {
                dupTitle != null -> QueueItemStatus.SKIPPED_DUPLICATE
                classification == SourceClassification.INVALID -> QueueItemStatus.FAILED
                classification == SourceClassification.UNSUPPORTED_DRM -> QueueItemStatus.FAILED
                classification == SourceClassification.BACKEND_YTDLP && !backendConfigured -> QueueItemStatus.BACKEND_REQUIRED
                else -> QueueItemStatus.QUEUED
            }
            val initialMsg = when (initialStatus) {
                QueueItemStatus.SKIPPED_DUPLICATE -> "Already in Library as '$dupTitle'"
                QueueItemStatus.FAILED -> sourceLabel
                QueueItemStatus.BACKEND_REQUIRED -> "Deploy/connect /backend (yt-dlp + FFmpeg) in Integrations"
                else -> "Waiting in download queue"
            }

            additions.add(
                BulkQueueItem(
                    id = UUID.randomUUID().toString(),
                    url = cleanUrl,
                    title = prefillTitles[cleanUrl].orEmpty()
                        .ifBlank { cleanUrl.substringAfterLast('/').substringBefore('?').ifBlank { "Queued Video" } }
                        .take(160),
                    classification = classification,
                    sourceLabel = sourceLabel,
                    formatId = formatId,
                    qualityLabel = qualityLabel,
                    maxHeight = maxHeight,
                    status = initialStatus,
                    statusMessage = initialMsg,
                    errorMessage = if (initialStatus == QueueItemStatus.FAILED || initialStatus == QueueItemStatus.BACKEND_REQUIRED) initialMsg else null,
                    duplicateOfTitle = dupTitle,
                    rightsConfirmed = true,
                    thumbnailUrl = prefillThumbs[cleanUrl]
                )
            )
        }

        if (additions.isEmpty()) {
            onNotify("No new valid URLs to queue (duplicates skipped).")
            return 0
        }

        _bulkQueue.update { additions + it }
        persistQueueSnapshot()
        onNotify("Added ${additions.size} link(s) to Bulk Download Manager.")
        if (autoStart) startQueueProcessing()
        return additions.size
    }

    fun startQueueProcessing() {
        if (queueJob?.isActive == true) return
        queueJob = scope.launch {
            _queueRunning.value = true
            try {
                while (true) {
                    val activeCount = itemJobs.count { it.value.isActive }
                    val slots = (_maxConcurrency.value - activeCount).coerceAtLeast(0)
                    val pending = _bulkQueue.value.filter { it.status == QueueItemStatus.QUEUED && it.id !in itemJobs }
                    if (pending.isEmpty() && activeCount == 0) break

                    pending.take(slots).forEach { item ->
                        val j = scope.launch {
                            try {
                                processQueueItem(item)
                            } finally {
                                itemJobs.remove(item.id)
                                persistQueueSnapshot()
                            }
                        }
                        itemJobs[item.id] = j
                    }
                    delay(350L)
                }
            } finally {
                _queueRunning.value = false
                persistQueueSnapshot()
            }
        }
    }

    private suspend fun processQueueItem(item: BulkQueueItem) {
        if (item.classification == SourceClassification.BACKEND_YTDLP) {
            processBackendItem(item)
        } else {
            processDirectHttpsItem(item)
        }
    }

    private suspend fun processDirectHttpsItem(item: BulkQueueItem) {
        updateItem(item.id) {
            it.copy(status = QueueItemStatus.EXTRACTING, statusMessage = "Validating direct HTTPS link...", errorMessage = null)
        }
        val validation = linkDownloader.validateLink(item.url, getMaxDownloadBytes(), getExistingVideos())
        if (!validation.valid) {
            updateItem(item.id) {
                it.copy(status = QueueItemStatus.FAILED, statusMessage = "Validation failed", errorMessage = validation.error)
            }
            return
        }
        updateItem(item.id) {
            it.copy(
                title = if (it.title.isBlank() || it.title == "Queued Video") validation.filename.substringBeforeLast('.') else it.title,
                totalBytes = validation.contentLengthBytes,
                status = QueueItemStatus.DOWNLOADING,
                statusMessage = "Streaming securely..."
            )
        }

        try {
            val res = linkDownloader.downloadAndVerifyVideo(
                validation = validation,
                maxFileSizeBytes = getMaxDownloadBytes(),
                storageTarget = DownloadStorageTarget.APP_LOCAL,
                onProgress = { phase, dl, total, spd, eta, msg ->
                    val qStatus = when (phase) {
                        DownloadPhase.VERIFYING -> QueueItemStatus.VERIFYING
                        DownloadPhase.SAVING -> QueueItemStatus.VERIFYING
                        else -> QueueItemStatus.DOWNLOADING
                    }
                    updateItem(item.id) {
                        it.copy(
                            status = qStatus,
                            bytesDownloaded = dl,
                            totalBytes = total,
                            speedBytesPerSec = spd,
                            etaSeconds = eta,
                            statusMessage = msg
                        )
                    }
                },
                onStepUpdate = {}
            )

            res.onSuccess { outcome ->
                finalizeVerifiedOutcome(item, outcome.inspected, outcome.verifiedMimeType, outcome.finalSourceUrl, outcome.savedDisplayLocation)
            }.onFailure { err ->
                updateItem(item.id) {
                    it.copy(status = QueueItemStatus.FAILED, speedBytesPerSec = 0L, statusMessage = "Download failed", errorMessage = err.localizedMessage)
                }
            }
        } catch (e: CancellationException) {
            updateItem(item.id) {
                it.copy(status = QueueItemStatus.CANCELLED, speedBytesPerSec = 0L, statusMessage = "Cancelled · Tap Retry to resume")
            }
        }
    }

    private suspend fun processBackendItem(item: BulkQueueItem) {
        updateItem(item.id) {
            it.copy(status = QueueItemStatus.EXTRACTING, statusMessage = "Queuing yt-dlp extraction on backend...", errorMessage = null)
        }
        val jobId = backendClient.startDownloadJob(item.url, item.formatId, item.maxHeight).getOrElse { err ->
            updateItem(item.id) {
                it.copy(
                    status = QueueItemStatus.FAILED,
                    statusMessage = "Backend queue failed",
                    errorMessage = err.localizedMessage
                )
            }
            return
        }
        updateItem(item.id) { it.copy(backendJobId = jobId, statusMessage = "Backend job started...") }

        try {
            var completedFilename = "video.mp4"
            var ready = false
            for (attempt in 0 until 180) { // Up to ~6 minutes polling
                delay(2000L)
                val status = backendClient.pollJobStatus(jobId).getOrElse { err ->
                    updateItem(item.id) {
                        it.copy(status = QueueItemStatus.FAILED, errorMessage = err.localizedMessage, statusMessage = "Lost backend status")
                    }
                    return
                }
                when (status.status) {
                    "DOWNLOADING", "QUEUED" -> updateItem(item.id) {
                        it.copy(
                            status = QueueItemStatus.DOWNLOADING,
                            bytesDownloaded = status.bytesDownloaded,
                            totalBytes = status.totalBytes,
                            speedBytesPerSec = status.speedBytesPerSec,
                            statusMessage = status.message.ifBlank { "Backend downloading..." }
                        )
                    }
                    "PROCESSING" -> updateItem(item.id) {
                        it.copy(
                            status = QueueItemStatus.PROCESSING_FFMPEG,
                            speedBytesPerSec = 0L,
                            statusMessage = status.message.ifBlank { "FFmpeg merging video & audio..." }
                        )
                    }
                    "COMPLETED" -> {
                        completedFilename = status.filename.ifBlank { "video.mp4" }
                        ready = true
                        break
                    }
                    "CANCELLED" -> {
                        updateItem(item.id) { it.copy(status = QueueItemStatus.CANCELLED, statusMessage = "Cancelled on backend") }
                        return
                    }
                    "FAILED" -> {
                        updateItem(item.id) {
                            it.copy(status = QueueItemStatus.FAILED, statusMessage = "Backend extraction failed", errorMessage = status.error ?: "yt-dlp failed")
                        }
                        return
                    }
                }
            }
            if (!ready) {
                updateItem(item.id) {
                    it.copy(status = QueueItemStatus.FAILED, statusMessage = "Backend job timed out", errorMessage = "Timed out waiting for FFmpeg output.")
                }
                return
            }

            updateItem(item.id) {
                it.copy(status = QueueItemStatus.DOWNLOADING, statusMessage = "Transferring verified MP4 to device...")
            }
            val localFile: File = backendClient.fetchBackendJobFile(
                jobId = jobId,
                targetDir = linkDownloader.getDownloadsDirectory(),
                desiredFilename = completedFilename
            ) { dl, total, spd ->
                updateItem(item.id) {
                    it.copy(
                        bytesDownloaded = dl,
                        totalBytes = total,
                        speedBytesPerSec = spd,
                        statusMessage = "Saving to App Local Storage..."
                    )
                }
            }.getOrElse { err ->
                updateItem(item.id) {
                    it.copy(status = QueueItemStatus.FAILED, statusMessage = "Transfer failed", errorMessage = err.localizedMessage)
                }
                return
            }

            updateItem(item.id) { it.copy(status = QueueItemStatus.VERIFYING, speedBytesPerSec = 0L, statusMessage = "Inspecting media & thumbnail...") }
            val inspected = MediaInspector.inspectFile(appContext, localFile, Uri.fromFile(localFile).toString(), "video/mp4", localFile.name)
            if (inspected.durationMs <= 0L && inspected.width <= 0L && inspected.height <= 0L) {
                localFile.delete()
                updateItem(item.id) {
                    it.copy(status = QueueItemStatus.FAILED, errorMessage = "File verification failed: unreadable video stream.")
                }
                return
            }
            finalizeVerifiedOutcome(item, inspected, inspected.mimeType, item.url, "App Local Storage · ${localFile.name}")
        } catch (e: CancellationException) {
            scope.launch { backendClient.cancelBackendJob(jobId) }
            updateItem(item.id) { it.copy(status = QueueItemStatus.CANCELLED, speedBytesPerSec = 0L, statusMessage = "Cancelled · Tap Retry to re-run") }
        }
    }

    private suspend fun finalizeVerifiedOutcome(
        item: BulkQueueItem,
        inspected: InspectedVideo,
        mime: String,
        sourceUrl: String,
        savedLocation: String
    ) {
        val dupHash = getExistingVideos().firstOrNull { it.sha256Hash.isNotBlank() && it.sha256Hash == inspected.sha256Hash }?.title
        val record = VideoRecord(
            title = item.title.ifBlank { inspected.title }.take(180),
            filename = inspected.filename,
            localUri = inspected.localUri,
            thumbnailBase64 = inspected.thumbnailBase64,
            durationMs = inspected.durationMs,
            width = inspected.width,
            height = inspected.height,
            aspectRatio = inspected.aspectRatio.name,
            mimeType = mime,
            fileSizeBytes = inspected.fileSizeBytes,
            sha256Hash = inspected.sha256Hash,
            category = "Imported",
            tags = listOf("bulk-import"),
            rightsConfirmed = true,
            processingStatus = "READY",
            publishingStatus = "UNPUBLISHED",
            trimStartMs = 0L,
            trimEndMs = inspected.durationMs,
            exportPreset = ExportQualityPreset.BALANCED_720P.name,
            sourceUrl = sourceUrl,
            notes = "Verified via ${item.sourceLabel} · $savedLocation"
        )
        onVerifiedVideoReady(record, savedLocation).onSuccess { saved ->
            updateItem(item.id) {
                it.copy(
                    status = QueueItemStatus.COMPLETED,
                    bytesDownloaded = saved.fileSizeBytes,
                    totalBytes = saved.fileSizeBytes,
                    speedBytesPerSec = 0L,
                    etaSeconds = 0L,
                    verifiedVideoId = saved.id,
                    duplicateOfTitle = dupHash,
                    statusMessage = if (dupHash != null) "Added (duplicate content matches '$dupHash')" else "Verified & added to Video Library"
                )
            }
        }.onFailure { err ->
            updateItem(item.id) {
                it.copy(status = QueueItemStatus.FAILED, statusMessage = "Metadata save failed", errorMessage = err.localizedMessage)
            }
        }
    }

    fun pauseQueueItem(itemId: String) {
        itemJobs[itemId]?.cancel()
        linkDownloader.cancelActiveTransferIfMatching()
        backendClient.cancelActiveTransfer()
        updateItem(itemId) {
            it.copy(status = QueueItemStatus.PAUSED, speedBytesPerSec = 0L, statusMessage = "Paused · Partial data kept for resume")
        }
        persistQueueSnapshot()
    }

    fun cancelQueueItem(itemId: String) {
        val item = _bulkQueue.value.firstOrNull { it.id == itemId } ?: return
        itemJobs[itemId]?.cancel()
        linkDownloader.cancelActiveTransferIfMatching()
        backendClient.cancelActiveTransfer()
        item.backendJobId?.let { jid -> scope.launch { backendClient.cancelBackendJob(jid) } }
        updateItem(itemId) {
            it.copy(status = QueueItemStatus.CANCELLED, speedBytesPerSec = 0L, statusMessage = "Cancelled")
        }
        persistQueueSnapshot()
    }

    fun retryQueueItem(itemId: String) {
        val item = _bulkQueue.value.firstOrNull { it.id == itemId } ?: return
        val backendReady = !_backendUrlDisplay.value.isNullOrBlank()
        if (item.classification == SourceClassification.BACKEND_YTDLP && !backendReady) {
            onNotify("Configure the companion extraction backend URL in Integrations first.")
            return
        }
        updateItem(itemId) {
            it.copy(status = QueueItemStatus.QUEUED, errorMessage = null, speedBytesPerSec = 0L, statusMessage = "Re-queued for retry/resume...")
        }
        persistQueueSnapshot()
        startQueueProcessing()
    }

    fun removeQueueItem(itemId: String) {
        itemJobs[itemId]?.cancel()
        _bulkQueue.update { list -> list.filterNot { it.id == itemId } }
        persistQueueSnapshot()
    }

    fun clearCompletedQueueItems() {
        _bulkQueue.update { list ->
            list.filterNot { it.status == QueueItemStatus.COMPLETED || it.status == QueueItemStatus.SKIPPED_DUPLICATE }
        }
        persistQueueSnapshot()
    }

    private fun updateItem(id: String, transform: (BulkQueueItem) -> BulkQueueItem) {
        _bulkQueue.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    // -----------------------------------------------------------------------
    // Viral Discovery
    // -----------------------------------------------------------------------

    fun updateDiscoveryFilter(transform: (DiscoveryFilter) -> DiscoveryFilter) {
        _discoveryFilter.update(transform)
    }

    fun runViralDiscovery(overrideFilter: DiscoveryFilter? = null) {
        val f = overrideFilter ?: _discoveryFilter.value
        _discoveryFilter.value = f
        if (f.query.isNotBlank()) recordSearchHistory(f.query)
        else if (f.niche != "All") recordSearchHistory("${f.niche}")

        if (f.demoMode) {
            val demoItems = DemoDataCatalog.sampleResults(f)
            _discoveryResults.value = demoItems
            _discoverySource.value = "DEMO DATA (Sample Explore Mode)"
            _discoveryError.value = null
            _discoveryPlatformErrors.value = emptyMap()
            _discoveryLoading.value = false
            onNotify("Showing ${demoItems.size} clearly labeled DEMO DATA item(s).")
            return
        }

        scope.launch {
            _discoveryLoading.value = true
            _discoveryError.value = null
            _discoveryPlatformErrors.value = emptyMap()

            val targets = f.selectedPlatforms.ifEmpty { setOf(f.platform) }
            if (targets.size > 1) {
                val multi = backendClient.discoverMultiPlatform(f)
                _discoveryResults.value = multi.items
                _discoveryPlatformErrors.value = multi.platformErrors
                _discoverySource.value = if (multi.sourcesSucceeded.isNotEmpty()) {
                    multi.sourcesSucceeded.joinToString(" + ")
                } else null
                if (multi.items.isEmpty() && multi.platformErrors.isNotEmpty()) {
                    _discoveryError.value = multi.platformErrors.entries.joinToString("\n") { (p, e) -> "${p.label}: $e" }
                } else if (multi.items.isNotEmpty()) {
                    onNotify("Loaded ${multi.items.size} live item(s) across ${multi.sourcesSucceeded.size} platform(s).")
                } else {
                    onNotify("No live results returned for this query.")
                }
            } else {
                val singleFilter = f.copy(platform = targets.first())
                backendClient.discoverViralVideos(singleFilter)
                    .onSuccess { (source, items) ->
                        _discoverySource.value = source
                        _discoveryResults.value = items
                        if (items.isEmpty()) onNotify("No results returned from $source for this query.")
                        else onNotify("Loaded ${items.size} live item(s) from $source.")
                    }
                    .onFailure { err ->
                        _discoveryResults.value = emptyList()
                        _discoverySource.value = null
                        val msg = err.localizedMessage ?: "Discovery failed."
                        _discoveryError.value = msg
                        _discoveryPlatformErrors.value = mapOf(singleFilter.platform to msg)
                    }
            }
            _discoveryLoading.value = false
        }
    }

    fun searchAllConnectedPlatforms() {
        val connected = _integrations.value
            .filter { it.isReadyForDiscovery }
            .mapNotNull { it.id.discoveryPlatform }
            .toSet()
        if (connected.isEmpty()) {
            onNotify("No discovery platforms connected yet. Try Reddit/Google Trends or open Integrations.")
            return
        }
        val next = _discoveryFilter.value.copy(selectedPlatforms = connected, demoMode = false)
        _discoveryFilter.value = next
        runViralDiscovery(next)
    }

    fun saveDiscoverySearch(label: String? = null) {
        val f = _discoveryFilter.value
        val title = label?.trim()?.ifBlank { null }
            ?: if (f.query.isNotBlank()) "Search: ${f.query}" else "Trending (${f.country}/${f.language})"
        val notes = "[SAVED_SEARCH] mode=${f.mode.name} | country=${f.country} | lang=${f.language} | minViews=${f.minViews} | sort=${f.sortBy.name} | query=${f.query}"
        onSaveResearchItem("TREND", title, notes, listOf("YOUTUBE"))
    }

    fun saveCollectionToResearch(collectionName: String, videos: List<DiscoveredVideo>) {
        if (videos.isEmpty()) {
            onNotify("Select at least one video to save to a collection.")
            return
        }
        val notes = "[COLLECTION] ${videos.size} video(s):\n" +
            videos.take(15).joinToString("\n") { "• ${it.title} (${BulkUrlParser.formatCompactCount(it.viewCount)} views) — ${it.sourceUrl}" }
        onSaveResearchItem("TOPIC", collectionName.ifBlank { "Saved Collection" }, notes, listOf("YOUTUBE"))
    }

    // -----------------------------------------------------------------------
    // Gemini AI Research Assistant & Batch Metadata
    // -----------------------------------------------------------------------

    fun analyzeDiscoveredVideos(videos: List<DiscoveredVideo>) {
        val target = if (videos.isNotEmpty()) videos else _discoveryResults.value
        if (target.isEmpty()) {
            onNotify("Fetch real videos in Viral Discovery first.")
            return
        }
        scope.launch {
            _analysisRunning.value = true
            aiRepo.analyzeDiscoveredVideos(target)
                .onSuccess { res ->
                    _viralAnalysis.value = res
                    onNotify("Gemini analyzed ${res.analyzedCount} real video(s).")
                }
                .onFailure { err ->
                    onNotify(err.localizedMessage ?: "Gemini viral analysis failed.")
                }
            _analysisRunning.value = false
        }
    }

    fun askResearchAssistant(question: String, selectedVideos: List<DiscoveredVideo> = emptyList()) {
        val cleanQ = question.trim()
        if (cleanQ.isBlank()) return
        val contextVideos = if (selectedVideos.isNotEmpty()) selectedVideos else _discoveryResults.value
        val filter = _discoveryFilter.value
        val userMsg = AiResearchMessage(UUID.randomUUID().toString(), true, cleanQ, contextVideos.size)
        val assistantId = UUID.randomUUID().toString()
        _aiMessages.update { it + userMsg + AiResearchMessage(assistantId, false, "", contextVideos.size) }

        scope.launch {
            _aiChatRunning.value = true
            aiRepo.askResearchAssistant(
                question = cleanQ,
                country = filter.country,
                language = filter.language,
                discoveredVideos = contextVideos,
                libraryVideos = getExistingVideos()
            ) { partial ->
                _aiMessages.update { list ->
                    list.map { if (it.id == assistantId) it.copy(text = partial) else it }
                }
            }.onSuccess { full ->
                _aiMessages.update { list ->
                    list.map { if (it.id == assistantId) it.copy(text = full) else it }
                }
            }.onFailure { err ->
                _aiMessages.update { list ->
                    list.map {
                        if (it.id == assistantId) it.copy(text = "Error: ${err.localizedMessage ?: "Gemini request failed."}")
                        else it
                    }
                }
            }
            _aiChatRunning.value = false
        }
    }

    fun generateBatchMetadata(videos: List<VideoRecord>, platform: Platform, tone: String) {
        if (videos.isEmpty()) {
            onNotify("Select one or more videos for batch AI metadata.")
            return
        }
        scope.launch {
            _batchAiProgress.value = 0 to videos.size
            onUpdateAiStatus(AiOperationState(running = true))
            var succeeded = 0
            for ((index, video) in videos.withIndex()) {
                _batchAiProgress.value = (index + 1) to videos.size
                aiRepo.optimizeForPlatform(video, platform, tone) { chars ->
                    onUpdateAiStatus(AiOperationState(running = true, streamedChars = chars))
                }.onSuccess { gen ->
                    val pkg = MetadataPackage(
                        id = "${video.id}_${platform.name.lowercase()}",
                        videoId = video.id,
                        platform = platform.name,
                        title = gen.title,
                        alternateTitles = gen.alternateTitles,
                        description = gen.description,
                        hashtags = gen.hashtags,
                        shortCaption = gen.shortCaption,
                        longCaption = gen.longCaption,
                        tone = tone,
                        subjectSummary = gen.subjectSummary,
                        targetAudience = gen.targetAudience,
                        recommendedCategory = gen.recommendedCategory,
                        improvements = gen.improvements,
                        qualityScore = gen.qualityScore.toLong(),
                        titleScore = gen.titleScore.toLong(),
                        descriptionScore = gen.descriptionScore.toLong(),
                        keywordScore = gen.keywordScore.toLong(),
                        audienceScore = gen.audienceScore.toLong(),
                        completenessScore = gen.completenessScore.toLong(),
                        scoreRationale = gen.scoreRationale,
                        sourceType = "GEMINI_AI_LOGIC",
                        approved = false
                    )
                    onSaveMetadataPackage(pkg)
                    succeeded++
                }
            }
            _batchAiProgress.value = null
            onUpdateAiStatus(
                AiOperationState(
                    lastSuccessMessage = "Generated ${platform.label} metadata for $succeeded of ${videos.size} video(s)."
                )
            )
            onNotify("Batch metadata ready: $succeeded / ${videos.size} video(s) optimized.")
        }
    }

    fun cleanup() {
        queueJob?.cancel()
        itemJobs.values.forEach { it.cancel() }
        backendClient.cancelActiveTransfer()
    }
}

private fun VideoLinkDownloader.cancelActiveTransferIfMatching() {
    cancelActiveDownload()
}
