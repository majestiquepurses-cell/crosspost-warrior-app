package com.example.data

import java.net.URI

enum class SourceClassification(val label: String) {
    DIRECT_HTTPS("Direct HTTPS Video"),
    BACKEND_YTDLP("Backend yt-dlp"),
    UNSUPPORTED_DRM("DRM / Blocked"),
    INVALID("Invalid URL")
}

enum class QueueItemStatus(val label: String) {
    QUEUED("Queued"),
    EXTRACTING("Extracting"),
    DOWNLOADING("Downloading"),
    PAUSED("Paused"),
    PROCESSING_FFMPEG("FFmpeg Merge"),
    VERIFYING("Verifying"),
    COMPLETED("Verified"),
    CANCELLED("Cancelled"),
    FAILED("Failed"),
    SKIPPED_DUPLICATE("Duplicate"),
    BACKEND_REQUIRED("Needs Backend")
}

enum class DiscoverySourcePlatform(
    val label: String,
    val liveSupported: Boolean,
    val requiresBackend: Boolean,
    val note: String
) {
    YOUTUBE("YouTube", true, false, "Live via YouTube Data API v3, YouTube OAuth, or yt-dlp backend"),
    REDDIT("Reddit", true, false, "Live public search JSON feed (no scraping of private communities)"),
    GOOGLE_TRENDS("Google Trends", true, false, "Live public daily trending topics RSS feed"),
    TIKTOK("TikTok", false, true, "No public search API; requires TikTok Research API or user-shared links via /backend"),
    INSTAGRAM("Instagram", false, true, "Restricted by Meta; Graph API supports business-owned content only"),
    FACEBOOK("Facebook", false, true, "Restricted by Meta; public video search unavailable without approval"),
    X("X / Twitter", false, true, "Paid X API v2 required for search; paste permitted public links via /backend"),
    PINTEREST("Pinterest", false, true, "Requires Pinterest OAuth app approval for API search"),
    VIMEO("Vimeo", false, true, "Requires Vimeo API token or paste permitted public links via /backend")
}

enum class PublishDateFilter(val label: String, val maxAgeHours: Long?) {
    ANY("Any Time", null),
    LAST_24H("24h", 24L),
    LAST_7D("7 Days", 24L * 7L),
    LAST_30D("30 Days", 24L * 30L)
}

val VIRAL_NICHES = listOf(
    "All", "AI", "Technology", "Motivation", "Business", "Finance",
    "Education", "Gaming", "Sports", "Entertainment", "Comedy", "Facts",
    "Mysteries", "Travel", "Food", "Fitness", "Cars", "Luxury", "DIY", "Tutorials"
)

enum class DiscoveryMode(val label: String) {
    TRENDING("Trending"),
    SEARCH("Search")
}

enum class DiscoverySort(val label: String) {
    VIEWS("Most Viewed"),
    ENGAGEMENT("Engagement %"),
    RECENT("Recent")
}

data class QualityOption(
    val formatId: String,
    val label: String,
    val height: Int,
    val ext: String,
    val filesizeBytes: Long = -1L,
    val hasAudio: Boolean = true
)

data class BackendExtractedInfo(
    val title: String,
    val uploader: String,
    val extractor: String,
    val webpageUrl: String,
    val thumbnailUrl: String?,
    val durationMs: Long,
    val viewCount: Long,
    val likeCount: Long,
    val formats: List<QualityOption>
)

data class BackendHealthInfo(
    val ok: Boolean,
    val version: String = "",
    val ytDlpVersion: String? = null,
    val ffmpegAvailable: Boolean = false,
    val ffmpegVersion: String? = null,
    val authRequired: Boolean = false,
    val authPolicy: String = "UNKNOWN",
    val authVerified: Boolean = false,
    val youtubeApiConfigured: Boolean = false,
    val maxConcurrentJobs: Int = 2,
    val activeJobs: Int = 0,
    val persistentJobDb: Boolean = false,
    val error: String? = null
)

data class BulkQueueItem(
    val id: String,
    val url: String,
    val title: String = "",
    val classification: SourceClassification,
    val sourceLabel: String,
    val formatId: String? = null,
    val qualityLabel: String = "720p MP4",
    val maxHeight: Int = 720,
    val status: QueueItemStatus = QueueItemStatus.QUEUED,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    val statusMessage: String = "Waiting in queue",
    val errorMessage: String? = null,
    val backendJobId: String? = null,
    val duplicateOfTitle: String? = null,
    val verifiedVideoId: String? = null,
    val rightsConfirmed: Boolean = true,
    val thumbnailUrl: String? = null,
    val durationMs: Long = 0L,
    val niche: String = "General",
    val collection: String = "Default",
    val createdAtEpochMs: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = when (status) {
            QueueItemStatus.COMPLETED -> 1f
            QueueItemStatus.DOWNLOADING, QueueItemStatus.PAUSED -> if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
            QueueItemStatus.PROCESSING_FFMPEG -> 0.92f
            QueueItemStatus.VERIFYING -> 0.96f
            else -> 0f
        }
}

