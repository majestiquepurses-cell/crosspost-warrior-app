package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.TimeZone

class FirestoreRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String =
        auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Please sign in with Google before accessing cloud workspace.")

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    private fun <T> observeCollection(
        collectionName: String,
        clazz: Class<T>,
        orderField: String = "createdAt",
        descending: Boolean = true
    ): Flow<List<T>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/$collectionName"
        val query: Query = userDoc(uid)
            .collection(collectionName)
            .orderBy(orderField, if (descending) Query.Direction.DESCENDING else Query.Direction.ASCENDING)
        emitAll(
            query.snapshots()
                .map { snap -> snap.toObjects(clazz, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val toLog = fsErr ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeProfile(): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        val path = "users/$uid"
        emitAll(
            userDoc(uid).snapshots()
                .map { snap -> snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val toLog = fsErr ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeVideos(): Flow<List<VideoRecord>> = observeCollection("videos", VideoRecord::class.java)
    fun observeMetadataPackages(): Flow<List<MetadataPackage>> = observeCollection("metadataPackages", MetadataPackage::class.java, "updatedAt")
    fun observeBatches(): Flow<List<PublishBatch>> = observeCollection("batches", PublishBatch::class.java)
    fun observeJobs(): Flow<List<PublishingJob>> = observeCollection("publishingJobs", PublishingJob::class.java)
    fun observeConnections(): Flow<List<PlatformConnection>> = observeCollection("platformConnections", PlatformConnection::class.java, "updatedAt")
    fun observeAnalytics(): Flow<List<AnalyticsSnapshot>> = observeCollection("analyticsSnapshots", AnalyticsSnapshot::class.java)
    fun observeResearch(): Flow<List<ResearchItem>> = observeCollection("researchItems", ResearchItem::class.java)
    fun observeProposals(): Flow<List<ImprovementProposal>> = observeCollection("improvementProposals", ImprovementProposal::class.java)
    fun observeLogs(): Flow<List<ActivityLog>> = observeCollection("activityLogs", ActivityLog::class.java)

    suspend fun ensureUserProfileInitialized(): Result<Unit> = runMutation("ensureProfile", OperationType.WRITE) { uid ->
        val ref = userDoc(uid)
        val existing = ref.get().await()
        if (!existing.exists()) {
            val user = auth.currentUser
            val payload = mapOf(
                "userId" to uid,
                "displayName" to (user?.displayName?.takeIf { it.isNotBlank() } ?: "Creator").take(120),
                "email" to user?.email?.take(254),
                "photoUrl" to user?.photoUrl?.toString()?.take(1000),
                "autonomyMode" to AutonomyMode.BATCH.name,
                "aiInvolvement" to AiInvolvementMode.OPTIMIZE.name,
                "exportQuality" to ExportQualityPreset.BALANCED_720P.name,
                "storageCapMb" to 2048L,
                "timezone" to TimeZone.getDefault().id,
                "notificationsEnabled" to true,
                "autoRetryFailed" to true,
                "requirePublicApproval" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.set(payload).await()
        }

        // Seed honest default disconnected service rows if absent
        ServiceType.entries.forEach { service ->
            val connRef = ref.collection("platformConnections").document(service.name.lowercase())
            val snap = connRef.get().await()
            if (!snap.exists()) {
                val initialStatus = if (service == ServiceType.GEMINI) {
                    ConnectionStatus.CONFIGURED_NOT_TESTED.name
                } else {
                    ConnectionStatus.DISCONNECTED.name
                }
                val connPayload = mapOf(
                    "userId" to uid,
                    "platform" to service.name,
                    "status" to initialStatus,
                    "accountName" to if (service == ServiceType.GEMINI) "Firebase AI Logic (App Check)" else "",
                    "grantedScopes" to emptyList<String>(),
                    "directPostAvailable" to false,
                    "clientConfigured" to (service == ServiceType.GEMINI),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                connRef.set(connPayload).await()
            }
        }
    }

    suspend fun updateProfileSettings(updates: Map<String, Any?>): Result<Unit> =
        runMutation("profile", OperationType.UPDATE) { uid ->
            val clean = updates.filterValues { it != null }.toMutableMap()
            clean["updatedAt"] = FieldValue.serverTimestamp()
            userDoc(uid).update(clean).await()
        }

    suspend fun addVideo(video: VideoRecord): Result<String> {
        var path = "users/unknown/videos"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("videos").document()
            path = ref.path
            val payload = mapOf(
                "userId" to uid,
                "title" to video.title.trim().ifBlank { "Untitled Video" }.take(200),
                "filename" to video.filename.take(255),
                "localUri" to video.localUri.take(2000),
                "thumbnailBase64" to video.thumbnailBase64?.take(250000),
                "durationMs" to video.durationMs.coerceIn(0L, 86400000L),
                "width" to video.width.coerceIn(0L, 16384L),
                "height" to video.height.coerceIn(0L, 16384L),
                "aspectRatio" to video.aspectRatio,
                "mimeType" to video.mimeType.take(100),
                "fileSizeBytes" to video.fileSizeBytes.coerceAtLeast(0L),
                "sha256Hash" to video.sha256Hash.ifBlank { "unknown" }.take(128),
                "category" to video.category.ifBlank { "General" }.take(80),
                "tags" to video.tags.take(30),
                "rightsConfirmed" to video.rightsConfirmed,
                "processingStatus" to video.processingStatus,
                "publishingStatus" to video.publishingStatus,
                "trimStartMs" to video.trimStartMs,
                "trimEndMs" to video.trimEndMs,
                "exportPreset" to video.exportPreset,
                "sourceUrl" to video.sourceUrl?.take(2000),
                "notes" to video.notes?.take(2000),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.set(payload).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateVideo(videoId: String, updates: Map<String, Any?>): Result<Unit> =
        runMutation("videos/$videoId", OperationType.UPDATE) { uid ->
            require(videoId.isNotBlank())
            val clean = updates.filterValues { it != null }.toMutableMap()
            clean["updatedAt"] = FieldValue.serverTimestamp()
            userDoc(uid).collection("videos").document(videoId).update(clean).await()
        }

    suspend fun deleteVideo(videoId: String): Result<Unit> =
        runMutation("videos/$videoId", OperationType.DELETE) { uid ->
            userDoc(uid).collection("videos").document(videoId).delete().await()
        }

    suspend fun saveMetadataPackage(pkg: MetadataPackage): Result<String> {
        var path = "users/unknown/metadataPackages"
        return try {
            val uid = requireUserId()
            val docId = pkg.id.takeIf { it.isNotBlank() } ?: "${pkg.videoId}_${pkg.platform.lowercase()}"
            val ref = userDoc(uid).collection("metadataPackages").document(docId)
            path = ref.path
            val existing = ref.get().await()
            val base = mutableMapOf<String, Any?>(
                "userId" to uid,
                "videoId" to pkg.videoId,
                "platform" to pkg.platform,
                "title" to pkg.title.take(300),
                "alternateTitles" to pkg.alternateTitles.take(10),
                "description" to pkg.description.take(5000),
                "hashtags" to pkg.hashtags.take(50),
                "shortCaption" to pkg.shortCaption.take(1000),
                "longCaption" to pkg.longCaption.take(3000),
                "tone" to pkg.tone.ifBlank { "Engaging" }.take(60),
                "subjectSummary" to pkg.subjectSummary.take(1000),
                "targetAudience" to pkg.targetAudience.take(600),
                "recommendedCategory" to pkg.recommendedCategory.take(100),
                "improvements" to pkg.improvements.take(20),
                "qualityScore" to pkg.qualityScore.coerceIn(0L, 100L),
                "titleScore" to pkg.titleScore.coerceIn(0L, 100L),
                "descriptionScore" to pkg.descriptionScore.coerceIn(0L, 100L),
                "keywordScore" to pkg.keywordScore.coerceIn(0L, 100L),
                "audienceScore" to pkg.audienceScore.coerceIn(0L, 100L),
                "completenessScore" to pkg.completenessScore.coerceIn(0L, 100L),
                "scoreRationale" to pkg.scoreRationale.take(2000),
                "sourceType" to pkg.sourceType,
                "approved" to pkg.approved,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existing.exists()) {
                base.remove("userId")
                base.remove("videoId")
                base.remove("platform")
                ref.update(base.filterValues { it != null }).await()
            } else {
                base["createdAt"] = FieldValue.serverTimestamp()
                ref.set(base.filterValues { it != null }).await()
            }
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun createBatchWithJobs(batchName: String, videos: List<VideoRecord>, platforms: List<Platform>, privacyStatus: String, scheduledEpochMs: Long? = null): Result<String> {
        var path = "users/unknown/batches"
        return try {
            val uid = requireUserId()
            val batchRef = userDoc(uid).collection("batches").document()
            path = batchRef.path
            val jobRefsAndPayloads = mutableListOf<Pair<com.google.firebase.firestore.DocumentReference, Map<String, Any>>>()

            videos.forEach { video ->
                platforms.forEach { platform ->
                    val idempotencyKey = "${video.sha256Hash.take(16)}_${platform.name}_${video.id.take(12)}"
                    val jobRef = userDoc(uid).collection("publishingJobs").document()
                    val jobPayload = mutableMapOf<String, Any>(
                        "userId" to uid,
                        "batchId" to batchRef.id,
                        "videoId" to video.id,
                        "videoTitle" to video.title.take(200),
                        "platform" to platform.name,
                        "idempotencyKey" to idempotencyKey,
                        "state" to BatchState.READY_FOR_REVIEW.name,
                        "bytesUploaded" to 0L,
                        "totalBytes" to video.fileSizeBytes.coerceAtLeast(0L),
                        "retryCount" to 0L,
                        "privacyStatus" to privacyStatus,
                        "timezone" to TimeZone.getDefault().id,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (scheduledEpochMs != null) jobPayload["scheduledEpochMs"] = scheduledEpochMs
                    jobRefsAndPayloads.add(jobRef to jobPayload)
                }
            }

            val batchPayload = mapOf(
                "userId" to uid,
                "name" to batchName.trim().ifBlank { "Batch ${System.currentTimeMillis() % 10000}" }.take(160),
                "videoIds" to videos.map { it.id }.take(50),
                "platforms" to platforms.map { it.name }.take(10),
                "state" to BatchState.READY_FOR_REVIEW.name,
                "approved" to false,
                "totalJobs" to jobRefsAndPayloads.size.toLong(),
                "completedJobs" to 0L,
                "failedJobs" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            db.runBatch { wb ->
                wb.set(batchRef, batchPayload)
                jobRefsAndPayloads.forEach { (jRef, jData) -> wb.set(jRef, jData) }
            }.await()

            Result.success(batchRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateBatch(batchId: String, updates: Map<String, Any?>): Result<Unit> =
        runMutation("batches/$batchId", OperationType.UPDATE) { uid ->
            val clean = updates.filterValues { it != null }.toMutableMap()
            clean["updatedAt"] = FieldValue.serverTimestamp()
            userDoc(uid).collection("batches").document(batchId).update(clean).await()
        }

    suspend fun updateJob(jobId: String, updates: Map<String, Any?>): Result<Unit> =
        runMutation("publishingJobs/$jobId", OperationType.UPDATE) { uid ->
            val clean = updates.filterValues { it != null }.toMutableMap()
            clean["updatedAt"] = FieldValue.serverTimestamp()
            userDoc(uid).collection("publishingJobs").document(jobId).update(clean).await()
        }

    suspend fun updateConnection(
        service: ServiceType,
        status: ConnectionStatus,
        accountName: String,
        accountId: String? = null,
        grantedScopes: List<String> = emptyList(),
        directPostAvailable: Boolean = false,
        clientConfigured: Boolean = false,
        lastError: String? = null,
        markVerified: Boolean = false
    ): Result<Unit> = runMutation("platformConnections/${service.name.lowercase()}", OperationType.WRITE) { uid ->
        val ref = userDoc(uid).collection("platformConnections").document(service.name.lowercase())
        val existing = ref.get().await()
        val payload = mutableMapOf<String, Any?>(
            "status" to status.name,
            "accountName" to accountName.take(160),
            "accountId" to accountId?.take(160),
            "grantedScopes" to grantedScopes.take(30),
            "directPostAvailable" to directPostAvailable,
            "clientConfigured" to clientConfigured,
            "lastError" to lastError?.take(2000),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (markVerified) payload["lastVerifiedAt"] = FieldValue.serverTimestamp()
        if (existing.exists()) {
            ref.update(payload.filterValues { it != null }).await()
        } else {
            payload["userId"] = uid
            payload["platform"] = service.name
            payload["createdAt"] = FieldValue.serverTimestamp()
            ref.set(payload.filterValues { it != null }).await()
        }
    }

    suspend fun addAnalyticsSnapshot(snapshot: AnalyticsSnapshot): Result<Unit> =
        runMutation("analyticsSnapshots", OperationType.CREATE) { uid ->
            val ref = userDoc(uid).collection("analyticsSnapshots").document()
            val payload = mapOf(
                "userId" to uid,
                "platform" to snapshot.platform,
                "videoId" to snapshot.videoId,
                "videoTitle" to snapshot.videoTitle?.take(200),
                "category" to snapshot.category?.take(80),
                "views" to snapshot.views.coerceAtLeast(0L),
                "likes" to snapshot.likes.coerceAtLeast(0L),
                "comments" to snapshot.comments.coerceAtLeast(0L),
                "shares" to snapshot.shares.coerceAtLeast(0L),
                "watchTimeSeconds" to snapshot.watchTimeSeconds.coerceAtLeast(0L),
                "retentionPercent" to snapshot.retentionPercent,
                "engagementRate" to snapshot.engagementRate,
                "sourceEndpoint" to snapshot.sourceEndpoint.ifBlank { "manual_api" }.take(200),
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.set(payload).await()
        }

    suspend fun addResearchItem(item: ResearchItem): Result<Unit> =
        runMutation("researchItems", OperationType.CREATE) { uid ->
            val ref = userDoc(uid).collection("researchItems").document()
            val payload = mapOf(
                "userId" to uid,
                "itemType" to item.itemType,
                "title" to item.title.trim().ifBlank { "Untitled Topic" }.take(200),
                "notes" to item.notes.take(4000),
                "platforms" to item.platforms.take(10),
                "saved" to item.saved,
                "targetDateEpochMs" to item.targetDateEpochMs,
                "sourceRef" to item.sourceRef?.take(500),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.set(payload).await()
        }

    suspend fun deleteResearchItem(itemId: String): Result<Unit> =
        runMutation("researchItems/$itemId", OperationType.DELETE) { uid ->
            userDoc(uid).collection("researchItems").document(itemId).delete().await()
        }

    suspend fun addImprovementProposal(proposal: ImprovementProposal): Result<Unit> =
        runMutation("improvementProposals", OperationType.CREATE) { uid ->
            val ref = userDoc(uid).collection("improvementProposals").document()
            val payload = mapOf(
                "userId" to uid,
                "problem" to proposal.problem.take(1000),
                "proposedChange" to proposal.proposedChange.take(1500),
                "expectedBenefit" to proposal.expectedBenefit.take(1000),
                "risks" to proposal.risks.take(1000),
                "testingProcedure" to proposal.testingProcedure.take(1500),
                "targetPlatform" to proposal.targetPlatform.take(60),
                "status" to proposal.status,
                "sourceType" to proposal.sourceType,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            ref.set(payload).await()
        }

    suspend fun updateProposalStatus(proposalId: String, status: String): Result<Unit> =
        runMutation("improvementProposals/$proposalId", OperationType.UPDATE) { uid ->
            userDoc(uid).collection("improvementProposals").document(proposalId).update(
                mapOf("status" to status, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
        }

    suspend fun logActivity(action: String, category: String, detail: String, severity: String = "INFO"): Result<Unit> =
        runMutation("activityLogs", OperationType.CREATE) { uid ->
            val ref = userDoc(uid).collection("activityLogs").document()
            val payload = mapOf(
                "userId" to uid,
                "action" to action.take(160),
                "category" to category.take(80),
                "detail" to detail.take(2000),
                "severity" to severity,
                "createdAt" to FieldValue.serverTimestamp()
            )
            ref.set(payload).await()
        }

    private suspend fun runMutation(
        subPath: String,
        op: OperationType,
        block: suspend (String) -> Unit
    ): Result<Unit> {
        var fullPath = "users/unauthenticated/$subPath"
        return try {
            val uid = requireUserId()
            fullPath = "users/$uid/$subPath"
            block(uid)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, op, fullPath)
            Result.failure(e)
        }
    }
}
