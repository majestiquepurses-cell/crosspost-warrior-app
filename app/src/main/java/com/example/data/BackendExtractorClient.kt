package com.example.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class BackendJobStatus(
    val jobId: String,
    val status: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val filename: String,
    val message: String,
    val error: String?
)

/**
 * Real HTTP client for:
 * 1. Companion yt-dlp + FFmpeg backend (/health, /api/extract, /api/download, /api/jobs, /api/discover)
 * 2. Official YouTube Data API v3 viral discovery (mostPopular charts & keyword search with stats)
 *
 * Zero mocked results. When credentials or backend URL are missing, callers receive clear, honest errors.
 */
class BackendExtractorClient(
    private val appContext: Context,
    private val tokenVault: SecureTokenVault
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val activeCall = AtomicReference<Call?>(null)

    private val safePinnedDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            SafeUrlValidator.resolveAndValidateAddresses(hostname).getOrElse { err ->
                throw UnknownHostException(err.message ?: "Blocked host '$hostname'.")
            }
    }

    private val http: OkHttpClient = OkHttpClient.Builder()
        .dns(safePinnedDns)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    fun cancelActiveTransfer() {
        activeCall.getAndSet(null)?.cancel()
    }

    private suspend fun requireBackendBaseUrl(): Result<String> {
        val raw = tokenVault.getBackendUrl()
            ?: return Result.failure(
                IllegalStateException("Extractor Not Configured (optional). Direct HTTPS downloads work natively without it.")
            )
        val check = SafeUrlValidator.validateSyntax(raw)
        if (!check.valid) {
            return Result.failure(SecurityException("Backend URL rejected: ${check.error}"))
        }
        return Result.success(raw.trimEnd('/'))
    }

    private suspend fun applyAuthIfConfigured(builder: Request.Builder): Request.Builder {
        tokenVault.getBackendApiKey()?.let { key ->
            builder.header("Authorization", "Bearer $key")
        }
        return builder
    }

    suspend fun checkHealth(overrideBaseUrl: String? = null, overrideApiKey: String? = null): BackendHealthInfo =
        withContext(Dispatchers.IO) {
            val base = (overrideBaseUrl?.trim()?.trimEnd('/') ?: tokenVault.getBackendUrl())
                ?: return@withContext BackendHealthInfo(ok = false, error = "Extractor Not Configured")
            if (base.contains("ais-dev-", ignoreCase = true) || base.contains("ais-pre-", ignoreCase = true)) {
                return@withContext BackendHealthInfo(
                    ok = false,
                    error = "Do not enter the Google AI Studio preview URL. Deploy /backend to Cloud Run and paste that HTTPS URL."
                )
            }
            val check = SafeUrlValidator.validateSyntax(base)
            if (!check.valid) {
                return@withContext BackendHealthInfo(ok = false, error = check.error ?: "Invalid backend URL.")
            }
            try {
                val reqBuilder = Request.Builder().url("$base/health").get()
                val key = overrideApiKey?.trim()?.takeIf { it.isNotBlank() } ?: tokenVault.getBackendApiKey()
                if (!key.isNullOrBlank()) reqBuilder.header("Authorization", "Bearer $key")
                http.newCall(reqBuilder.build()).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext BackendHealthInfo(ok = false, error = "Backend HTTP ${resp.code}: ${body.take(180)}")
                    }
                    val json = JSONObject(body)
                    val authRequired = json.optBoolean("authRequired", false)
                    var authVerified = !authRequired && json.optString("authPolicy") == "LOCAL_OPEN_OPT_IN"
                    var authError: String? = null

                    if (authRequired) {
                        val authResp = verifyAuthCheck(base, key)
                        authVerified = authResp.first
                        if (!authResp.first) authError = authResp.second
                    }

                    BackendHealthInfo(
                        ok = json.optBoolean("ok", false) && (authVerified || !authRequired),
                        version = json.optString("version", ""),
                        ytDlpVersion = json.optString("ytDlpVersion").takeIf { it.isNotBlank() && it != "null" },
                        ffmpegAvailable = json.optBoolean("ffmpegAvailable", false),
                        ffmpegVersion = json.optString("ffmpegVersion").takeIf { it.isNotBlank() && it != "null" },
                        authRequired = authRequired,
                        authPolicy = json.optString("authPolicy", "UNKNOWN"),
                        authVerified = authVerified,
                        youtubeApiConfigured = json.optBoolean("youtubeApiConfigured", false),
                        maxConcurrentJobs = json.optInt("maxConcurrentJobs", 2),
                        activeJobs = json.optInt("activeJobs", 0),
                        persistentJobDb = json.optBoolean("persistentJobDb", false),
                        error = authError
                    )
                }
            } catch (e: Exception) {
                BackendHealthInfo(ok = false, error = e.localizedMessage ?: "Unable to reach backend.")
            }
        }

    private fun verifyAuthCheck(base: String, apiKey: String?): Pair<Boolean, String?> {
        return try {
            val req = Request.Builder().url("$base/api/auth-check").apply {
                if (!apiKey.isNullOrBlank()) header("Authorization", "Bearer $apiKey")
            }.get().build()
            http.newCall(req).execute().use { resp ->
                when (resp.code) {
                    in 200..299 -> true to null
                    401 -> false to "Authentication required: Bearer API key missing."
                    403 -> false to "Authentication rejected (403): Bearer API key does not match EXTRACTOR_API_KEY."
                    503 -> false to "Server misconfigured: EXTRACTOR_API_KEY is not set on Cloud Run."
                    else -> false to "Auth check returned HTTP ${resp.code}."
                }
            }
        } catch (e: Exception) {
            false to (e.localizedMessage ?: "Auth check failed.")
        }
    }

    suspend fun extractMetadata(targetUrl: String): Result<BackendExtractedInfo> = withContext(Dispatchers.IO) {
        val base = requireBackendBaseUrl().getOrElse { return@withContext Result.failure(it) }
        try {
            val payload = JSONObject().put("url", targetUrl.trim()).toString()
            val req = applyAuthIfConfigured(
                Request.Builder()
                    .url("$base/api/extract")
                    .post(payload.toRequestBody(jsonMedia))
            ).build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val detail = try { JSONObject(body).optString("detail") } catch (_: Exception) { body.take(220) }
                    return@withContext Result.failure(IllegalStateException(detail.ifBlank { "Backend extract HTTP ${resp.code}" }))
                }
                val json = JSONObject(body)
                val fmtArr = json.optJSONArray("formats")
                val formats = List(fmtArr?.length() ?: 0) { idx ->
                    val f = fmtArr!!.getJSONObject(idx)
                    QualityOption(
                        formatId = f.optString("formatId"),
                        label = f.optString("label"),
                        height = f.optInt("height"),
                        ext = f.optString("ext", "mp4"),
                        filesizeBytes = f.optLong("filesizeBytes", -1L),
                        hasAudio = f.optBoolean("hasAudio", true)
                    )
                }
                Result.success(
                    BackendExtractedInfo(
                        title = json.optString("title", "Untitled Video"),
                        uploader = json.optString("uploader", ""),
                        extractor = json.optString("extractor", "yt-dlp"),
                        webpageUrl = json.optString("webpageUrl", targetUrl),
                        thumbnailUrl = json.optString("thumbnailUrl").takeIf { it.isNotBlank() },
                        durationMs = json.optLong("durationMs", 0L),
                        viewCount = json.optLong("viewCount", 0L),
                        likeCount = json.optLong("likeCount", 0L),
                        formats = formats
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun startDownloadJob(targetUrl: String, formatId: String?, maxHeight: Int = 720): Result<String> =
        withContext(Dispatchers.IO) {
            val base = requireBackendBaseUrl().getOrElse { return@withContext Result.failure(it) }
            try {
                val payload = JSONObject().apply {
                    put("url", targetUrl.trim())
                    if (!formatId.isNullOrBlank()) put("formatId", formatId)
                    put("maxHeight", maxHeight.coerceIn(144, 2160))
                }.toString()
                val req = applyAuthIfConfigured(
                    Request.Builder()
                        .url("$base/api/download")
                        .post(payload.toRequestBody(jsonMedia))
                ).build()
                http.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val detail = try { JSONObject(body).optString("detail") } catch (_: Exception) { body.take(220) }
                        return@withContext Result.failure(IllegalStateException(detail.ifBlank { "Queue failed HTTP ${resp.code}" }))
                    }
                    val jobId = JSONObject(body).optString("jobId")
                    if (jobId.isBlank()) Result.failure(IllegalStateException("Backend did not return a jobId."))
                    else Result.success(jobId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun pollJobStatus(jobId: String): Result<BackendJobStatus> = withContext(Dispatchers.IO) {
        val base = requireBackendBaseUrl().getOrElse { return@withContext Result.failure(it) }
        try {
            val req = applyAuthIfConfigured(
                Request.Builder().url("$base/api/jobs/$jobId").get()
            ).build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Job status HTTP ${resp.code}"))
                }
                val j = JSONObject(body)
                Result.success(
                    BackendJobStatus(
                        jobId = j.optString("jobId", jobId),
                        status = j.optString("status", "UNKNOWN"),
                        bytesDownloaded = j.optLong("bytesDownloaded", 0L),
                        totalBytes = j.optLong("totalBytes", -1L),
                        speedBytesPerSec = j.optLong("speedBytesPerSec", 0L),
                        filename = j.optString("filename", "video.mp4"),
                        message = j.optString("message", ""),
                        error = j.optString("error").takeIf { it.isNotBlank() && it != "null" }
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun cancelBackendJob(jobId: String) = withContext(Dispatchers.IO) {
        val base = tokenVault.getBackendUrl() ?: return@withContext
        try {
            val req = applyAuthIfConfigured(
                Request.Builder().url("$base/api/jobs/$jobId").delete()
            ).build()
            http.newCall(req).execute().close()
        } catch (_: Exception) { /* Best-effort server cleanup */ }
    }

    /**
     * Streams the verified MP4 produced by the companion backend into app-scoped Movies/downloads
     * using HTTP Range resume when a partial file already exists.
     */
    suspend fun fetchBackendJobFile(
        jobId: String,
        targetDir: File,
        desiredFilename: String,
        onProgress: (Long, Long, Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val base = requireBackendBaseUrl().getOrElse { return@withContext Result.failure(it) }
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(jobId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(20)
        val partFile = File(targetDir, "bk_${hash}.part")
        var existingBytes = if (partFile.exists()) partFile.length() else 0L

        try {
            val reqBuilder = Request.Builder().url("$base/api/jobs/$jobId/file").get()
            if (existingBytes > 0L) reqBuilder.header("Range", "bytes=$existingBytes-")
            applyAuthIfConfigured(reqBuilder)
            val call = http.newCall(reqBuilder.build())
            activeCall.set(call)

            call.execute().use { resp ->
                if (resp.code == 416 && existingBytes > 0L) {
                    partFile.delete()
                    existingBytes = 0L
                    return@withContext Result.failure(IllegalStateException("Saved partial chunk invalid; tap Retry."))
                }
                if (!resp.isSuccessful && resp.code != 206) {
                    return@withContext Result.failure(IllegalStateException("File transfer HTTP ${resp.code}"))
                }
                val appending = resp.code == 206 && existingBytes > 0L
                if (!appending) existingBytes = 0L

                val body = resp.body ?: return@withContext Result.failure(IllegalStateException("Empty backend file response."))
                val totalBytes = resp.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                    ?: body.contentLength()
                var written = existingBytes
                val buf = ByteArray(32 * 1024)
                val startMs = System.currentTimeMillis()
                var lastReport = startMs
                var sessionBytes = 0L

                FileOutputStream(partFile, appending).use { out ->
                    val input = body.byteStream()
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n == -1) break
                        out.write(buf, 0, n)
                        written += n
                        sessionBytes += n
                        val now = System.currentTimeMillis()
                        if (now - lastReport >= 180L) {
                            val sec = ((now - startMs) / 1000.0).coerceAtLeast(0.1)
                            onProgress(written, totalBytes, (sessionBytes / sec).toLong())
                            lastReport = now
                        }
                    }
                    out.flush()
                }

                val safeName = SafeUrlValidator.sanitizeFilename(desiredFilename, "mp4")
                var finalFile = File(targetDir, safeName)
                if (finalFile.exists()) {
                    val stem = safeName.substringBeforeLast('.')
                    finalFile = File(targetDir, "${stem}_${System.currentTimeMillis()}.mp4")
                }
                val baseCanonical = targetDir.canonicalPath
                if (!finalFile.canonicalPath.startsWith(baseCanonical + File.separator)) {
                    partFile.delete()
                    return@withContext Result.failure(SecurityException("Path confinement check failed."))
                }
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                Result.success(finalFile)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            activeCall.set(null)
        }
    }

    /**
     * Centralized Multi-Platform Discovery using real public APIs/feeds only:
     * - YouTube: Official YouTube Data API v3 (API key or OAuth), fallback to yt-dlp backend
     * - Reddit: Official public search JSON feed (no private community scraping)
     * - Google Trends: Official public daily trending RSS feed
     * - Other platforms: Honestly report API/platform restrictions (never invent results)
     */
    suspend fun discoverViralVideos(filter: DiscoveryFilter): Result<Pair<String, List<DiscoveredVideo>>> =
        withContext(Dispatchers.IO) {
            val hashtagTerms = filter.hashtags
                .split(Regex("""[\s,]+"""))
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .joinToString(" ") { if (it.startsWith("#")) it else "#$it" }
            val effectiveQuery = listOf(
                filter.niche.takeIf { it != "All" && it.isNotBlank() },
                filter.query.trim().takeIf { it.isNotBlank() },
                hashtagTerms.takeIf { it.isNotBlank() }
            ).filterNotNull().joinToString(" ")
            val effectiveFilter = if (effectiveQuery.isNotBlank()) {
                filter.copy(query = effectiveQuery, mode = DiscoveryMode.SEARCH)
            } else filter

            when (filter.platform) {
                DiscoverySourcePlatform.REDDIT -> {
                    val redditToken = tokenVault.getIntegrationField("reddit", "access_token")
                    if (!redditToken.isNullOrBlank()) {
                        val oauthRes = fetchFromRedditOAuth(effectiveFilter, redditToken)
                        if (oauthRes.isSuccess) return@withContext oauthRes
                    }
                    return@withContext fetchFromRedditPublic(effectiveFilter)
                }
                DiscoverySourcePlatform.GOOGLE_TRENDS -> return@withContext fetchFromGoogleTrendsRss(effectiveFilter)
                DiscoverySourcePlatform.VIMEO -> {
                    val token = tokenVault.getIntegrationField("vimeo", "access_token")
                        ?: return@withContext Result.failure(
                            IllegalStateException("Vimeo API is not connected. Add a Vimeo Personal Access Token in Integrations.")
                        )
                    return@withContext fetchFromVimeoApi(effectiveFilter, token)
                }
                DiscoverySourcePlatform.X -> {
                    val token = tokenVault.getIntegrationField("x", "bearer_token")
                        ?: return@withContext Result.failure(
                            IllegalStateException("X API is not connected. Add an X API v2 Bearer Token (Basic/Pro tier) in Integrations.")
                        )
                    return@withContext fetchFromXApi(effectiveFilter, token)
                }
                DiscoverySourcePlatform.PINTEREST -> {
                    val token = tokenVault.getIntegrationField("pinterest", "access_token")
                        ?: return@withContext Result.failure(
                            IllegalStateException("Pinterest API is not connected. Connect Pinterest OAuth or enter an Access Token in Integrations.")
                        )
                    return@withContext fetchFromPinterestApi(effectiveFilter, token)
                }
                DiscoverySourcePlatform.YOUTUBE -> {
                    val ytApiKey = tokenVault.getYouTubeDataApiKey()
                    val ytOAuth = tokenVault.getAccessToken(ServiceType.YOUTUBE)
                    if (!ytApiKey.isNullOrBlank() || !ytOAuth.isNullOrBlank()) {
                        val ytResult = fetchFromYouTubeDataApi(effectiveFilter, ytApiKey, ytOAuth)
                        if (ytResult.isSuccess) {
                            val (src, items) = ytResult.getOrThrow()
                            return@withContext Result.success(src to ViralIntelligenceEngine.scoreAll(items))
                        }
                        if (tokenVault.getBackendUrl().isNullOrBlank()) return@withContext ytResult
                    }
                    val backendUrl = tokenVault.getBackendUrl()
                    if (!backendUrl.isNullOrBlank()) {
                        val query = effectiveFilter.query.trim().ifBlank { "trending ${effectiveFilter.country}" }
                        return@withContext discoverViaBackend(backendUrl.trimEnd('/'), query, effectiveFilter)
                            .map { (src, items) -> src to ViralIntelligenceEngine.scoreAll(items) }
                    }
                    Result.failure(
                        IllegalStateException(
                            "YouTube is not connected. Add a YouTube Data API key (or OAuth) in Integrations, try Reddit / Google Trends zero-key discovery, or turn on Demo Mode."
                        )
                    )
                }
                else -> Result.failure(
                    IllegalStateException("${filter.platform.label}: ${filter.platform.note}")
                )
            }
        }

    data class MultiPlatformDiscoveryResult(
        val items: List<DiscoveredVideo>,
        val sourcesSucceeded: List<String>,
        val platformErrors: Map<DiscoverySourcePlatform, String>
    )

    suspend fun discoverMultiPlatform(filter: DiscoveryFilter): MultiPlatformDiscoveryResult =
        withContext(Dispatchers.IO) {
            val targets = filter.selectedPlatforms.ifEmpty { setOf(filter.platform) }
            val combined = mutableListOf<DiscoveredVideo>()
            val succeeded = mutableListOf<String>()
            val errors = linkedMapOf<DiscoverySourcePlatform, String>()

            for (plat in targets) {
                val res = discoverViralVideos(filter.copy(platform = plat))
                res.onSuccess { (srcLabel, items) ->
                    succeeded += srcLabel
                    combined += items
                }.onFailure { err ->
                    errors[plat] = err.localizedMessage ?: "Unavailable"
                }
            }
            MultiPlatformDiscoveryResult(
                items = ViralIntelligenceEngine.scoreAll(combined),
                sourcesSucceeded = succeeded.distinct(),
                platformErrors = errors
            )
        }

    private fun fetchFromRedditOAuth(filter: DiscoveryFilter, token: String): Result<Pair<String, List<DiscoveredVideo>>> {
        return try {
            val q = URLEncoder.encode(filter.query.trim().ifBlank { "viral videos" }, "UTF-8")
            val tParam = when (filter.dateFilter) {
                PublishDateFilter.LAST_24H -> "day"
                PublishDateFilter.LAST_7D -> "week"
                PublishDateFilter.LAST_30D -> "month"
                PublishDateFilter.ANY -> "month"
            }
            val url = "https://oauth.reddit.com/search?q=$q&sort=top&t=$tParam&limit=18&raw_json=1"
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("User-Agent", "android:com.aistudio.crosspostwarrior:v2.1 (content research)")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("Reddit OAuth HTTP ${resp.code}"))
                }
                val body = resp.body?.string().orEmpty()
                parseRedditListingJson(body, filter, "Reddit OAuth API")
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun fetchFromVimeoApi(filter: DiscoveryFilter, token: String): Result<Pair<String, List<DiscoveredVideo>>> {
        return try {
            val q = URLEncoder.encode(filter.query.trim().ifBlank { "trending" }, "UTF-8")
            val sort = if (filter.sortBy == DiscoverySort.RECENT) "date" else "plays"
            val url = "https://api.vimeo.com/videos?query=$q&sort=$sort&direction=desc&per_page=15"
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.vimeo.*+json;version=3.4")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("Vimeo API HTTP ${resp.code}: ${body.take(180)}"))
                }
                val data = JSONObject(body).optJSONArray("data")
                val list = mutableListOf<DiscoveredVideo>()
                for (i in 0 until (data?.length() ?: 0)) {
                    val o = data!!.getJSONObject(i)
                    val id = o.optString("uri").substringAfterLast('/')
                    val stats = o.optJSONObject("stats")
                    val plays = stats?.optLong("plays", 0L) ?: 0L
                    val meta = o.optJSONObject("metadata")?.optJSONObject("connections")
                    val likes = meta?.optJSONObject("likes")?.optLong("total", 0L) ?: 0L
                    val comments = meta?.optJSONObject("comments")?.optLong("total", 0L) ?: 0L
                    val eng = if (plays > 0L && (likes > 0L || comments > 0L)) ((likes + comments).toDouble() / plays.toDouble()) * 100.0 else null
                    val thumbArr = o.optJSONObject("pictures")?.optJSONArray("sizes")
                    val thumb = if (thumbArr != null && thumbArr.length() > 0) thumbArr.getJSONObject(thumbArr.length() - 1).optString("link") else null
                    list += DiscoveredVideo(
                        id = "vm_$id",
                        title = o.optString("name", "Vimeo Video"),
                        channelTitle = o.optJSONObject("user")?.optString("name", "Vimeo Creator").orEmpty(),
                        sourceUrl = o.optString("link", "https://vimeo.com/$id"),
                        thumbnailUrl = thumb?.takeIf { it.startsWith("https://") },
                        durationMs = o.optLong("duration", 0L) * 1000L,
                        viewCount = plays,
                        likeCount = likes,
                        commentCount = comments,
                        engagementRate = eng,
                        publishedAt = o.optString("created_time").takeIf { it.isNotBlank() },
                        source = "VIMEO_API",
                        country = filter.country,
                        language = filter.language
                    )
                }
                Result.success("Vimeo API v3.4" to ViralIntelligenceEngine.scoreAll(list))
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Vimeo discovery error: ${e.localizedMessage}"))
        }
    }

    private fun fetchFromXApi(filter: DiscoveryFilter, token: String): Result<Pair<String, List<DiscoveredVideo>>> {
        return try {
            val q = URLEncoder.encode(filter.query.trim().ifBlank { "video creator" }, "UTF-8")
            val url = "https://api.x.com/2/tweets/search/recent?query=$q%20-is:retweet&max_results=15&tweet.fields=created_at,public_metrics,lang"
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code == 403) {
                    return Result.failure(IllegalStateException("X API Free tier does not include search access (HTTP 403). Upgrade to Basic/Pro tier."))
                }
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("X API HTTP ${resp.code}: ${body.take(180)}"))
                }
                val data = JSONObject(body).optJSONArray("data")
                val list = mutableListOf<DiscoveredVideo>()
                for (i in 0 until (data?.length() ?: 0)) {
                    val o = data!!.getJSONObject(i)
                    val id = o.optString("id")
                    val m = o.optJSONObject("public_metrics")
                    val likes = m?.optLong("like_count", 0L) ?: 0L
                    val replies = m?.optLong("reply_count", 0L) ?: 0L
                    val retweets = m?.optLong("retweet_count", 0L) ?: 0L
                    val impressions = m?.optLong("impression_count", 0L) ?: 0L
                    val eng = if (impressions > 0L) ((likes + replies + retweets).toDouble() / impressions.toDouble()) * 100.0 else null
                    list += DiscoveredVideo(
                        id = "x_$id",
                        title = o.optString("text", "").take(140),
                        channelTitle = "X Post",
                        sourceUrl = "https://x.com/i/web/status/$id",
                        viewCount = impressions.coerceAtLeast(likes + retweets),
                        likeCount = likes,
                        commentCount = replies,
                        engagementRate = eng,
                        publishedAt = o.optString("created_at").takeIf { it.isNotBlank() },
                        source = "X_API_V2",
                        country = filter.country,
                        language = o.optString("lang", filter.language)
                    )
                }
                Result.success("X API v2" to ViralIntelligenceEngine.scoreAll(list))
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("X discovery error: ${e.localizedMessage}"))
        }
    }

    private fun fetchFromPinterestApi(filter: DiscoveryFilter, token: String): Result<Pair<String, List<DiscoveredVideo>>> {
        return try {
            val q = URLEncoder.encode(filter.query.trim().ifBlank { "creator ideas" }, "UTF-8")
            val url = "https://api.pinterest.com/v5/search/pins?query=$q&page_size=15"
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code == 403 || resp.code == 401) {
                    return Result.failure(IllegalStateException("Pinterest API denied (${resp.code}). Confirm Standard app approval and pins:read scope."))
                }
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("Pinterest API HTTP ${resp.code}"))
                }
                val items = JSONObject(body).optJSONArray("items")
                val list = mutableListOf<DiscoveredVideo>()
                for (i in 0 until (items?.length() ?: 0)) {
                    val o = items!!.getJSONObject(i)
                    val id = o.optString("id")
                    val thumb = o.optJSONObject("media")?.optJSONObject("images")?.optJSONObject("600x")?.optString("url")
                    list += DiscoveredVideo(
                        id = "pin_$id",
                        title = o.optString("title").ifBlank { o.optString("description").take(100) }.ifBlank { "Pinterest Pin" },
                        channelTitle = "Pinterest",
                        sourceUrl = o.optString("link").ifBlank { "https://www.pinterest.com/pin/$id/" },
                        thumbnailUrl = thumb?.takeIf { it.startsWith("https://") },
                        publishedAt = o.optString("created_at").takeIf { it.isNotBlank() },
                        source = "PINTEREST_API_V5",
                        country = filter.country,
                        language = filter.language
                    )
                }
                Result.success("Pinterest API v5" to ViralIntelligenceEngine.scoreAll(list))
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Pinterest discovery error: ${e.localizedMessage}"))
        }
    }

    private fun parseRedditListingJson(body: String, filter: DiscoveryFilter, label: String): Result<Pair<String, List<DiscoveredVideo>>> {
        val children = JSONObject(body).optJSONObject("data")?.optJSONArray("children")
        val list = mutableListOf<DiscoveredVideo>()
        for (i in 0 until (children?.length() ?: 0)) {
            val d = children!!.getJSONObject(i).optJSONObject("data") ?: continue
            val title = d.optString("title").trim()
            if (title.isBlank()) continue
            val permalink = d.optString("permalink")
            val postUrl = if (permalink.startsWith("/")) "https://www.reddit.com$permalink" else d.optString("url")
            val ups = d.optLong("ups", 0L).coerceAtLeast(0L)
            val comments = d.optLong("num_comments", 0L).coerceAtLeast(0L)
            val createdUtc = d.optLong("created_utc", 0L)
            val publishedIso = if (createdUtc > 0L) java.time.Instant.ofEpochSecond(createdUtc).toString() else null
            val thumb = d.optString("thumbnail").takeIf { it.startsWith("https://") }
            val eng = if (ups > 0L) ((comments.toDouble() / ups.toDouble()) * 100.0).coerceAtMost(100.0) else null
            list += DiscoveredVideo(
                id = d.optString("id", "rd_$i"),
                title = title,
                channelTitle = "r/${d.optString("subreddit", "reddit")}",
                sourceUrl = postUrl,
                thumbnailUrl = thumb,
                durationMs = 0L,
                viewCount = ups,
                likeCount = ups,
                commentCount = comments,
                engagementRate = eng,
                publishedAt = publishedIso,
                source = "REDDIT_PUBLIC",
                country = filter.country,
                language = filter.language
            )
        }
        return Result.success("$label (Upvotes)" to ViralIntelligenceEngine.scoreAll(list))
    }


    private fun fetchFromRedditPublic(filter: DiscoveryFilter): Result<Pair<String, List<DiscoveredVideo>>> {
        return try {
            val q = URLEncoder.encode(filter.query.trim().ifBlank { "viral videos" }, "UTF-8")
            val tParam = when (filter.dateFilter) {
                PublishDateFilter.LAST_24H -> "day"
                PublishDateFilter.LAST_7D -> "week"
                PublishDateFilter.LAST_30D -> "month"
                PublishDateFilter.ANY -> "month"
            }
            val url = "https://www.reddit.com/search.json?q=$q&sort=top&t=$tParam&limit=18&raw_json=1"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "android:com.aistudio.crosspostwarrior:v2.1 (content research)")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("Reddit public feed HTTP ${resp.code}"))
                }
                val children = JSONObject(body).optJSONObject("data")?.optJSONArray("children")
                val list = mutableListOf<DiscoveredVideo>()
                for (i in 0 until (children?.length() ?: 0)) {
                    val d = children!!.getJSONObject(i).optJSONObject("data") ?: continue
                    val title = d.optString("title").trim()
                    if (title.isBlank()) continue
                    val permalink = d.optString("permalink")
                    val postUrl = if (permalink.startsWith("/")) "https://www.reddit.com$permalink" else d.optString("url")
                    val ups = d.optLong("ups", 0L).coerceAtLeast(0L)
                    val comments = d.optLong("num_comments", 0L).coerceAtLeast(0L)
                    val createdUtc = d.optLong("created_utc", 0L)
                    val publishedIso = if (createdUtc > 0L) java.time.Instant.ofEpochSecond(createdUtc).toString() else null
                    val thumb = d.optString("thumbnail").takeIf { it.startsWith("https://") }
                    val eng = if (ups > 0L) ((comments.toDouble() / ups.toDouble()) * 100.0).coerceAtMost(100.0) else null
                    list += DiscoveredVideo(
                        id = d.optString("id", "rd_$i"),
                        title = title,
                        channelTitle = "r/${d.optString("subreddit", "reddit")}",
                        sourceUrl = postUrl,
                        thumbnailUrl = thumb,
                        durationMs = 0L,
                        viewCount = ups, // Reddit exposes upvotes, not raw views
                        likeCount = ups,
                        commentCount = comments,
                        engagementRate = eng,
                        publishedAt = publishedIso,
                        source = "REDDIT_PUBLIC",
                        country = filter.country,
                        language = filter.language
                    )
                }
                Result.success("Reddit Public Feed (Upvotes)" to ViralIntelligenceEngine.scoreAll(list))
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Reddit discovery error: ${e.localizedMessage}"))
        }
    }

    private fun fetchFromGoogleTrendsRss(filter: DiscoveryFilter): Result<Pair<String, List<DiscoveredVideo>>> {
        return try {
            val geo = URLEncoder.encode(filter.country.uppercase().take(2), "UTF-8")
            val url = "https://trends.google.com/trending/rss?geo=$geo"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "CrosspostWarrior/2.1")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val xml = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("Google Trends RSS HTTP ${resp.code}"))
                }
                val itemRegex = Regex("""<item>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
                val titleRegex = Regex("""<title><!\[CDATA\[(.*?)]]></title>|<title>(.*?)</title>""")
                val linkRegex = Regex("""<link>(.*?)</link>""")
                val trafficRegex = Regex("""<ht:approx_traffic>(.*?)</ht:approx_traffic>""")
                val pubDateRegex = Regex("""<pubDate>(.*?)</pubDate>""")

                val list = mutableListOf<DiscoveredVideo>()
                itemRegex.findAll(xml).take(20).forEachIndexed { idx, match ->
                    val block = match.groupValues[1]
                    val tMatch = titleRegex.find(block)
                    val title = (tMatch?.groupValues?.get(1)?.ifBlank { tMatch.groupValues[2] } ?: "").trim()
                    if (title.isBlank()) return@forEachIndexed
                    val qFilter = filter.query.trim()
                    if (qFilter.isNotBlank() && !title.contains(qFilter, ignoreCase = true) && filter.niche != "All") {
                        return@forEachIndexed
                    }
                    val link = linkRegex.find(block)?.groupValues?.get(1)?.trim()
                        ?: "https://trends.google.com/trending?geo=${filter.country.uppercase()}"
                    val trafficRaw = trafficRegex.find(block)?.groupValues?.get(1)?.replace(Regex("[^0-9]"), "")?.toLongOrNull() ?: 0L
                    val pubRaw = pubDateRegex.find(block)?.groupValues?.get(1)?.trim()
                    val pubIso = pubRaw?.let {
                        runCatching {
                            java.time.ZonedDateTime.parse(it, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                                .toInstant().toString()
                        }.getOrNull()
                    }
                    list += DiscoveredVideo(
                        id = "gt_${filter.country}_$idx",
                        title = title,
                        channelTitle = "Google Trends (${filter.country.uppercase()})",
                        sourceUrl = link,
                        viewCount = trafficRaw,
                        publishedAt = pubIso,
                        source = "GOOGLE_TRENDS_RSS",
                        country = filter.country.uppercase(),
                        language = filter.language
                    )
                }
                Result.success("Google Trends RSS" to ViralIntelligenceEngine.scoreAll(list))
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Google Trends error: ${e.localizedMessage}"))
        }
    }

    private suspend fun discoverViaBackend(
        base: String,
        query: String,
        filter: DiscoveryFilter
    ): Result<Pair<String, List<DiscoveredVideo>>> {
        return try {
            val payload = JSONObject().apply {
                put("query", query)
                put("country", filter.country)
                put("language", filter.language)
                put("limit", 18)
            }.toString()
            val req = applyAuthIfConfigured(
                Request.Builder().url("$base/api/discover").post(payload.toRequestBody(jsonMedia))
            ).build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("Backend discovery HTTP ${resp.code}: ${body.take(200)}"))
                }
                val arr = JSONObject(body).optJSONArray("items")
                val list = List(arr?.length() ?: 0) { idx ->
                    val o = arr!!.getJSONObject(idx)
                    DiscoveredVideo(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        channelTitle = o.optString("channelTitle"),
                        sourceUrl = o.optString("sourceUrl"),
                        thumbnailUrl = o.optString("thumbnailUrl").takeIf { it.isNotBlank() && it != "null" },
                        durationMs = o.optLong("durationMs", 0L),
                        viewCount = o.optLong("viewCount", 0L),
                        likeCount = o.optLong("likeCount", 0L),
                        commentCount = o.optLong("commentCount", 0L),
                        engagementRate = if (o.isNull("engagementRate")) null else o.optDouble("engagementRate"),
                        source = "BACKEND_YTDLP",
                        country = filter.country,
                        language = filter.language
                    )
                }
                Result.success("yt-dlp Backend" to list)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun fetchFromYouTubeDataApi(
        filter: DiscoveryFilter,
        apiKey: String?,
        oauthToken: String?
    ): Result<Pair<String, List<DiscoveredVideo>>> {
        return try {
            val authParam = if (!apiKey.isNullOrBlank()) "&key=${URLEncoder.encode(apiKey, "UTF-8")}" else ""
            val region = URLEncoder.encode(filter.country.uppercase().take(2), "UTF-8")
            val lang = URLEncoder.encode(filter.language.lowercase().take(5), "UTF-8")

            val videoIds: List<String> = if (filter.mode == DiscoveryMode.SEARCH && filter.query.isNotBlank()) {
                val q = URLEncoder.encode(filter.query.trim(), "UTF-8")
                val order = if (filter.sortBy == DiscoverySort.RECENT) "date" else "viewCount"
                val searchUrl = "https://www.googleapis.com/youtube/v3/search?part=id&type=video&maxResults=18&q=$q&regionCode=$region&relevanceLanguage=$lang&order=$order$authParam"
                val req = Request.Builder().url(searchUrl).apply {
                    if (apiKey.isNullOrBlank() && !oauthToken.isNullOrBlank()) header("Authorization", "Bearer $oauthToken")
                }.get().build()
                http.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return Result.failure(IllegalStateException("YouTube search API HTTP ${resp.code}: ${body.take(200)}"))
                    }
                    val arr = JSONObject(body).optJSONArray("items")
                    List(arr?.length() ?: 0) { i ->
                        arr!!.getJSONObject(i).optJSONObject("id")?.optString("videoId").orEmpty()
                    }.filter { it.isNotBlank() }
                }
            } else {
                emptyList()
            }

            val statsUrl = if (filter.mode == DiscoveryMode.SEARCH && filter.query.isNotBlank()) {
                if (videoIds.isEmpty()) return Result.success("YouTube Data API v3" to emptyList())
                val joined = videoIds.joinToString(",")
                "https://www.googleapis.com/youtube/v3/videos?part=snippet,statistics,contentDetails&id=$joined$authParam"
            } else {
                "https://www.googleapis.com/youtube/v3/videos?part=snippet,statistics,contentDetails&chart=mostPopular&maxResults=20&regionCode=$region&hl=$lang$authParam"
            }

            val req = Request.Builder().url(statsUrl).apply {
                if (apiKey.isNullOrBlank() && !oauthToken.isNullOrBlank()) header("Authorization", "Bearer $oauthToken")
            }.get().build()

            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("YouTube Data API HTTP ${resp.code}: ${body.take(220)}"))
                }
                val arr = JSONObject(body).optJSONArray("items")
                val list = List(arr?.length() ?: 0) { idx ->
                    val obj = arr!!.getJSONObject(idx)
                    val id = obj.optString("id")
                    val snippet = obj.optJSONObject("snippet")
                    val stats = obj.optJSONObject("statistics")
                    val details = obj.optJSONObject("contentDetails")
                    val views = stats?.optString("viewCount")?.toLongOrNull() ?: 0L
                    val likes = stats?.optString("likeCount")?.toLongOrNull() ?: 0L
                    val comments = stats?.optString("commentCount")?.toLongOrNull() ?: 0L
                    val eng = if (views > 0L && (likes > 0L || comments > 0L)) {
                        ((likes + comments).toDouble() / views.toDouble()) * 100.0
                    } else null
                    val thumbs = snippet?.optJSONObject("thumbnails")
                    val thumbUrl = thumbs?.optJSONObject("high")?.optString("url")
                        ?: thumbs?.optJSONObject("medium")?.optString("url")
                        ?: thumbs?.optJSONObject("default")?.optString("url")
                    DiscoveredVideo(
                        id = id,
                        title = snippet?.optString("title", "Untitled").orEmpty(),
                        channelTitle = snippet?.optString("channelTitle", "").orEmpty(),
                        sourceUrl = "https://www.youtube.com/watch?v=$id",
                        thumbnailUrl = thumbUrl?.takeIf { it.isNotBlank() },
                        durationMs = BulkUrlParser.parseIso8601DurationMs(details?.optString("duration")),
                        viewCount = views,
                        likeCount = likes,
                        commentCount = comments,
                        engagementRate = eng,
                        publishedAt = snippet?.optString("publishedAt"),
                        source = "YOUTUBE_DATA_API",
                        country = filter.country.uppercase(),
                        language = filter.language.lowercase()
                    )
                }
                Result.success("YouTube Data API v3" to list)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