data class DiscoveredVideo(
    val id: String,
    val title: String,
    val channelTitle: String,
    val sourceUrl: String,
    val thumbnailUrl: String? = null,
    val durationMs: Long = 0L,
    val viewCount: Long = 0L,
    val likeCount: Long = 0L,
    val commentCount: Long = 0L,
    val engagementRate: Double? = null,
    val publishedAt: String? = null,
    val source: String = "YOUTUBE_DATA_API",
    val country: String = "US",
    val language: String = "en",
    val opportunityScore: Int = 0,
    val opportunityReason: String = "",
    val isDemoData: Boolean = false
)

data class DiscoveryFilter(
    val query: String = "",
    val hashtags: String = "",
    val niche: String = "All",
    val platform: DiscoverySourcePlatform = DiscoverySourcePlatform.YOUTUBE,
    val selectedPlatforms: Set<DiscoverySourcePlatform> = setOf(DiscoverySourcePlatform.YOUTUBE),
    val dateFilter: PublishDateFilter = PublishDateFilter.ANY,
    val country: String = "US",
    val language: String = "en",
    val minViews: Long = 0L,
    val minEngagementPercent: Double = 0.0,
    val sortBy: DiscoverySort = DiscoverySort.VIEWS,
    val mode: DiscoveryMode = DiscoveryMode.TRENDING,
    val demoMode: Boolean = false
)

data class FeatureRegistryEntry(
    val name: String,
    val screen: String,
    val canonicalService: String,
    val status: String,
    val notes: String
)

val CANONICAL_FEATURE_REGISTRY = listOf(
    FeatureRegistryEntry("Dashboard", "DashboardScreen", "CrosspostViewModel", "Implemented & Tested", "Focused summary, active jobs, failed tasks, connections"),
    FeatureRegistryEntry("Multi-Platform Discovery", "ViralDiscoveryScreen", "BackendExtractorClient", "Implemented & Tested", "Live YouTube, Reddit, Google Trends; honest restriction labels for others"),
    FeatureRegistryEntry("Viral Intelligence Engine", "ViralDiscoveryScreen", "ViralIntelligenceEngine", "Implemented & Tested", "Explainable 0–100 score from real views, engagement & recency"),
    FeatureRegistryEntry("Universal Link Downloader", "ImportFromLinkScreen", "VideoLinkDownloader", "Implemented & Tested", "Direct HTTPS on-device + yt-dlp backend quality preview + Android Share"),
    FeatureRegistryEntry("Bulk Download Manager", "BulkDownloadManagerScreen", "V2WorkspaceController", "Implemented & Tested", "Persistent queue, concurrency 1–3, pause/resume/cancel/retry, duplicates"),
    FeatureRegistryEntry("FastAPI Extractor Backend", "IntegrationsScreen", "BackendExtractorClient", "Waiting for Deployment", "Production backend/main.py + Dockerfile + cloudbuild.yaml ready"),
    FeatureRegistryEntry("Content Library", "LibraryScreen", "CrosspostViewModel / MediaInspector", "Implemented & Tested", "Search, filters, bulk actions, SHA-256 duplicate detection"),
    FeatureRegistryEntry("Video Prep & Editor", "VideoEditorScreen", "MediaInspector / ExoPlayer", "Implemented & Tested", "Trim, aspect ratio, export presets (on-device safe remux metadata)"),
    FeatureRegistryEntry("Gemini AI Studio", "AiStudioScreen", "GeminiAiRepository", "Implemented & Tested", "Firebase AI Logic free-tier prioritized + format previews incl. Reels"),
    FeatureRegistryEntry("Gemini Research Assistant", "GeminiResearchAssistantScreen", "GeminiAiRepository", "Implemented & Tested", "Grounded analysis & Q&A using only real retrieved results"),
    FeatureRegistryEntry("Batch Center", "BatchCenterScreen", "PublishingEngine", "Implemented & Tested", "BATCH autonomy, explicit public approval gate always enforced"),
    FeatureRegistryEntry("Publishing Integrations", "IntegrationsScreen", "SocialPlatformApis", "Waiting for Credentials", "YouTube v3, Meta Graph Pages, TikTok Content Posting API"),
    FeatureRegistryEntry("Analytics & Learning", "AnalyticsScreen / ResearchCenterScreen", "CrosspostViewModel", "Implemented & Tested", "Real API metrics only + reviewable improvement proposals")
)

