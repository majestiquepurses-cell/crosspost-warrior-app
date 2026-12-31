package com.example.data

import android.content.Context
import com.google.firebase.firestore.FieldValue

/**
 * Orchestrates multi-platform batch publishing with:
 * - Explicit creator approval enforcement (never publishes publicly without approval)
 * - Idempotency key checks to prevent duplicate posts
 * - Independent platform failure isolation
 * - Retry-failed-only execution
 */
class PublishingEngine(
    private val context: Context,
    private val firestore: FirestoreRepository,
    private val apis: SocialPlatformApis
) {
    /**
     * Pure validation rule reused by unit tests and UI approval gate.
     */
    fun canStartPublishing(batch: PublishBatch): Boolean =
        batch.approved && !batch.approvedByUid.isNullOrBlank() && batch.state in setOf(
            BatchState.APPROVED.name,
            BatchState.FAILED.name,
            BatchState.AUTH_REQUIRED.name,
            BatchState.REVIEW_REQUIRED.name
        )

    fun selectJobsToExecute(jobs: List<PublishingJob>, retryFailedOnly: Boolean): List<PublishingJob> {
        val succeededStates = setOf(BatchState.PUBLISHED.name, BatchState.DRAFT_UPLOADED.name)
        return jobs.filter { job ->
            if (job.state in succeededStates) false
            else if (retryFailedOnly) job.state in setOf(
                BatchState.FAILED.name,
                BatchState.AUTH_REQUIRED.name,
                BatchState.REVIEW_REQUIRED.name
            )
            else true
        }
    }

    suspend fun executeBatch(
        batch: PublishBatch,
        jobs: List<PublishingJob>,
        videos: List<VideoRecord>,
        metadataPackages: List<MetadataPackage>,
        connections: List<PlatformConnection>,
        retryFailedOnly: Boolean = false
    ): Result<String> {
        if (!canStartPublishing(batch)) {
            return Result.failure(IllegalStateException("Explicit batch approval is required before publishing."))
        }

        val targetJobs = selectJobsToExecute(jobs.filter { it.batchId == batch.id }, retryFailedOnly)
        if (targetJobs.isEmpty()) {
            return Result.success("No pending or failed jobs remain in this batch.")
        }

        // Duplicate prevention across already-published jobs
        val alreadyPublishedKeys = jobs
            .filter { it.state in setOf(BatchState.PUBLISHED.name, BatchState.DRAFT_UPLOADED.name) && !it.remoteId.isNullOrBlank() }
            .map { it.idempotencyKey }
            .toSet()

        firestore.updateBatch(batch.id, mapOf("state" to BatchState.UPLOADING.name))
        firestore.logActivity(
            action = if (retryFailedOnly) "BATCH_RETRY_STARTED" else "BATCH_UPLOAD_STARTED",
            category = "PUBLISHING",
            detail = "Processing ${targetJobs.size} destination job(s) for batch '${batch.name}'."
        )

        var completed = jobs.count { it.batchId == batch.id && it.state in setOf(BatchState.PUBLISHED.name, BatchState.DRAFT_UPLOADED.name) }
        var failed = 0
        var lastNonOkState = BatchState.PUBLISHED.name

        for (job in targetJobs) {
            if (job.idempotencyKey in alreadyPublishedKeys) {
                firestore.updateJob(
                    job.id,
                    mapOf(
                        "state" to BatchState.PUBLISHED.name,
                        "lastError" to "Skipped duplicate upload (matching idempotency key already published)."
                    )
                )
                completed++
                continue
            }

            val video = videos.firstOrNull { it.id == job.videoId }
            if (video == null) {
                firestore.updateJob(
                    job.id,
                    mapOf(
                        "state" to BatchState.FAILED.name,
                        "retryCount" to job.retryCount + 1L,
                        "lastError" to "Source video record no longer exists in Library."
                    )
                )
                failed++
                lastNonOkState = BatchState.FAILED.name
                continue
            }

            val platform = Platform.fromRaw(job.platform)
            val meta = metadataPackages.firstOrNull { it.videoId == video.id && it.platform == platform.name }
            val conn = connections.firstOrNull { it.platform == platform.name }

            firestore.updateJob(job.id, mapOf("state" to BatchState.UPLOADING.name))

            val uploadResult = when (platform) {
                Platform.YOUTUBE -> apis.uploadToYouTube(context, video, meta, job.privacyStatus) { uploaded ->
                    // Progress callback kept lightweight
                }
                Platform.FACEBOOK -> apis.uploadToFacebookPage(context, video, meta, conn?.accountId) { _ -> }
                Platform.TIKTOK -> apis.uploadToTikTok(context, video, meta, conn?.directPostAvailable == true, job.privacyStatus) { _ -> }
            }

            val updates = mutableMapOf<String, Any?>(
                "state" to uploadResult.finalState.name,
                "bytesUploaded" to uploadResult.bytesUploaded,
                "retryCount" to if (uploadResult.success) job.retryCount else job.retryCount + 1L,
                "mode" to uploadResult.mode,
                "remoteId" to uploadResult.remoteId,
                "publishedUrl" to uploadResult.publishedUrl,
                "lastError" to uploadResult.error
            )
            if (uploadResult.success) {
                updates["verifiedAt"] = FieldValue.serverTimestamp()
                completed++
            } else {
                failed++
                lastNonOkState = uploadResult.finalState.name
            }

            firestore.updateJob(job.id, updates)
            firestore.logActivity(
                action = if (uploadResult.success) "JOB_${uploadResult.finalState.name}" else "JOB_${uploadResult.finalState.name}",
                category = "PUBLISHING",
                detail = "${platform.label} · ${video.title}: ${uploadResult.error ?: "Verified ID ${uploadResult.remoteId}"}",
                severity = if (uploadResult.success) "SUCCESS" else "WARNING"
            )
        }

        val finalBatchState = when {
            failed == 0 -> if (targetJobs.any { it.platform == Platform.TIKTOK.name } &&
                connections.firstOrNull { it.platform == Platform.TIKTOK.name }?.directPostAvailable != true
            ) BatchState.DRAFT_UPLOADED.name else BatchState.PUBLISHED.name
            else -> lastNonOkState
        }

        firestore.updateBatch(
            batch.id,
            mapOf(
                "state" to finalBatchState,
                "completedJobs" to completed.toLong(),
                "failedJobs" to failed.toLong()
            )
        )

        return Result.success("Batch finished: $completed completed, $failed attention needed.")
    }
}
