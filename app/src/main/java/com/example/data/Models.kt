package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class Platform(val label: String, val shortLabel: String) {
    YOUTUBE("YouTube", "YT"),
    FACEBOOK("Facebook Pages", "FB"),
    TIKTOK("TikTok", "TT");

    companion object {
        fun fromRaw(raw: String?): Platform =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: YOUTUBE
    }
}

enum class ServiceType(val label: String) {
    YOUTUBE("YouTube"),
    FACEBOOK("Facebook Pages"),
    TIKTOK("TikTok"),
    GEMINI("Gemini AI Logic");

    companion object {
        fun fromRaw(raw: String?): ServiceType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: YOUTUBE
    }
}

enum class AspectRatioPreset(val label: String, val ratioText: String) {
    PORTRAIT("Portrait", "9:16"),
    LANDSCAPE("Landscape", "16:9"),
    SQUARE("Square", "1:1");

    companion object {
        fun fromRaw(raw: String?): AspectRatioPreset =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: LANDSCAPE

        fun detect(width: Int, height: Int): AspectRatioPreset = when {
            width <= 0 || height <= 0 -> LANDSCAPE
            width == height || (width.toFloat() / height in 0.9f..1.1f) -> SQUARE
            height > width -> PORTRAIT
            else -> LANDSCAPE
        }
    }
}

enum class ExportQualityPreset(val label: String, val summary: String, val maxBitrateMbps: Int) {
    BALANCED_720P("Balanced 720p", "RAM-safe for Galaxy A52 · crisp mobile bitrate", 6),
    HIGH_1080P("High 1080p", "Sharp full HD · moderate thermal & storage load", 12),
    SOURCE_SAFE("Source Safe", "Remux without re-encoding when compatible", 20);

    companion object {
        fun fromRaw(raw: String?): ExportQualityPreset =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: BALANCED_720P
    }
}

enum class AutonomyMode(val label: String, val description: String) {
    MANUAL("Manual", "Every preparation and upload step requires manual start."),
    BATCH("Batch", "Auto-prepare videos and metadata; public publishing requires explicit approval."),
    ASSISTED("Assisted", "Smart queue recommendations with mandatory approval gate.");

    companion object {
        fun fromRaw(raw: String?): AutonomyMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: BATCH
    }
}

enum class AiInvolvementMode(val label: String) {
    MANUAL("Manual"),
    ASSIST("Assist"),
    OPTIMIZE("Optimize");

    companion object {
        fun fromRaw(raw: String?): AiInvolvementMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: OPTIMIZE
    }
}

enum class BatchState(val label: String) {
    QUEUED("Queued"),
    PROCESSING("Processing"),
    READY_FOR_REVIEW("Ready for Review"),
    APPROVED("Approved"),
    UPLOADING("Uploading"),
    PROCESSING_ON_PLATFORM("Processing on Platform"),
    PUBLISHED("Published"),
    DRAFT_UPLOADED("Draft Uploaded"),
    FAILED("Failed"),
    AUTH_REQUIRED("Auth Required"),
    REVIEW_REQUIRED("Review Required");

    companion object {
        fun fromRaw(raw: String?): BatchState =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: QUEUED
    }
}

enum class ConnectionStatus(val label: String) {
    DISCONNECTED("Not Connected"),
    CONFIGURED_NOT_TESTED("Configured · Untested"),
    CONNECTED("Connected"),
    AUTH_REQUIRED("Auth Required"),
    ERROR("Error"),
    REQUIRES_APPROVAL("Requires Approval");