data class ViralAnalysisResult(
    val summary: String,
    val winningHooks: List<String>,
    val emergingNiches: List<String>,
    val recommendedHashtags: List<String>,
    val recommendedKeywords: List<String>,
    val contentStrategy: String,
    val analyzedCount: Int
)

/**
 * Pure Kotlin URL list parser, deduplicator, and honest source classifier.
 */
object BulkUrlParser {

    private val DRM_DOMAINS = setOf(
        "netflix.com", "hulu.com", "disneyplus.com", "max.com", "primevideo.com"
    )

    private val BACKEND_PLATFORM_HOSTS = listOf(
        "youtube.com" to "YouTube",
        "youtu.be" to "YouTube",
        "vimeo.com" to "Vimeo",
        "dailymotion.com" to "Dailymotion",
        "twitch.tv" to "Twitch",
        "tiktok.com" to "TikTok",
        "instagram.com" to "Instagram",
        "facebook.com" to "Facebook",
        "fb.watch" to "Facebook",
        "x.com" to "X / Twitter",
        "twitter.com" to "X / Twitter",
        "reddit.com" to "Reddit",
        "streamable.com" to "Streamable"
    )

    fun parseLines(rawText: String, maxUrls: Int = 50): List<String> {
        val seen = LinkedHashSet<String>()
        rawText.lineSequence()
            .flatMap { it.split(Regex("""[\s,;]+""")).asSequence() }
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .forEach { candidate ->
                if (candidate.startsWith("https://", ignoreCase = true) ||
                    candidate.startsWith("http://", ignoreCase = true)
                ) {
                    if (seen.size < maxUrls) seen.add(candidate)
                }
            }
        return seen.toList()
    }

    fun classifyUrl(rawUrl: String): Pair<SourceClassification, String> {
        val trimmed = rawUrl.trim()
        val syntax = SafeUrlValidator.validateSyntax(trimmed)
        if (!syntax.valid) {
            return SourceClassification.INVALID to (syntax.error ?: "Invalid HTTPS URL")
        }
        val uri = try { URI(trimmed) } catch (_: Exception) {
            return SourceClassification.INVALID to "Malformed URL"
        }
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return SourceClassification.INVALID to "Missing host"

        if (DRM_DOMAINS.any { host == dOrSub(it) || host.endsWith(".$it") }) {
            return SourceClassification.UNSUPPORTED_DRM to "DRM-Protected (Blocked)"
        }
        if (SafeUrlValidator.hasAllowedVideoExtension(trimmed)) {
            return SourceClassification.DIRECT_HTTPS to "Direct HTTPS File"
        }
        BACKEND_PLATFORM_HOSTS.firstOrNull { (domain, _) ->
            host == domain || host.endsWith(".$domain")
        }?.let { (_, label) ->
            return SourceClassification.BACKEND_YTDLP to "$label (via yt-dlp backend)"
        }
        return SourceClassification.DIRECT_HTTPS to "HTTPS Stream / Check MIME"
    }

    private fun dOrSub(domain: String) = domain

