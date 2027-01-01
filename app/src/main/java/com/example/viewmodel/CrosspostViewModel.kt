package com.example.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

sealed interface StreamUiState<out T> {
    data object Loading : StreamUiState<Nothing>
    data class Success<T>(val data: T) : StreamUiState<T>
    data class Error(val message: String) : StreamUiState<Nothing>
}

data class AiOperationState(
    val running: Boolean = false,
    val streamedChars: Int = 0,
    val streamText: String = "",
    val lastError: String? = null,
    val lastSuccessMessage: String? = null
)

class CrosspostViewModel(
    private val appContext: Context,
    val currentUserId: String,
    private val firestore: FirestoreRepository?,
    val tokenVault: SecureTokenVault,
    private val aiRepo: GeminiAiRepository,
    private val socialApis: SocialPlatformApis,
    val publishingEngine: PublishingEngine?,
    val isGuestMode: Boolean = false
) : ViewModel() {

    private val guestProfile = MutableStateFlow(
        UserProfile(
            id = "guest",
            userId = "guest_local",
            displayName = "Guest Preview",
            email = "Local session · Not synced to cloud"
        )
    )
    private val guestVideos = MutableStateFlow<List<VideoRecord>>(emptyList())
    private val guestMetadata = MutableStateFlow<List<MetadataPackage>>(emptyList())
    private val guestBatches = MutableStateFlow<List<PublishBatch>>(emptyList())
    private val guestJobs = MutableStateFlow<List<PublishingJob>>(emptyList())
    private val guestConnections = MutableStateFlow(
        ServiceType.entries.map { service ->
            PlatformConnection(
                id = service.name.lowercase(),
                userId = "guest_local",
                platform = service.name,
                status = if (service == ServiceType.GEMINI) ConnectionStatus.CONFIGURED_NOT_TESTED.name else ConnectionStatus.DISCONNECTED.name,
                accountName = if (service == ServiceType.GEMINI) "Firebase AI Logic (App Check)" else "",
                clientConfigured = service == ServiceType.GEMINI
            )
        }
    )
    private val guestAnalytics = MutableStateFlow<List<AnalyticsSnapshot>>(emptyList())
    private val guestResearch = MutableStateFlow<List<ResearchItem>>(emptyList())
    private val guestProposals = MutableStateFlow<List<ImprovementProposal>>(emptyList())
    private val guestLogs = MutableStateFlow(
        listOf(
            ActivityLog(
                id = "guest_log_1",
                userId = "guest_local",
                action = "GUEST_PREVIEW_STARTED",
                category = "SESSION",
                detail = "Exploring Crosspost Warrior locally. Sign in with Google anytime to sync to Cloud Firestore.",
                severity = "INFO"
            )
        )
    )

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    private val _aiState = MutableStateFlow(AiOperationState())
    val aiState: StateFlow<AiOperationState> = _aiState.asStateFlow()

    private val _selectedVideoForEditor = MutableStateFlow<String?>(null)
    val selectedVideoForEditor: StateFlow<String?> = _selectedVideoForEditor.asStateFlow()

    private val _selectedVideoForAi = MutableStateFlow<String?>(null)
    val selectedVideoForAi: StateFlow<String?> = _selectedVideoForAi.asStateFlow()

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _busyService = MutableStateFlow<ServiceType?>(null)
    val busyService: StateFlow<ServiceType?> = _busyService.asStateFlow()

    private val _busyBatchId = MutableStateFlow<String?>(null)
    val busyBatchId: StateFlow<String?> = _busyBatchId.asStateFlow()

    val linkDownloader = VideoLinkDownloader(appContext)
    private val _linkDownloadState = MutableStateFlow(LinkDownloadState())
    val linkDownloadState: StateFlow<LinkDownloadState> = _linkDownloadState.asStateFlow()
    private var linkDownloadJob: Job? = null
    private var authorizedFolderTreeUri: Uri? = null
    private var lastDownloadRequest: PendingLinkDownload? = null

    private data class PendingLinkDownload(
        val rawUrl: String,
        val customTitle: String,
        val category: String,
        val rightsConfirmed: Boolean
    )

    val backendClient = BackendExtractorClient(appContext, tokenVault)
    val integrationsManager = IntegrationsManager(appContext, tokenVault, socialApis, aiRepo)

    val v2: V2WorkspaceController by lazy {
        V2WorkspaceController(
            appContext = appContext,
            scope = viewModelScope,
            tokenVault = tokenVault,
            aiRepo = aiRepo,
            linkDownloader = linkDownloader,
            backendClient = backendClient,
            integrationsManager = integrationsManager,
            getExistingVideos = { (videosState.value as? StreamUiState.Success)?.data.orEmpty() },
            getMaxDownloadBytes = { computeMaxDownloadSizeBytes() },
            onVerifiedVideoReady = { record, savedLocation ->
                persistVerifiedLibraryVideo(record, savedLocation)
            },
            onSaveMetadataPackage = { pkg ->
                val fs = firestore
                if (isGuestMode || fs == null) upsertGuestMetadata(pkg)
                else fs.saveMetadataPackage(pkg)
            },
            onSaveResearchItem = { type, title, notes, platforms ->
                addResearchItem(type, title, notes, platforms)
            },
            onUpdateAiStatus = { st -> _aiState.value = st },
            onNotify = { msg -> emitNotice(msg) }
        )
    }

    private fun <T> Flow<List<T>>.toStateFlow(): StateFlow<StreamUiState<List<T>>> =
        this.map<List<T>, StreamUiState<List<T>>> { StreamUiState.Success(it) }
            .catch { error ->
                val fsErr = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsErr == null && error is CancellationException) throw error
                val root = fsErr ?: error
                emit(StreamUiState.Error(root.localizedMessage ?: "Failed to load cloud data."))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), StreamUiState.Loading)

    private fun <T> guestFlow(flow: StateFlow<List<T>>): StateFlow<StreamUiState<List<T>>> =
        flow.map<List<T>, StreamUiState<List<T>>> { StreamUiState.Success(it) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, StreamUiState.Success(flow.value))

    val profileState: StateFlow<UserProfile?> = firestore?.observeProfile()
        ?.catch { error ->
            val fsErr = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
        }
        ?.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)
        ?: guestProfile.asStateFlow()

    val videosState: StateFlow<StreamUiState<List<VideoRecord>>> = firestore?.observeVideos()?.toStateFlow() ?: guestFlow(guestVideos)
    val metadataState: StateFlow<StreamUiState<List<MetadataPackage>>> = firestore?.observeMetadataPackages()?.toStateFlow() ?: guestFlow(guestMetadata)
    val batchesState: StateFlow<StreamUiState<List<PublishBatch>>> = firestore?.observeBatches()?.toStateFlow() ?: guestFlow(guestBatches)
    val jobsState: StateFlow<StreamUiState<List<PublishingJob>>> = firestore?.observeJobs()?.toStateFlow() ?: guestFlow(guestJobs)
    val connectionsState: StateFlow<StreamUiState<List<PlatformConnection>>> = firestore?.observeConnections()?.toStateFlow() ?: guestFlow(guestConnections)
    val analyticsState: StateFlow<StreamUiState<List<AnalyticsSnapshot>>> = firestore?.observeAnalytics()?.toStateFlow() ?: guestFlow(guestAnalytics)
    val researchState: StateFlow<StreamUiState<List<ResearchItem>>> = firestore?.observeResearch()?.toStateFlow() ?: guestFlow(guestResearch)
    val proposalsState: StateFlow<StreamUiState<List<ImprovementProposal>>> = firestore?.observeProposals()?.toStateFlow() ?: guestFlow(guestProposals)
    val logsState: StateFlow<StreamUiState<List<ActivityLog>>> = firestore?.observeLogs()?.toStateFlow() ?: guestFlow(guestLogs)

    init {
        if (!isGuestMode && firestore != null) {
            viewModelScope.launch {
                firestore.ensureUserProfileInitialized()
                    .onFailure { err ->
                        emitNotice("Cloud profile sync failed: ${err.localizedMessage ?: "check Firestore rules/network."}")
                    }
            }
        }
    }

    private fun appendGuestLog(action: String, category: String, detail: String, severity: String = "INFO") {
        val entry = ActivityLog(
            id = "guest_log_${System.currentTimeMillis()}",
            userId = currentUserId,
            action = action,
            category = category,
            detail = detail,
            severity = severity,
            createdAt = Timestamp.now()
        )
        guestLogs.update { listOf(entry) + it.take(49) }
    }

    private fun updateGuestConnection(
        service: ServiceType,
        status: ConnectionStatus,
        accountName: String? = null,
        accountId: String? = null,
        grantedScopes: List<String>? = null,
        directPostAvailable: Boolean? = null,
        clientConfigured: Boolean? = null,
        lastError: String? = null,
        markVerified: Boolean = false
    ) {
        val now = Timestamp.now()
        guestConnections.update { list ->
            list.map { conn ->
                if (conn.platform == service.name) {
                    conn.copy(
                        status = status.name,
                        accountName = accountName ?: conn.accountName,
                        accountId = accountId ?: conn.accountId,
                        grantedScopes = grantedScopes ?: conn.grantedScopes,
                        directPostAvailable = directPostAvailable ?: conn.directPostAvailable,
                        clientConfigured = clientConfigured ?: conn.clientConfigured,
                        lastError = lastError,
                        lastVerifiedAt = if (markVerified) now else conn.lastVerifiedAt,
                        updatedAt = now
                    )
                } else conn
            }
        }
    }

    private fun upsertGuestMetadata(pkg: MetadataPackage) {
        val now = Timestamp.now()
        val stamped = pkg.copy(
            userId = currentUserId,
            createdAt = pkg.createdAt ?: now,
            updatedAt = now
        )
        guestMetadata.update { list ->
            val exists = list.any { it.id == stamped.id }
            if (exists) list.map { if (it.id == stamped.id) stamped else it }
            else listOf(stamped) + list
        }
    }

    fun emitNotice(message: String) {
        _toastMessage.tryEmit(message)
    }

    fun selectVideoForEditor(videoId: String?) {
        _selectedVideoForEditor.value = videoId
    }

    fun selectVideoForAi(videoId: String?) {
        _selectedVideoForAi.value = videoId
    }

    fun importVideoFromUri(uri: Uri, rightsConfirmed: Boolean, category: String = "General", sourceUrl: String? = null) {
        if (!rightsConfirmed) {
            emitNotice("Confirm you own or have permission to distribute this video.")
            return
        }
        viewModelScope.launch {
            _isImporting.value = true
            try {
                try {
                    appContext.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) { /* Photo Picker URIs may be transient */ }

                val inspected = MediaInspector.inspectUri(appContext, uri)
                val record = VideoRecord(
                    title = inspected.title,
                    filename = inspected.filename,
                    localUri = inspected.localUri,
                    thumbnailBase64 = inspected.thumbnailBase64,
                    durationMs = inspected.durationMs,
                    width = inspected.width,
                    height = inspected.height,
                    aspectRatio = inspected.aspectRatio.name,
                    mimeType = inspected.mimeType,
                    fileSizeBytes = inspected.fileSizeBytes,
                    sha256Hash = inspected.sha256Hash,
                    category = category,
                    tags = emptyList(),
                    rightsConfirmed = true,
                    processingStatus = "READY",
                    publishingStatus = "UNPUBLISHED",
                    trimStartMs = 0L,
                    trimEndMs = inspected.durationMs,
                    exportPreset = ExportQualityPreset.BALANCED_720P.name,
                    sourceUrl = sourceUrl
                )
                val fs = firestore
                if (isGuestMode || fs == null) {
                    val now = Timestamp.now()
                    val newId = "guest_vid_${System.currentTimeMillis()}"
                    val saved = record.copy(id = newId, userId = currentUserId, createdAt = now, updatedAt = now)
                    guestVideos.update { listOf(saved) + it }
                    _selectedVideoForEditor.value = newId
                    _selectedVideoForAi.value = newId
                    appendGuestLog("VIDEO_IMPORTED", "LIBRARY", "Imported '${saved.title}' (${formatFileSize(saved.fileSizeBytes)}) locally", "SUCCESS")
                    emitNotice("Imported '${saved.title}' in Guest Preview (local only).")
                } else {
                    fs.addVideo(record).onSuccess { newId ->
                        _selectedVideoForEditor.value = newId
                        _selectedVideoForAi.value = newId
                        fs.logActivity("VIDEO_IMPORTED", "LIBRARY", "Imported '${record.title}' (${formatFileSize(record.fileSizeBytes)})", "SUCCESS")
                        emitNotice("Imported '${record.title}' cleanly.")
                    }.onFailure { err ->
                        emitNotice(err.localizedMessage ?: "Failed to save video metadata.")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitNotice("Import failed: ${e.localizedMessage ?: "Unknown error"}")
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun importVideoFromUrl(rawUrl: String, title: String, category: String, rightsConfirmed: Boolean) {
        if (!rightsConfirmed) {
            emitNotice("Confirm distribution rights before importing a URL.")
            return
        }
        viewModelScope.launch {
            _isImporting.value = true
            try {
                val validation = withContext(Dispatchers.IO) { SafeUrlValidator.validateWithDns(rawUrl) }
                if (!validation.valid) {
                    emitNotice(validation.error ?: "URL blocked by security policy.")
                    return@launch
                }
                val safeUrl = validation.sanitizedUrl!!
                val filename = safeUrl.substringAfterLast('/').substringBefore('?').ifBlank { "remote_video.mp4" }
                val hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(safeUrl.toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }

                val record = VideoRecord(
                    title = title.trim().ifBlank { filename.substringBeforeLast('.') }.take(180),
                    filename = filename.take(250),
                    localUri = safeUrl,
                    durationMs = 0L,
                    width = 0L,
                    height = 0L,
                    aspectRatio = AspectRatioPreset.LANDSCAPE.name,
                    mimeType = "video/mp4",
                    fileSizeBytes = 0L,
                    sha256Hash = hash,
                    category = category.ifBlank { "General" },
                    rightsConfirmed = true,
                    processingStatus = "IMPORTED",
                    publishingStatus = "UNPUBLISHED",
                    sourceUrl = safeUrl
                )
                val fs = firestore
                if (isGuestMode || fs == null) {
                    val now = Timestamp.now()
                    val newId = "guest_vid_${System.currentTimeMillis()}"
                    val saved = record.copy(id = newId, userId = currentUserId, createdAt = now, updatedAt = now)
                    guestVideos.update { listOf(saved) + it }
                    _selectedVideoForEditor.value = newId
                    _selectedVideoForAi.value = newId
                    appendGuestLog("URL_VIDEO_ADDED", "LIBRARY", "Validated & added HTTPS URL '${saved.title}' locally.", "SUCCESS")
                    emitNotice("HTTPS video reference added in Guest Preview (local only).")
                } else {
                    fs.addVideo(record).onSuccess {
                        fs.logActivity("URL_VIDEO_ADDED", "LIBRARY", "Validated & added HTTPS URL '${record.title}'.", "SUCCESS")
                        emitNotice("HTTPS video reference added safely.")
                    }.onFailure { err ->
                        emitNotice(err.localizedMessage ?: "Failed to save URL video.")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun renameOrUpdateVideo(videoId: String, title: String, category: String, tagsCsv: String, notes: String) {
        viewModelScope.launch {
            val tags = tagsCsv.split(',').map { it.trim() }.filter { it.isNotBlank() }.take(30)
            val cleanTitle = title.trim().take(200)
            val cleanCategory = category.trim().ifBlank { "General" }.take(80)
            val cleanNotes = notes.trim().take(2000)
            val fs = firestore
            if (isGuestMode || fs == null) {
                val now = Timestamp.now()
                guestVideos.update { list ->
                    list.map {
                        if (it.id == videoId) it.copy(
                            title = cleanTitle,
                            category = cleanCategory,
                            tags = tags,
                            notes = cleanNotes,
                            updatedAt = now
                        ) else it
                    }
                }
                emitNotice("Video details updated (local only).")
            } else {
                fs.updateVideo(
                    videoId,
                    mapOf(
                        "title" to cleanTitle,
                        "category" to cleanCategory,
                        "tags" to tags,
                        "notes" to cleanNotes
                    )
                ).onSuccess {
                    emitNotice("Video details updated.")
                }.onFailure { err ->
                    emitNotice(err.localizedMessage ?: "Update failed.")
                }
            }
        }
    }

    fun deleteVideo(videoId: String, title: String) {
        viewModelScope.launch {
            val fs = firestore
            if (isGuestMode || fs == null) {
                guestVideos.update { list -> list.filterNot { it.id == videoId } }
                if (_selectedVideoForEditor.value == videoId) _selectedVideoForEditor.value = null
                if (_selectedVideoForAi.value == videoId) _selectedVideoForAi.value = null
                appendGuestLog("VIDEO_DELETED", "LIBRARY", "Removed '$title' from local library.", "WARNING")
                emitNotice("Removed '$title'.")
            } else {
                fs.deleteVideo(videoId).onSuccess {
                    fs.logActivity("VIDEO_DELETED", "LIBRARY", "Removed '$title' from library.", "WARNING")
                    emitNotice("Removed '$title'.")
                }.onFailure { err ->
                    emitNotice(err.localizedMessage ?: "Failed to delete video.")
                }
            }
        }
    }

    fun saveVideoPrep(
        video: VideoRecord,
        aspectPreset: AspectRatioPreset,
        qualityPreset: ExportQualityPreset,
        trimStartMs: Long,
        trimEndMs: Long,
        captureThumbnailAtMs: Long?
    ) {
        viewModelScope.launch {
            val thumb = if (captureThumbnailAtMs != null &&
                (video.localUri.startsWith("content://") || video.localUri.startsWith("file://"))
            ) {
                MediaInspector.extractFrameThumbnailBase64(appContext, video.localUri, captureThumbnailAtMs * 1000L)
            } else null

            val safeStart = trimStartMs.coerceAtLeast(0L)
            val safeEnd = trimEndMs.coerceAtLeast(safeStart)
            val fs = firestore
            if (isGuestMode || fs == null) {
                val now = Timestamp.now()
                guestVideos.update { list ->
                    list.map {
                        if (it.id == video.id) it.copy(
                            aspectRatio = aspectPreset.name,
                            exportPreset = qualityPreset.name,
                            trimStartMs = safeStart,
                            trimEndMs = safeEnd,
                            processingStatus = "READY",
                            thumbnailBase64 = thumb ?: it.thumbnailBase64,
                            updatedAt = now
                        ) else it
                    }
                }
                appendGuestLog("VIDEO_PREPARED", "EDITOR", "Saved ${aspectPreset.ratioText} / ${qualityPreset.label} preset for '${video.title}'.", "SUCCESS")
                emitNotice("Prepared settings saved (local only).")
            } else {
                val updates = mutableMapOf<String, Any?>(
                    "aspectRatio" to aspectPreset.name,
                    "exportPreset" to qualityPreset.name,
                    "trimStartMs" to safeStart,
                    "trimEndMs" to safeEnd,
                    "processingStatus" to "READY"
                )
                if (thumb != null) updates["thumbnailBase64"] = thumb

                fs.updateVideo(video.id, updates).onSuccess {
                    fs.logActivity("VIDEO_PREPARED", "EDITOR", "Saved ${aspectPreset.ratioText} / ${qualityPreset.label} preset for '${video.title}'.", "SUCCESS")
                    emitNotice("Prepared settings verified & saved.")
                }.onFailure { err ->
                    emitNotice(err.localizedMessage ?: "Failed to save editor changes.")
                }
            }
        }
    }

    fun generateAiMetadata(video: VideoRecord, platform: Platform, tone: String) {
        viewModelScope.launch {
            _aiState.value = AiOperationState(running = true)
            val result = aiRepo.optimizeForPlatform(video, platform, tone) { chars ->
                _aiState.update { it.copy(streamedChars = chars) }
            }
            val fs = firestore
            result.onSuccess { gen ->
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
                if (isGuestMode || fs == null) {
                    upsertGuestMetadata(pkg)
                    updateGuestConnection(
                        service = ServiceType.GEMINI,
                        status = ConnectionStatus.CONNECTED,
                        accountName = "Firebase AI Logic (App Check)",
                        clientConfigured = true,
                        markVerified = true
                    )
                    appendGuestLog("AI_OPTIMIZED", "AI_STUDIO", "Generated ${platform.label} metadata for '${video.title}' (Score ${gen.qualityScore}/100).", "SUCCESS")
                } else {
                    val saveRes = fs.saveMetadataPackage(pkg)
                    fs.updateConnection(
                        service = ServiceType.GEMINI,
                        status = ConnectionStatus.CONNECTED,
                        accountName = "Firebase AI Logic (App Check)",
                        clientConfigured = true,
                        markVerified = true
                    )
                    if (saveRes.isFailure) {
                        val saveErr = saveRes.exceptionOrNull()?.localizedMessage ?: "Cloud save failed."
                        _aiState.value = AiOperationState(lastError = "Generated metadata, but saving to Firestore failed: $saveErr")
                        return@onSuccess
                    }
                    fs.logActivity("AI_OPTIMIZED", "AI_STUDIO", "Generated ${platform.label} metadata for '${video.title}' (Score ${gen.qualityScore}/100).", "SUCCESS")
                }
                _aiState.value = AiOperationState(lastSuccessMessage = "${platform.label} metadata generated (Score ${gen.qualityScore}/100).")
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Gemini generation failed."
                if (isGuestMode || fs == null) {
                    updateGuestConnection(
                        service = ServiceType.GEMINI,
                        status = ConnectionStatus.ERROR,
                        accountName = "Firebase AI Logic (App Check)",
                        clientConfigured = true,
                        lastError = msg
                    )
                } else {
                    fs.updateConnection(
                        service = ServiceType.GEMINI,
                        status = ConnectionStatus.ERROR,
                        accountName = "Firebase AI Logic (App Check)",
                        clientConfigured = true,
                        lastError = msg
                    )
                }
                _aiState.value = AiOperationState(lastError = msg)
            }
        }
    }

    fun saveAndApproveMetadata(pkg: MetadataPackage, approved: Boolean) {
        viewModelScope.launch {
            val fs = firestore
            if (isGuestMode || fs == null) {
                upsertGuestMetadata(pkg.copy(approved = approved))
                emitNotice(if (approved) "Metadata approved (local only)." else "Metadata edits saved (local only).")
            } else {
                fs.saveMetadataPackage(pkg.copy(approved = approved))
                    .onSuccess {
                        emitNotice(if (approved) "Metadata approved for publishing." else "Metadata edits saved.")
                    }
                    .onFailure { emitNotice(it.localizedMessage ?: "Failed to save metadata.") }
            }
        }
    }

    fun createBatch(name: String, videos: List<VideoRecord>, platforms: List<Platform>, privacyStatus: String, scheduledEpochMs: Long?) {
        if (videos.isEmpty() || platforms.isEmpty()) {
            emitNotice("Select at least one video and one platform.")
            return
        }
        viewModelScope.launch {
            val fs = firestore
            if (isGuestMode || fs == null) {
                val now = Timestamp.now()
                val batchId = "guest_batch_${System.currentTimeMillis()}"
                val newJobs = mutableListOf<PublishingJob>()
                var jobIndex = 0
                for (video in videos) {
                    for (platform in platforms) {
                        jobIndex++
                        newJobs.add(
                            PublishingJob(
                                id = "${batchId}_job_$jobIndex",
                                userId = currentUserId,
                                batchId = batchId,
                                videoId = video.id,
                                videoTitle = video.title,
                                platform = platform.name,
                                idempotencyKey = "${batchId}_${video.id}_${platform.name}",
                                state = BatchState.READY_FOR_REVIEW.name,
                                totalBytes = video.fileSizeBytes,
                                privacyStatus = privacyStatus,
                                scheduledEpochMs = scheduledEpochMs,
                                createdAt = now,
                                updatedAt = now
                            )
                        )
                    }
                }
                val batch = PublishBatch(
                    id = batchId,
                    userId = currentUserId,
                    name = name.trim().ifBlank { "Untitled Batch" },
                    videoIds = videos.map { it.id },
                    platforms = platforms.map { it.name },
                    state = BatchState.READY_FOR_REVIEW.name,
                    approved = false,
                    totalJobs = newJobs.size.toLong(),
                    createdAt = now,
                    updatedAt = now
                )
                guestBatches.update { listOf(batch) + it }
                guestJobs.update { newJobs + it }
                appendGuestLog("BATCH_CREATED", "BATCH", "Created local batch '${batch.name}' (${videos.size} video(s) × ${platforms.size} platform(s)) awaiting review.", "INFO")
                emitNotice("Batch created in Ready for Review state (local only).")
            } else {
                fs.createBatchWithJobs(name, videos, platforms, privacyStatus, scheduledEpochMs)
                    .onSuccess {
                        fs.logActivity("BATCH_CREATED", "BATCH", "Created batch '$name' (${videos.size} video(s) × ${platforms.size} platform(s)) awaiting review.", "INFO")
                        emitNotice("Batch created in Ready for Review state.")
                    }
                    .onFailure { emitNotice(it.localizedMessage ?: "Failed to create batch.") }
            }
        }
    }

    fun approveBatch(batch: PublishBatch) {
        viewModelScope.launch {
            val fs = firestore
            if (isGuestMode || fs == null) {
                val now = Timestamp.now()
                guestBatches.update { list ->
                    list.map {
                        if (it.id == batch.id) it.copy(
                            approved = true,
                            approvedByUid = currentUserId,
                            approvedAt = now,
                            state = BatchState.APPROVED.name,
                            updatedAt = now
                        ) else it
                    }
                }
                appendGuestLog("BATCH_APPROVED", "BATCH", "Approved local batch '${batch.name}'. Sign in to upload live.", "SUCCESS")
                emitNotice("Batch approved locally. Sign in with Google to publish live.")
            } else {
                val uid = Firebase.auth.currentUser?.uid ?: return@launch
                fs.updateBatch(
                    batch.id,
                    mapOf(
                        "approved" to true,
                        "approvedByUid" to uid,
                        "approvedAt" to FieldValue.serverTimestamp(),
                        "state" to BatchState.APPROVED.name
                    )
                ).onSuccess {
                    fs.logActivity("BATCH_APPROVED", "BATCH", "Explicitly approved batch '${batch.name}' for publishing.", "SUCCESS")
                    emitNotice("Batch approved. Ready to start upload.")
                }.onFailure { emitNotice(it.localizedMessage ?: "Approval failed.") }
            }
        }
    }

    fun startOrRetryBatch(batch: PublishBatch, retryFailedOnly: Boolean) {
        val engine = publishingEngine
        if (isGuestMode || engine == null) {
            emitNotice("Guest Preview cannot upload to live social platforms. Sign in with Google and connect your APIs in Integrations.")
            return
        }
        val jobs = (jobsState.value as? StreamUiState.Success)?.data.orEmpty()
        val videos = (videosState.value as? StreamUiState.Success)?.data.orEmpty()
        val metas = (metadataState.value as? StreamUiState.Success)?.data.orEmpty()
        val conns = (connectionsState.value as? StreamUiState.Success)?.data.orEmpty()

        viewModelScope.launch {
            _busyBatchId.value = batch.id
            try {
                engine.executeBatch(batch, jobs, videos, metas, conns, retryFailedOnly)
                    .onSuccess { emitNotice(it) }
                    .onFailure { emitNotice(it.localizedMessage ?: "Batch execution blocked.") }
            } finally {
                _busyBatchId.value = null
            }
        }
    }

    fun saveOAuthClientConfig(service: ServiceType, clientId: String, redirectUri: String, optionalAccessToken: String?) {
        viewModelScope.launch {
            tokenVault.saveClientConfig(service, clientId, redirectUri)
            if (!optionalAccessToken.isNullOrBlank()) {
                tokenVault.saveTokens(service, optionalAccessToken)
            }
            val fs = firestore
            if (isGuestMode || fs == null) {
                updateGuestConnection(
                    service = service,
                    status = ConnectionStatus.CONFIGURED_NOT_TESTED,
                    accountName = "",
                    clientConfigured = clientId.isNotBlank()
                )
                appendGuestLog("API_CONFIG_SAVED", "INTEGRATIONS", "Updated encrypted local config for ${service.label}.", "INFO")
            } else {
                fs.updateConnection(
                    service = service,
                    status = ConnectionStatus.CONFIGURED_NOT_TESTED,
                    accountName = "",
                    clientConfigured = clientId.isNotBlank()
                )
                fs.logActivity("API_CONFIG_SAVED", "INTEGRATIONS", "Updated encrypted config for ${service.label}.", "INFO")
            }
            emitNotice("Saved encrypted ${service.label} config. Tap Test Connection to verify.")
        }
    }

    fun launchOAuthUrl(service: ServiceType, onOpenUrl: (String) -> Unit) {
        viewModelScope.launch {
            socialApis.buildAuthorizationUrl(service)
                .onSuccess { onOpenUrl(it) }
                .onFailure { emitNotice(it.localizedMessage ?: "OAuth setup incomplete.") }
        }
    }

    fun testConnection(service: ServiceType) {
        viewModelScope.launch {
            _busyService.value = service
            val fs = firestore
            try {
                if (service == ServiceType.GEMINI) {
                    aiRepo.testConnection().onSuccess {
                        if (isGuestMode || fs == null) {
                            updateGuestConnection(
                                service = ServiceType.GEMINI,
                                status = ConnectionStatus.CONNECTED,
                                accountName = "Firebase AI Logic (App Check)",
                                clientConfigured = true,
                                markVerified = true
                            )
                            appendGuestLog("CONNECTION_VERIFIED", "INTEGRATIONS", "Verified Gemini AI Logic via App Check.", "SUCCESS")
                        } else {
                            fs.updateConnection(
                                service = ServiceType.GEMINI,
                                status = ConnectionStatus.CONNECTED,
                                accountName = "Firebase AI Logic (App Check)",
                                clientConfigured = true,
                                markVerified = true
                            )
                        }
                        emitNotice("Gemini AI Logic verified successfully.")
                    }.onFailure { err ->
                        if (isGuestMode || fs == null) {
                            updateGuestConnection(
                                service = ServiceType.GEMINI,
                                status = ConnectionStatus.ERROR,
                                accountName = "Firebase AI Logic (App Check)",
                                clientConfigured = true,
                                lastError = err.localizedMessage
                            )
                        } else {
                            fs.updateConnection(
                                service = ServiceType.GEMINI,
                                status = ConnectionStatus.ERROR,
                                accountName = "Firebase AI Logic (App Check)",
                                clientConfigured = true,
                                lastError = err.localizedMessage
                            )
                        }
                        emitNotice("Gemini test failed: ${err.localizedMessage}")
                    }
                } else {
                    val verify = socialApis.verifyConnection(service)
                    if (isGuestMode || fs == null) {
                        updateGuestConnection(
                            service = service,
                            status = verify.status,
                            accountName = verify.accountName,
                            accountId = verify.accountId,
                            grantedScopes = verify.grantedScopes,
                            directPostAvailable = verify.directPostAvailable,
                            clientConfigured = tokenVault.getClientId(service) != null,
                            lastError = verify.error,
                            markVerified = verify.ok
                        )
                        if (verify.ok) {
                            appendGuestLog("CONNECTION_VERIFIED", "INTEGRATIONS", "Verified ${service.label} (${verify.accountName}).", "SUCCESS")
                            emitNotice("${service.label} verified as ${verify.accountName}.")
                        } else {
                            emitNotice(verify.error ?: "${service.label} verification failed.")
                        }
                    } else {
                        fs.updateConnection(
                            service = service,
                            status = verify.status,
                            accountName = verify.accountName,
                            accountId = verify.accountId,
                            grantedScopes = verify.grantedScopes,
                            directPostAvailable = verify.directPostAvailable,
                            clientConfigured = tokenVault.getClientId(service) != null,
                            lastError = verify.error,
                            markVerified = verify.ok
                        )
                        if (verify.ok) {
                            fs.logActivity("CONNECTION_VERIFIED", "INTEGRATIONS", "Verified ${service.label} (${verify.accountName}).", "SUCCESS")
                            emitNotice("${service.label} verified as ${verify.accountName}.")
                        } else {
                            emitNotice(verify.error ?: "${service.label} verification failed.")
                        }
                    }
                }
            } finally {
                _busyService.value = null
            }
        }
    }

    fun disconnectService(service: ServiceType) {
        viewModelScope.launch {
            tokenVault.clearPlatformSecrets(service)
            val fs = firestore
            if (isGuestMode || fs == null) {
                updateGuestConnection(
                    service = service,
                    status = ConnectionStatus.DISCONNECTED,
                    accountName = "",
                    grantedScopes = emptyList(),
                    directPostAvailable = false,
                    clientConfigured = tokenVault.getClientId(service) != null,
                    lastError = null
                )
                appendGuestLog("CONNECTION_REMOVED", "INTEGRATIONS", "Disconnected ${service.label} and cleared local tokens.", "INFO")
            } else {
                fs.updateConnection(
                    service = service,
                    status = ConnectionStatus.DISCONNECTED,
                    accountName = "",
                    grantedScopes = emptyList(),
                    directPostAvailable = false,
                    clientConfigured = tokenVault.getClientId(service) != null,
                    lastError = null
                )
                fs.logActivity("CONNECTION_REMOVED", "INTEGRATIONS", "Disconnected ${service.label} and cleared local tokens.", "INFO")
            }
            emitNotice("Disconnected ${service.label}.")
        }
    }

    fun addResearchItem(type: String, title: String, notes: String, platforms: List<String>) {
        if (title.isBlank()) {
            emitNotice("Enter a title for the research item.")
            return
        }
        viewModelScope.launch {
            val item = ResearchItem(
                itemType = type,
                title = title.trim(),
                notes = notes.trim(),
                platforms = platforms,
                saved = true
            )
            val fs = firestore
            if (isGuestMode || fs == null) {
                val now = Timestamp.now()
                val saved = item.copy(
                    id = "guest_res_${System.currentTimeMillis()}",
                    userId = currentUserId,
                    createdAt = now,
                    updatedAt = now
                )
                guestResearch.update { listOf(saved) + it }
                appendGuestLog("RESEARCH_SAVED", "RESEARCH", "Saved '${saved.title}' locally.", "INFO")
                emitNotice("Saved to Research Center (local only).")
            } else {
                fs.addResearchItem(item)
                    .onSuccess { emitNotice("Saved to Research Center.") }
                    .onFailure { emitNotice(it.localizedMessage ?: "Save failed.") }
            }
        }
    }

    fun deleteResearchItem(itemId: String) {
        viewModelScope.launch {
            val fs = firestore
            if (isGuestMode || fs == null) {
                guestResearch.update { list -> list.filterNot { it.id == itemId } }
            } else {
                fs.deleteResearchItem(itemId)
            }
        }
    }

    fun brainstormTopics(topic: String) {
        if (topic.isBlank()) {
            emitNotice("Enter a topic or keyword to brainstorm.")
            return
        }
        viewModelScope.launch {
            _aiState.value = AiOperationState(running = true)
            aiRepo.brainstormResearchIdeas(topic) { partial ->
                _aiState.update { it.copy(streamText = partial) }
            }.onSuccess { full ->
                _aiState.value = AiOperationState(streamText = full, lastSuccessMessage = "Ideas generated via Gemini AI Logic.")
            }.onFailure { err ->
                _aiState.value = AiOperationState(lastError = err.localizedMessage ?: "Brainstorm failed.")
            }
        }
    }

    fun generateImprovementProposal() {
        viewModelScope.launch {
            _aiState.value = AiOperationState(running = true)
            val videos = (videosState.value as? StreamUiState.Success)?.data.orEmpty()
            val jobs = (jobsState.value as? StreamUiState.Success)?.data.orEmpty()
            val snaps = (analyticsState.value as? StreamUiState.Success)?.data.orEmpty()
            val published = jobs.count { it.state == BatchState.PUBLISHED.name }
            val failed = jobs.count { it.state in setOf(BatchState.FAILED.name, BatchState.AUTH_REQUIRED.name) }
            val summary = if (snaps.isEmpty()) "No platform analytics snapshots collected yet."
            else snaps.take(10).joinToString("; ") { "${it.platform}: ${it.views} views, ${it.likes} likes, ${it.comments} comments" }

            aiRepo.generateImprovementProposal(videos.size, published, failed, summary)
                .onSuccess { p ->
                    val proposal = ImprovementProposal(
                        problem = p.problem,
                        proposedChange = p.proposedChange,
                        expectedBenefit = p.expectedBenefit,
                        risks = p.risks,
                        testingProcedure = p.testingProcedure,
                        targetPlatform = p.targetPlatform,
                        status = "PENDING",
                        sourceType = "GEMINI_AI_LOGIC"
                    )
                    val fs = firestore
                    if (isGuestMode || fs == null) {
                        val now = Timestamp.now()
                        val saved = proposal.copy(
                            id = "guest_prop_${System.currentTimeMillis()}",
                            userId = currentUserId,
                            createdAt = now,
                            updatedAt = now
                        )
                        guestProposals.update { listOf(saved) + it }
                    } else {
                        val saveRes = fs.addImprovementProposal(proposal)
                        if (saveRes.isFailure) {
                            val saveErr = saveRes.exceptionOrNull()?.localizedMessage ?: "Cloud save failed."
                            _aiState.value = AiOperationState(lastError = "Proposal generated, but saving to Firestore failed: $saveErr")
                            return@onSuccess
                        }
                    }
                    _aiState.value = AiOperationState(lastSuccessMessage = "New optimization proposal added for review.")
                }
                .onFailure { err ->
                    _aiState.value = AiOperationState(lastError = err.localizedMessage ?: "Proposal generation failed.")
                }
        }
    }

    fun updateProposalStatus(proposalId: String, status: String) {
        viewModelScope.launch {
            val fs = firestore
            if (isGuestMode || fs == null) {
                val now = Timestamp.now()
                guestProposals.update { list ->
                    list.map { if (it.id == proposalId) it.copy(status = status, updatedAt = now) else it }
                }
                emitNotice("Proposal marked $status (local only).")
            } else {
                fs.updateProposalStatus(proposalId, status)
                    .onSuccess { emitNotice("Proposal marked $status.") }
                    .onFailure { emitNotice(it.localizedMessage ?: "Failed to update proposal status.") }
            }
        }
    }

    fun updateSetting(updates: Map<String, Any?>) {
        viewModelScope.launch {
            val fs = firestore
            if (isGuestMode || fs == null) {
                val now = Timestamp.now()
                guestProfile.update { current ->
                    current.copy(
                        autonomyMode = (updates["autonomyMode"] as? String) ?: current.autonomyMode,
                        aiInvolvement = (updates["aiInvolvement"] as? String) ?: current.aiInvolvement,
                        exportQuality = (updates["exportQuality"] as? String) ?: current.exportQuality,
                        storageCapMb = (updates["storageCapMb"] as? Number)?.toLong() ?: current.storageCapMb,
                        notificationsEnabled = (updates["notificationsEnabled"] as? Boolean) ?: current.notificationsEnabled,
                        autoRetryFailed = (updates["autoRetryFailed"] as? Boolean) ?: current.autoRetryFailed,
                        requirePublicApproval = (updates["requirePublicApproval"] as? Boolean) ?: current.requirePublicApproval,
                        updatedAt = now
                    )
                }
                emitNotice("Settings saved (local only).")
            } else {
                fs.updateProfileSettings(updates)
                    .onSuccess { emitNotice("Settings saved.") }
                    .onFailure { emitNotice(it.localizedMessage ?: "Failed to save settings.") }
            }
        }
    }

    fun buildMetadataBackupJson(): String {
        val videos = (videosState.value as? StreamUiState.Success)?.data.orEmpty()
        val batches = (batchesState.value as? StreamUiState.Success)?.data.orEmpty()
        val research = (researchState.value as? StreamUiState.Success)?.data.orEmpty()
        return JSONObject().apply {
            put("app", "Crosspost Warrior")
            put("exportedAtEpochMs", System.currentTimeMillis())
            put("videoCount", videos.size)
            put("videos", JSONArray(videos.map {
                JSONObject().apply {
                    put("title", it.title)
                    put("filename", it.filename)
                    put("aspectRatio", it.aspectRatio)
                    put("durationMs", it.durationMs)
                    put("category", it.category)
                    put("sha256", it.sha256Hash)
                }
            }))
            put("batchCount", batches.size)
            put("researchCount", research.size)
        }.toString(2)
    }

    fun syncServiceStatusFromIntegrationTest(id: IntegrationId, result: IntegrationTestResult) {
        val svc = id.serviceType ?: return
        viewModelScope.launch {
            val fs = firestore
            if (isGuestMode || fs == null) {
                updateGuestConnection(
                    service = svc,
                    status = result.status,
                    accountName = result.accountName,
                    accountId = result.accountId,
                    grantedScopes = result.grantedPermissions,
                    directPostAvailable = result.directPostAvailable,
                    clientConfigured = svc == ServiceType.GEMINI || tokenVault.getClientId(svc) != null,
                    lastError = result.error,
                    markVerified = result.ok
                )
            } else {
                fs.updateConnection(
                    service = svc,
                    status = result.status,
                    accountName = result.accountName,
                    accountId = result.accountId,
                    grantedScopes = result.grantedPermissions,
                    directPostAvailable = result.directPostAvailable,
                    clientConfigured = svc == ServiceType.GEMINI || tokenVault.getClientId(svc) != null,
                    lastError = result.error,
                    markVerified = result.ok
                )
            }
        }
    }

    fun handleIncomingOAuthCallback(uri: Uri) {
        val platformName = uri.pathSegments.lastOrNull() ?: uri.getQueryParameter("platform")
        val state = uri.getQueryParameter("state")
        val error = uri.getQueryParameter("error")
        val code = uri.getQueryParameter("code")
        val integration = IntegrationId.fromRaw(platformName)
        val service = integration?.serviceType ?: when (integration) {
            IntegrationId.INSTAGRAM -> ServiceType.FACEBOOK
            else -> ServiceType.fromRaw(platformName)
        }
        val label = integration?.label ?: service.label

        viewModelScope.launch {
            if (!error.isNullOrBlank()) {
                emitNotice("$label OAuth cancelled or failed: $error")
                return@launch
            }
            val validState = tokenVault.validateAndConsumeOAuthState(service, state)
            if (!validState) {
                emitNotice("OAuth state validation failed (CSRF protection). Retry connecting $label.")
                return@launch
            }
            if (!code.isNullOrBlank()) {
                val fs = firestore
                if (isGuestMode || fs == null) {
                    appendGuestLog("OAUTH_CODE_RECEIVED", "INTEGRATIONS", "Received validated OAuth callback for $label. Complete token exchange on your secure backend to activate.", "INFO")
                } else {
                    fs.logActivity("OAUTH_CODE_RECEIVED", "INTEGRATIONS", "Received validated OAuth callback for $label. Complete token exchange on your secure backend to activate.", "INFO")
                }
                emitNotice("$label callback verified. Exchange the authorization code for an access token via your backend and save it in Integrations.")
            }
        }
    }

    fun getAvailableDownloadStorageBytes(): Long =
        linkDownloader.getAvailableStorageBytes(_linkDownloadState.value.storageTarget)

    fun setLinkStorageTarget(target: DownloadStorageTarget, treeUri: Uri? = null, folderLabel: String? = null) {
        if (target == DownloadStorageTarget.AUTHORIZED_FOLDER && treeUri != null) {
            try {
                appContext.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) { /* Some providers grant transient write access */ }
            authorizedFolderTreeUri = treeUri
        }
        _linkDownloadState.update { current ->
            current.copy(
                storageTarget = target,
                authorizedFolderLabel = if (target == DownloadStorageTarget.AUTHORIZED_FOLDER) {
                    folderLabel ?: current.authorizedFolderLabel ?: treeUri?.lastPathSegment ?: "Selected Folder"
                } else {
                    current.authorizedFolderLabel
                }
            )
        }
    }

    fun resetLinkDownloadState() {
        cancelLinkDownload()
        lastDownloadRequest = null
        _linkDownloadState.value = LinkDownloadState(
            storageTarget = _linkDownloadState.value.storageTarget,
            authorizedFolderLabel = _linkDownloadState.value.authorizedFolderLabel
        )
    }

    fun validateDownloadLink(rawUrl: String) {
        linkDownloadJob?.cancel()
        linkDownloadJob = viewModelScope.launch {
            _linkDownloadState.update {
                it.copy(
                    phase = DownloadPhase.VALIDATING,
                    validation = null,
                    errorMessage = null,
                    statusMessage = "Checking HTTPS security, redirects, DNS, file type & storage...",
                    verification = DownloadVerificationSteps(),
                    completedVideo = null,
                    duplicateHashDetected = false,
                    canRetry = false
                )
            }
            val existing = (videosState.value as? StreamUiState.Success)?.data.orEmpty()
            val maxBytes = computeMaxDownloadSizeBytes()
            val result = linkDownloader.validateLink(rawUrl, maxBytes, existing)
            if (result.valid) {
                _linkDownloadState.update {
                    it.copy(
                        phase = DownloadPhase.VALIDATED,
                        validation = result,
                        totalBytes = result.contentLengthBytes,
                        bytesDownloaded = if (result.hasPartialResumeFile) result.partialBytesOnDisk else 0L,
                        statusMessage = when {
                            result.hasPartialResumeFile -> "Link validated · Ready to resume from ${formatFileSize(result.partialBytesOnDisk)}."
                            result.contentLengthBytes > 0 -> "Link validated · ${formatFileSize(result.contentLengthBytes)} ready to download."
                            else -> "Link validated · Ready to stream and verify."
                        },
                        errorMessage = null,
                        canRetry = false
                    )
                }
            } else {
                _linkDownloadState.update {
                    it.copy(
                        phase = DownloadPhase.FAILED,
                        validation = result,
                        statusMessage = "Link validation failed.",
                        errorMessage = result.error ?: "Unable to validate video link.",
                        canRetry = false
                    )
                }
            }
        }
    }

    fun startLinkDownload(rawUrl: String, customTitle: String, category: String, rightsConfirmed: Boolean) {
        if (!rightsConfirmed) {
            emitNotice("Confirm you own or have permission to download and distribute this video.")
            return
        }
        val currentTarget = _linkDownloadState.value.storageTarget
        if (currentTarget == DownloadStorageTarget.AUTHORIZED_FOLDER && authorizedFolderTreeUri == null) {
            emitNotice("Pick an authorized folder first, or switch to App Local Storage.")
            return
        }

        lastDownloadRequest = PendingLinkDownload(rawUrl, customTitle, category, true)
        linkDownloadJob?.cancel()
        linkDownloadJob = viewModelScope.launch {
            val existingVideos = (videosState.value as? StreamUiState.Success)?.data.orEmpty()
            val maxBytes = computeMaxDownloadSizeBytes()

            val currentValidation = _linkDownloadState.value.validation
            val validation = if (currentValidation != null &&
                currentValidation.valid &&
                currentValidation.originalUrl.equals(rawUrl.trim(), ignoreCase = true)
            ) {
                currentValidation
            } else {
                _linkDownloadState.update {
                    it.copy(
                        phase = DownloadPhase.VALIDATING,
                        statusMessage = "Validating link before downloading...",
                        errorMessage = null,
                        verification = DownloadVerificationSteps(),
                        completedVideo = null,
                        duplicateHashDetected = false
                    )
                }
                val res = linkDownloader.validateLink(rawUrl, maxBytes, existingVideos)
                if (!res.valid) {
                    _linkDownloadState.update {
                        it.copy(
                            phase = DownloadPhase.FAILED,
                            validation = res,
                            statusMessage = "Link validation failed.",
                            errorMessage = res.error ?: "Invalid or restricted video URL.",
                            canRetry = false
                        )
                    }
                    return@launch
                }
                _linkDownloadState.update { it.copy(validation = res, totalBytes = res.contentLengthBytes) }
                res
            }

            _linkDownloadState.update {
                it.copy(
                    phase = DownloadPhase.DOWNLOADING,
                    errorMessage = null,
                    verification = DownloadVerificationSteps(),
                    completedVideo = null,
                    duplicateHashDetected = false,
                    canRetry = false,
                    statusMessage = "Starting secure HTTPS stream..."
                )
            }

            try {
                val outcomeResult = linkDownloader.downloadAndVerifyVideo(
                    validation = validation,
                    maxFileSizeBytes = maxBytes,
                    storageTarget = currentTarget,
                    authorizedTreeUri = authorizedFolderTreeUri,
                    onProgress = { phase, downloaded, total, speed, eta, msg ->
                        _linkDownloadState.update {
                            it.copy(
                                phase = phase,
                                bytesDownloaded = downloaded,
                                totalBytes = total,
                                speedBytesPerSec = speed,
                                etaSeconds = eta,
                                statusMessage = msg
                            )
                        }
                    },
                    onStepUpdate = { steps ->
                        _linkDownloadState.update { it.copy(verification = steps) }
                    }
                )

                outcomeResult.onSuccess { outcome ->
                    val inspected = outcome.inspected
                    val duplicateHash = existingVideos.any {
                        it.sha256Hash.isNotBlank() && it.sha256Hash == inspected.sha256Hash
                    }
                    val finalTitle = customTitle.trim().ifBlank { inspected.title }.take(180)
                    val record = VideoRecord(
                        title = finalTitle,
                        filename = inspected.filename,
                        localUri = inspected.localUri,
                        thumbnailBase64 = inspected.thumbnailBase64,
                        durationMs = inspected.durationMs,
                        width = inspected.width,
                        height = inspected.height,
                        aspectRatio = inspected.aspectRatio.name,
                        mimeType = outcome.verifiedMimeType,
                        fileSizeBytes = inspected.fileSizeBytes,
                        sha256Hash = inspected.sha256Hash,
                        category = category.trim().ifBlank { "General" }.take(80),
                        tags = listOf("link-import"),
                        rightsConfirmed = true,
                        processingStatus = "READY",
                        publishingStatus = "UNPUBLISHED",
                        trimStartMs = 0L,
                        trimEndMs = inspected.durationMs,
                        exportPreset = ExportQualityPreset.BALANCED_720P.name,
                        sourceUrl = outcome.finalSourceUrl,
                        notes = "Verified download saved to ${outcome.savedDisplayLocation}"
                    )

                    // Only mark COMPLETED after metadata is saved & added to Library
                    val fs = firestore
                    if (isGuestMode || fs == null) {
                        val now = Timestamp.now()
                        val newId = "guest_vid_${System.currentTimeMillis()}"
                        val saved = record.copy(id = newId, userId = currentUserId, createdAt = now, updatedAt = now)
                        guestVideos.update { listOf(saved) + it }
                        _selectedVideoForEditor.value = newId
                        _selectedVideoForAi.value = newId
                        appendGuestLog(
                            "LINK_VIDEO_VERIFIED",
                            "DOWNLOADER",
                            "Downloaded & verified '${saved.title}' (${formatFileSize(saved.fileSizeBytes)}) to ${outcome.savedDisplayLocation}.",
                            "SUCCESS"
                        )
                        _linkDownloadState.update {
                            it.copy(
                                phase = DownloadPhase.COMPLETED,
                                bytesDownloaded = saved.fileSizeBytes,
                                totalBytes = saved.fileSizeBytes,
                                speedBytesPerSec = 0L,
                                etaSeconds = 0L,
                                resumedFromBytes = outcome.resumedFromBytes,
                                statusMessage = "Verified & added to Video Library (${outcome.savedDisplayLocation}).",
                                verification = it.verification.copy(metadataSaved = true, addedToLibrary = true),
                                completedVideo = saved,
                                duplicateHashDetected = duplicateHash,
                                canRetry = false
                            )
                        }
                        emitNotice("Verified & added '${saved.title}' to Library (local Guest Preview).")
                    } else {
                        fs.addVideo(record).onSuccess { newId ->
                            val saved = record.copy(id = newId, userId = currentUserId)
                            _selectedVideoForEditor.value = newId
                            _selectedVideoForAi.value = newId
                            fs.logActivity(
                                "LINK_VIDEO_VERIFIED",
                                "DOWNLOADER",
                                "Downloaded & verified '${saved.title}' (${formatFileSize(saved.fileSizeBytes)}) to ${outcome.savedDisplayLocation}.",
                                "SUCCESS"
                            )
                            _linkDownloadState.update {
                                it.copy(
                                    phase = DownloadPhase.COMPLETED,
                                    bytesDownloaded = saved.fileSizeBytes,
                                    totalBytes = saved.fileSizeBytes,
                                    speedBytesPerSec = 0L,
                                    etaSeconds = 0L,
                                    resumedFromBytes = outcome.resumedFromBytes,
                                    statusMessage = "Verified & added to Video Library (${outcome.savedDisplayLocation}).",
                                    verification = it.verification.copy(metadataSaved = true, addedToLibrary = true),
                                    completedVideo = saved,
                                    duplicateHashDetected = duplicateHash,
                                    canRetry = false
                                )
                            }
                            emitNotice("Verified & added '${saved.title}' to Video Library.")
                        }.onFailure { err ->
                            _linkDownloadState.update {
                                it.copy(
                                    phase = DownloadPhase.FAILED,
                                    statusMessage = "File verified, but saving metadata failed.",
                                    errorMessage = err.localizedMessage ?: "Failed to save video metadata to Library.",
                                    canRetry = true
                                )
                            }
                        }
                    }
                }.onFailure { err ->
                    _linkDownloadState.update {
                        it.copy(
                            phase = DownloadPhase.FAILED,
                            speedBytesPerSec = 0L,
                            etaSeconds = null,
                            statusMessage = "Download failed.",
                            errorMessage = err.localizedMessage ?: "Could not complete and verify download.",
                            canRetry = true
                        )
                    }
                }
            } catch (e: CancellationException) {
                _linkDownloadState.update {
                    it.copy(
                        phase = DownloadPhase.CANCELLED,
                        speedBytesPerSec = 0L,
                        etaSeconds = null,
                        statusMessage = if (it.validation?.supportsResume == true && it.bytesDownloaded > 0L) {
                            "Download cancelled. Partial data saved — tap Retry to resume."
                        } else {
                            "Download cancelled."
                        },
                        canRetry = true
                    )
                }
            }
        }
    }

    fun cancelLinkDownload() {
        linkDownloader.cancelActiveDownload()
        linkDownloadJob?.cancel()
        linkDownloadJob = null
    }

    fun retryLinkDownload() {
        val pending = lastDownloadRequest
        val fallbackUrl = _linkDownloadState.value.validation?.originalUrl
        if (pending != null) {
            startLinkDownload(pending.rawUrl, pending.customTitle, pending.category, pending.rightsConfirmed)
        } else if (!fallbackUrl.isNullOrBlank()) {
            validateDownloadLink(fallbackUrl)
        }
    }

    private fun computeMaxDownloadSizeBytes(): Long {
        val capMb = profileState.value?.storageCapMb ?: 500L
        return (capMb.coerceIn(50L, 1024L)) * 1024L * 1024L
    }

    private suspend fun persistVerifiedLibraryVideo(record: VideoRecord, savedLocation: String): Result<VideoRecord> {
        val fs = firestore
        return if (isGuestMode || fs == null) {
            val now = Timestamp.now()
            val newId = "guest_vid_${System.currentTimeMillis()}"
            val saved = record.copy(id = newId, userId = currentUserId, createdAt = now, updatedAt = now)
            guestVideos.update { listOf(saved) + it }
            _selectedVideoForEditor.value = newId
            _selectedVideoForAi.value = newId
            appendGuestLog(
                "BULK_VIDEO_VERIFIED",
                "DOWNLOADER",
                "Verified '${saved.title}' (${formatFileSize(saved.fileSizeBytes)}) · $savedLocation",
                "SUCCESS"
            )
            Result.success(saved)
        } else {
            fs.addVideo(record).map { newId ->
                val saved = record.copy(id = newId, userId = currentUserId)
                _selectedVideoForEditor.value = newId
                _selectedVideoForAi.value = newId
                fs.logActivity(
                    "BULK_VIDEO_VERIFIED",
                    "DOWNLOADER",
                    "Verified '${saved.title}' (${formatFileSize(saved.fileSizeBytes)}) · $savedLocation",
                    "SUCCESS"
                )
                saved
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        linkDownloader.cancelActiveDownload()
        v2.cleanup()
    }
}