    companion object {
        fun fromRaw(raw: String?): ConnectionStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: DISCONNECTED
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Creator",
    val email: String? = null,
    val photoUrl: String? = null,
    val autonomyMode: String = AutonomyMode.BATCH.name,
    val aiInvolvement: String = AiInvolvementMode.OPTIMIZE.name,
    val exportQuality: String = ExportQualityPreset.BALANCED_720P.name,
    val storageCapMb: Long = 2048L,
    val timezone: String = java.util.TimeZone.getDefault().id,
    val notificationsEnabled: Boolean = true,
    val autoRetryFailed: Boolean = true,
    val requirePublicApproval: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class VideoRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val filename: String = "",
    val localUri: String = "",
    val thumbnailBase64: String? = null,
    val durationMs: Long = 0L,
    val width: Long = 0L,
    val height: Long = 0L,
    val aspectRatio: String = AspectRatioPreset.LANDSCAPE.name,
    val mimeType: String = "video/mp4",
    val fileSizeBytes: Long = 0L,
    val sha256Hash: String = "",
    val category: String = "General",
    val tags: List<String> = emptyList(),
    val rightsConfirmed: Boolean = false,
    val processingStatus: String = "IMPORTED",
    val publishingStatus: String = "UNPUBLISHED",
    val trimStartMs: Long? = null,
    val trimEndMs: Long? = null,
    val exportPreset: String? = null,
    val sourceUrl: String? = null,
    val notes: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MetadataPackage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val videoId: String = "",
    val platform: String = Platform.YOUTUBE.name,
    val title: String = "",
    val alternateTitles: List<String> = emptyList(),
    val description: String = "",
    val hashtags: List<String> = emptyList(),
    val shortCaption: String = "",
    val longCaption: String = "",
    val tone: String = "Engaging",
    val subjectSummary: String = "",
    val targetAudience: String = "",
    val recommendedCategory: String = "",
    val improvements: List<String> = emptyList(),
    val qualityScore: Long = 0L,
    val titleScore: Long = 0L,
    val descriptionScore: Long = 0L,
    val keywordScore: Long = 0L,
    val audienceScore: Long = 0L,
    val completenessScore: Long = 0L,
    val scoreRationale: String = "",
    val sourceType: String = "USER_AUTHORED",
    val approved: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PublishBatch(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val videoIds: List<String> = emptyList(),
    val platforms: List<String> = emptyList(),
    val state: String = BatchState.READY_FOR_REVIEW.name,
    val approved: Boolean = false,
    val approvedByUid: String? = null,
    val approvedAt: Timestamp? = null,
    val totalJobs: Long = 0L,
    val completedJobs: Long = 0L,
    val failedJobs: Long = 0L,
    val notes: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PublishingJob(
    @DocumentId val id: String = "",
    val userId: String = "",
    val batchId: String = "",
    val videoId: String = "",
    val videoTitle: String = "",
    val platform: String = Platform.YOUTUBE.name,
    val idempotencyKey: String = "",
    val state: String = BatchState.READY_FOR_REVIEW.name,
    val bytesUploaded: Long = 0L,
    val totalBytes: Long = 0L,
    val retryCount: Long = 0L,
    val privacyStatus: String = "unlisted",
    val timezone: String = java.util.TimeZone.getDefault().id,
    val mode: String? = null,
    val remoteId: String? = null,
    val publishedUrl: String? = null,
    val scheduledEpochMs: Long? = null,
    val lastError: String? = null,
    val verifiedAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PlatformConnection(
    @DocumentId val id: String = "",
    val userId: String = "",
    val platform: String = ServiceType.YOUTUBE.name,
    val status: String = ConnectionStatus.DISCONNECTED.name,
    val accountName: String = "",
    val accountId: String? = null,
    val grantedScopes: List<String> = emptyList(),
    val directPostAvailable: Boolean = false,
    val clientConfigured: Boolean = false,
    val lastVerifiedAt: Timestamp? = null,
    val lastError: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AnalyticsSnapshot(
    @DocumentId val id: String = "",
    val userId: String = "",
    val platform: String = Platform.YOUTUBE.name,
    val videoId: String? = null,
    val videoTitle: String? = null,
    val category: String? = null,
    val views: Long = 0L,
    val likes: Long = 0L,
    val comments: Long = 0L,
    val shares: Long = 0L,
    val watchTimeSeconds: Long = 0L,
    val retentionPercent: Double? = null,
    val engagementRate: Double? = null,
    val sourceEndpoint: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ResearchItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val itemType: String = "IDEA",
    val title: String = "",
    val notes: String = "",
    val platforms: List<String> = emptyList(),
    val saved: Boolean = true,
    val targetDateEpochMs: Long? = null,
    val sourceRef: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ImprovementProposal(
    @DocumentId val id: String = "",
    val userId: String = "",
    val problem: String = "",
    val proposedChange: String = "",
    val expectedBenefit: String = "",
    val risks: String = "",
    val testingProcedure: String = "",
    val targetPlatform: String = "ALL",
    val status: String = "PENDING",
    val sourceType: String = "GEMINI_AI_LOGIC",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ActivityLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val action: String = "",
    val category: String = "SYSTEM",
    val detail: String = "",
    val severity: String = "INFO",
    @ServerTimestamp val createdAt: Timestamp? = null
)

fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    val hrs = mins / 60L
    return if (hrs > 0) "%d:%02d:%02d".format(hrs, mins % 60L, secs)
    else "%d:%02d".format(mins, secs)
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> "%.2f GB".format(gb)
        mb >= 1.0 -> "%.1f MB".format(mb)
        kb >= 1.0 -> "%.0f KB".format(kb)
        else -> "$bytes B"
    }
}