    fun computeOverallProgress(items: List<BulkQueueItem>): Float {
        if (items.isEmpty()) return 0f
        val active = items.filterNot { it.status == QueueItemStatus.CANCELLED }
        if (active.isEmpty()) return 0f
        return (active.sumOf { it.progressFraction.toDouble() } / active.size.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    fun filterAndSortDiscovered(items: List<DiscoveredVideo>, filter: DiscoveryFilter): List<DiscoveredVideo> {
        val nowMs = System.currentTimeMillis()
        val maxAgeMs = filter.dateFilter.maxAgeHours?.let { it * 3600_000L }
        return items
            .filter { item ->
                val matchesViews = item.viewCount >= filter.minViews
                val matchesEng = filter.minEngagementPercent <= 0.0 ||
                    (item.engagementRate ?: 0.0) >= filter.minEngagementPercent
                val matchesDate = if (maxAgeMs == null || item.publishedAt.isNullOrBlank()) {
                    true
                } else {
                    val pubMs = parseIsoTimestampMs(item.publishedAt)
                    pubMs == null || (nowMs - pubMs) <= maxAgeMs
                }
                matchesViews && matchesEng && matchesDate
            }
            .let { list ->
                when (filter.sortBy) {
                    DiscoverySort.VIEWS -> list.sortedByDescending { it.viewCount }
                    DiscoverySort.ENGAGEMENT -> list.sortedByDescending { it.engagementRate ?: -1.0 }
                    DiscoverySort.RECENT -> list.sortedByDescending { it.publishedAt.orEmpty() }
                }
            }
    }

    fun parseIsoTimestampMs(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        return runCatching { java.time.Instant.parse(raw.trim()).toEpochMilli() }.getOrNull()
    }

    fun formatCompactCount(count: Long): String = when {
        count >= 1_000_000_000L -> "%.1fB".format(count / 1_000_000_000.0)
        count >= 1_000_000L -> "%.1fM".format(count / 1_000_000.0)
        count >= 1_000L -> "%.1fK".format(count / 1_000.0)
        count > 0L -> count.toString()
        else -> "—"
    }

    fun parseIso8601DurationMs(iso: String?): Long {
        if (iso.isNullOrBlank()) return 0L
        val m = Regex("""PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?""").matchEntire(iso.trim()) ?: return 0L
        val h = m.groupValues[1].toLongOrNull() ?: 0L
        val min = m.groupValues[2].toLongOrNull() ?: 0L
        val sec = m.groupValues[3].toLongOrNull() ?: 0L
        return ((h * 3600L) + (min * 60L) + sec) * 1000L
    }
}

/**
 * Deterministic, explainable Viral Opportunity Score engine.
 * Computes 0–100 scores purely from real retrieved fields (views, engagement, recency, source).
 * Never guarantees virality or fabricates missing metrics.
 */
object ViralIntelligenceEngine {
    fun scoreVideo(video: DiscoveredVideo, nowMs: Long = System.currentTimeMillis()): DiscoveredVideo {
        val reasons = mutableListOf<String>()
        var score = 0

        // 1. Real reach / attention (0–35 pts)
        val viewPts = when {
            video.viewCount >= 1_000_000L -> { reasons += "High reach (1M+ views)"; 35 }
            video.viewCount >= 250_000L -> { reasons += "Strong reach (250K+ views)"; 28 }
            video.viewCount >= 50_000L -> { reasons += "Solid traction (50K+ views)"; 21 }
            video.viewCount >= 5_000L -> { reasons += "Growing audience (5K+ views)"; 14 }
            video.viewCount > 0L -> { reasons += "Early traction"; 8 }
            else -> { reasons += "Views unavailable"; 0 }
        }
        score += viewPts

        // 2. Engagement rate where real like/comment data exists (0–35 pts)
        val eng = video.engagementRate
        val engPts = when {
            eng == null -> 10 // neutral baseline when platform omits engagement
            eng >= 8.0 -> { reasons += "Exceptional engagement (%.1f%%)".format(eng); 35 }
            eng >= 4.0 -> { reasons += "Strong engagement (%.1f%%)".format(eng); 27 }
            eng >= 2.0 -> { reasons += "Healthy engagement (%.1f%%)".format(eng); 19 }
            eng > 0.0 -> { reasons += "Moderate engagement (%.1f%%)".format(eng); 11 }
            else -> 0
        }
        score += engPts

        // 3. Recency / freshness bonus (0–30 pts)
        val pubMs = BulkUrlParser.parseIsoTimestampMs(video.publishedAt)
        val recencyPts = if (pubMs != null) {
            val ageHours = ((nowMs - pubMs) / 3600_000L).coerceAtLeast(0L)
            when {
                ageHours <= 24L -> { reasons += "Published <24h ago"; 30 }
                ageHours <= 72L -> { reasons += "Published <3d ago"; 24 }
                ageHours <= 24L * 7L -> { reasons += "Published this week"; 18 }
                ageHours <= 24L * 30L -> { reasons += "Published this month"; 12 }
                else -> { reasons += "Evergreen / older"; 6 }
            }
        } else {
            10
        }
        score += recencyPts

        val finalScore = score.coerceIn(0, 100)
        val explanation = if (reasons.isEmpty()) "Insufficient real metrics to score." else reasons.joinToString(" · ")
        return video.copy(opportunityScore = finalScore, opportunityReason = explanation)
    }

    fun scoreAll(items: List<DiscoveredVideo>, nowMs: Long = System.currentTimeMillis()): List<DiscoveredVideo> =
        items.map { scoreVideo(it, nowMs) }
}

/**
 * Explicitly labeled DEMO DATA catalog so users can explore Discovery filters, sorting,
 * multi-platform selection, niches, and hashtags before connecting every external API.
 * Every record sets isDemoData = true and must always be badged as DEMO DATA in the UI.
 */
object DemoDataCatalog {
    fun sampleResults(filter: DiscoveryFilter): List<DiscoveredVideo> {
        val now = System.currentTimeMillis()
        val iso = { hoursAgo: Long -> java.time.Instant.ofEpochMilli(now - hoursAgo * 3600_000L).toString() }
        val all = listOf(
            DiscoveredVideo(
                id = "demo_yt_1",
                title = "[DEMO] 5 AI Automation Workflows Saving Creators 10 Hours/Week",
                channelTitle = "Demo Creator Lab (YouTube)",
                sourceUrl = "https://example.com/demo/yt-1",
                durationMs = 420_000L,
                viewCount = 485_000L,
                likeCount = 29_100L,
                commentCount = 2_450L,
                engagementRate = 6.5,
                publishedAt = iso(14),
                source = "DEMO_YOUTUBE",
                country = filter.country,
                language = filter.language,
                isDemoData = true
            ),
            DiscoveredVideo(
                id = "demo_rd_1",
                title = "[DEMO] Short-Form Hook Structures That Hold 70%+ Retention",
                channelTitle = "r/CreatorStrategy (Reddit)",
                sourceUrl = "https://example.com/demo/rd-1",
                durationMs = 0L,
                viewCount = 12_400L,
                likeCount = 12_400L,
                commentCount = 910L,
                engagementRate = 7.3,
                publishedAt = iso(36),
                source = "DEMO_REDDIT",
                country = filter.country,
                language = filter.language,
                isDemoData = true
            ),
            DiscoveredVideo(
                id = "demo_gt_1",
                title = "[DEMO] Mobile Video Editing Presets — Rising Search Topic",
                channelTitle = "Google Trends Demo (${filter.country})",
                sourceUrl = "https://example.com/demo/gt-1",
                durationMs = 0L,
                viewCount = 200_000L,
                publishedAt = iso(6),
                source = "DEMO_GOOGLE_TRENDS",
                country = filter.country,
                language = filter.language,
                isDemoData = true
            ),
            DiscoveredVideo(
                id = "demo_vm_1",
                title = "[DEMO] Cinematic Vertical Framing Guide for Smartphone Filmmakers",
                channelTitle = "Demo Studio (Vimeo)",
                sourceUrl = "https://example.com/demo/vm-1",
                durationMs = 310_000L,
                viewCount = 94_000L,
                likeCount = 4_800L,
                commentCount = 320L,
                engagementRate = 5.4,
                publishedAt = iso(96),
                source = "DEMO_VIMEO",
                country = filter.country,
                language = filter.language,
                isDemoData = true
            ),
            DiscoveredVideo(
                id = "demo_x_1",
                title = "[DEMO] #CreatorEconomy Thread: Posting Cadence vs Watch Time",
                channelTitle = "@demo_analytics (X)",
                sourceUrl = "https://example.com/demo/x-1",
                durationMs = 0L,
                viewCount = 68_000L,
                likeCount = 3_100L,
                commentCount = 410L,
                engagementRate = 5.2,
                publishedAt = iso(20),
                source = "DEMO_X",
                country = filter.country,
                language = filter.language,
                isDemoData = true
            )
        )
        val platformFilter = if (filter.selectedPlatforms.isEmpty()) setOf(filter.platform) else filter.selectedPlatforms
        val matching = all.filter { item ->
            val srcPlat = when {
                item.source.contains("YOUTUBE") -> DiscoverySourcePlatform.YOUTUBE
                item.source.contains("REDDIT") -> DiscoverySourcePlatform.REDDIT
                item.source.contains("GOOGLE_TRENDS") -> DiscoverySourcePlatform.GOOGLE_TRENDS
                item.source.contains("VIMEO") -> DiscoverySourcePlatform.VIMEO
                item.source.contains("X") -> DiscoverySourcePlatform.X
                else -> DiscoverySourcePlatform.YOUTUBE
            }
            val platOk = srcPlat in platformFilter
            val kw = filter.query.trim()
            val kwOk = kw.isBlank() || item.title.contains(kw, ignoreCase = true) || item.channelTitle.contains(kw, ignoreCase = true)
            platOk && kwOk
        }
        val effective = if (matching.isNotEmpty()) matching else all
        return BulkUrlParser.filterAndSortDiscovered(ViralIntelligenceEngine.scoreAll(effective), filter)
    }
}

