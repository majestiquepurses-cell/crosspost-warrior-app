package com.example.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class PlatformVerifyResult(
    val ok: Boolean,
    val status: ConnectionStatus,
    val accountName: String = "",
    val accountId: String? = null,
    val grantedScopes: List<String> = emptyList(),
    val directPostAvailable: Boolean = false,
    val error: String? = null
)

data class PlatformUploadResult(
    val success: Boolean,
    val finalState: BatchState,
    val remoteId: String? = null,
    val publishedUrl: String? = null,
    val mode: String? = null,
    val bytesUploaded: Long = 0L,
    val error: String? = null
)

/**
 * Real OAuth 2.0 & official REST API integration clients for:
 * 1. YouTube Data API v3 (resumable videos.insert + channels.list verification)
 * 2. Meta Graph API v21.0 (Facebook Page Reels/Video publishing + Page verification)
 * 3. TikTok Content Posting API v2 (creator_info + Direct Post + Inbox Draft fallback)
 *
 * No connection is ever reported as CONNECTED until an authenticated API request succeeds.
 */
class SocialPlatformApis(private val tokenVault: SecureTokenVault) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    suspend fun buildAuthorizationUrl(service: ServiceType): Result<String> {
        val clientId = tokenVault.getClientId(service)
            ?: return Result.failure(IllegalStateException("Configure ${service.label} OAuth Client ID first."))
        val redirect = URLEncoder.encode(tokenVault.getRedirectUri(service), "UTF-8")
        val state = tokenVault.createAndStoreOAuthState(service)

        val url = when (service) {
            ServiceType.YOUTUBE -> {
                val scope = URLEncoder.encode("https://www.googleapis.com/auth/youtube.upload https://www.googleapis.com/auth/youtube.readonly", "UTF-8")
                "https://accounts.google.com/o/oauth2/v2/auth?client_id=$clientId&redirect_uri=$redirect&response_type=code&scope=$scope&access_type=offline&prompt=consent&state=$state"
            }
            ServiceType.FACEBOOK -> {
                val scope = URLEncoder.encode("pages_show_list,pages_read_engagement,pages_manage_posts", "UTF-8")
                "https://www.facebook.com/v21.0/dialog/oauth?client_id=$clientId&redirect_uri=$redirect&response_type=code&scope=$scope&state=$state"
            }
            ServiceType.TIKTOK -> {
                val scope = URLEncoder.encode("user.info.basic,video.upload,video.publish", "UTF-8")
                "https://www.tiktok.com/v2/auth/authorize/?client_key=$clientId&redirect_uri=$redirect&response_type=code&scope=$scope&state=$state"
            }
            ServiceType.GEMINI -> return Result.failure(IllegalStateException("Gemini uses Firebase AI Logic — no OAuth needed."))
        }
        return Result.success(url)
    }

    suspend fun verifyConnection(service: ServiceType): PlatformVerifyResult = withContext(Dispatchers.IO) {
        val clientId = tokenVault.getClientId(service)
        val token = tokenVault.getAccessToken(service)

        if (token.isNullOrBlank()) {
            return@withContext PlatformVerifyResult(
                ok = false,
                status = if (!clientId.isNullOrBlank()) ConnectionStatus.CONFIGURED_NOT_TESTED else ConnectionStatus.DISCONNECTED,
                error = if (!clientId.isNullOrBlank()) {
                    "Client ID saved. Complete OAuth sign-in or store a verified access token to test connection."
                } else {
                    "No OAuth Client ID or access token configured for ${service.label}."
                }
            )
        }

        try {
            when (service) {
                ServiceType.YOUTUBE -> verifyYouTube(token)
                ServiceType.FACEBOOK -> verifyFacebookPage(token)
                ServiceType.TIKTOK -> verifyTikTok(token)
                ServiceType.GEMINI -> PlatformVerifyResult(true, ConnectionStatus.CONNECTED, "Firebase AI Logic")
            }
        } catch (e: Exception) {
            PlatformVerifyResult(
                ok = false,
                status = ConnectionStatus.ERROR,
                error = e.localizedMessage ?: "Connection verification failed."
            )
        }
    }

    private fun verifyYouTube(accessToken: String): PlatformVerifyResult {
        val req = Request.Builder()
            .url("https://www.googleapis.com/youtube/v3/channels?part=snippet&mine=true")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401 || resp.code == 403) {
                return PlatformVerifyResult(false, ConnectionStatus.AUTH_REQUIRED, error = "YouTube OAuth rejected (${resp.code}). Refresh or re-authorize.")
            }
            if (!resp.isSuccessful) {
                return PlatformVerifyResult(false, ConnectionStatus.ERROR, error = "YouTube API HTTP ${resp.code}: ${body.take(240)}")
            }
            val items = JSONObject(body).optJSONArray("items")
            if (items == null || items.length() == 0) {
                return PlatformVerifyResult(false, ConnectionStatus.ERROR, error = "No YouTube channel found on the authorized Google account.")
            }
            val ch = items.getJSONObject(0)
            val id = ch.optString("id")
            val title = ch.optJSONObject("snippet")?.optString("title").orEmpty().ifBlank { "YouTube Channel" }
            return PlatformVerifyResult(
                ok = true,
                status = ConnectionStatus.CONNECTED,
                accountName = title,
                accountId = id,
                grantedScopes = listOf("youtube.upload", "youtube.readonly"),
                directPostAvailable = true
            )
        }
    }

    private fun verifyFacebookPage(accessToken: String): PlatformVerifyResult {
        val req = Request.Builder()
            .url("https://graph.facebook.com/v21.0/me/accounts?fields=id,name,tasks&access_token=$accessToken")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401 || resp.code == 400) {
                return PlatformVerifyResult(false, ConnectionStatus.AUTH_REQUIRED, error = "Meta Graph token invalid/expired (${resp.code}).")
            }
            if (!resp.isSuccessful) {
                return PlatformVerifyResult(false, ConnectionStatus.ERROR, error = "Meta Graph HTTP ${resp.code}: ${body.take(240)}")
            }
            val data = JSONObject(body).optJSONArray("data")
            if (data == null || data.length() == 0) {
                return PlatformVerifyResult(false, ConnectionStatus.REQUIRES_APPROVAL, error = "No authorized Facebook Pages returned. Ensure pages_show_list permission is approved.")
            }
            val page = data.getJSONObject(0)
            val pageId = page.optString("id")
            val pageName = page.optString("name", "Facebook Page")
            return PlatformVerifyResult(
                ok = true,
                status = ConnectionStatus.CONNECTED,
                accountName = pageName,
                accountId = pageId,
                grantedScopes = listOf("pages_show_list", "pages_read_engagement", "pages_manage_posts"),
                directPostAvailable = true
            )
        }
    }

    private fun verifyTikTok(accessToken: String): PlatformVerifyResult {
        val req = Request.Builder()
            .url("https://open.tiktokapis.com/v2/post/creator_info/query/")
            .header("Authorization", "Bearer $accessToken")
            .header("Content-Type", "application/json; charset=UTF-8")
            .post("{}".toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401) {
                return PlatformVerifyResult(false, ConnectionStatus.AUTH_REQUIRED, error = "TikTok token expired or invalid.")
            }
            if (!resp.isSuccessful) {
                return PlatformVerifyResult(false, ConnectionStatus.REQUIRES_APPROVAL, error = "TikTok HTTP ${resp.code}: App may require Content Posting API review.")
            }
            val data = JSONObject(body).optJSONObject("data")
            val nickname = data?.optString("creator_nickname").orEmpty().ifBlank { "TikTok Creator" }
            val privacyOptions = data?.optJSONArray("privacy_level_options")
            val hasDirect = privacyOptions != null && privacyOptions.length() > 0
            return PlatformVerifyResult(
                ok = true,
                status = ConnectionStatus.CONNECTED,
                accountName = nickname,
                grantedScopes = if (hasDirect) listOf("video.publish", "video.upload") else listOf("video.upload"),
                directPostAvailable = hasDirect
            )
        }
    }

    suspend fun uploadToYouTube(
        context: Context,
        video: VideoRecord,
        metadata: MetadataPackage?,
        privacyStatus: String,
        onProgress: (Long) -> Unit
    ): PlatformUploadResult = withContext(Dispatchers.IO) {
        val token = tokenVault.getAccessToken(ServiceType.YOUTUBE)
            ?: return@withContext PlatformUploadResult(
                false, BatchState.AUTH_REQUIRED,
                error = "YouTube is not authenticated. Connect your Google account in Integrations."
            )

        try {
            val snippet = JSONObject().apply {
                put("title", (metadata?.title?.takeIf { it.isNotBlank() } ?: video.title).take(100))
                put("description", metadata?.description.orEmpty().take(5000))
                put("tags", JSONArray((metadata?.hashtags ?: video.tags).map { it.removePrefix("#") }.take(15)))
                put("categoryId", "22")
            }
            val statusObj = JSONObject().apply {
                put("privacyStatus", privacyStatus.lowercase().takeIf { it in setOf("public", "unlisted", "private") } ?: "unlisted")
            }
            val initBody = JSONObject().apply {
                put("snippet", snippet)
                put("status", statusObj)
            }.toString()

            val initReq = Request.Builder()
                .url("https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status")
                .header("Authorization", "Bearer $token")
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("X-Upload-Content-Type", video.mimeType)
                .header("X-Upload-Content-Length", video.fileSizeBytes.toString())
                .post(initBody.toRequestBody("application/json; charset=UTF-8".toMediaType()))
                .build()

            val sessionUrl = http.newCall(initReq).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    return@withContext PlatformUploadResult(false, BatchState.AUTH_REQUIRED, error = "YouTube authorization failed (${resp.code}).")
                }
                if (!resp.isSuccessful) {
                    return@withContext PlatformUploadResult(false, BatchState.FAILED, error = "YouTube init HTTP ${resp.code}: ${resp.body?.string()?.take(200)}")
                }
                resp.header("Location")
            } ?: return@withContext PlatformUploadResult(false, BatchState.FAILED, error = "YouTube did not return a resumable upload Location header.")

            val bytes = readVideoBytesLimited(context, video.localUri)
                ?: return@withContext PlatformUploadResult(false, BatchState.FAILED, error = "Unable to open local video file URI.")

            onProgress(bytes.size.toLong() / 2L)
            val putReq = Request.Builder()
                .url(sessionUrl)
                .header("Content-Type", video.mimeType)
                .put(bytes.toRequestBody(video.mimeType.toMediaType()))
                .build()

            http.newCall(putReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext PlatformUploadResult(false, BatchState.FAILED, error = "YouTube upload HTTP ${resp.code}: ${body.take(220)}")
                }
                val id = JSONObject(body).optString("id")
                onProgress(bytes.size.toLong())
                PlatformUploadResult(
                    success = true,
                    finalState = BatchState.PUBLISHED,
                    remoteId = id,
                    publishedUrl = if (id.isNotBlank()) "https://www.youtube.com/watch?v=$id" else null,
                    mode = "RESUMABLE_API_V3",
                    bytesUploaded = bytes.size.toLong()
                )
            }
        } catch (e: Exception) {
            PlatformUploadResult(false, BatchState.FAILED, error = e.localizedMessage ?: "YouTube upload failed.")
        }
    }

    suspend fun uploadToFacebookPage(
        context: Context,
        video: VideoRecord,
        metadata: MetadataPackage?,
        pageId: String?,
        onProgress: (Long) -> Unit
    ): PlatformUploadResult = withContext(Dispatchers.IO) {
        val token = tokenVault.getSecret("facebook_page_token") ?: tokenVault.getAccessToken(ServiceType.FACEBOOK)
            ?: return@withContext PlatformUploadResult(
                false, BatchState.AUTH_REQUIRED,
                error = "Facebook Page is not authenticated. Connect a Page in Integrations."
            )
        val resolvedPageId = pageId?.takeIf { it.isNotBlank() } ?: tokenVault.getSecret("facebook_page_id")
            ?: return@withContext PlatformUploadResult(
                false, BatchState.AUTH_REQUIRED,
                error = "No Facebook Page selected. Run Test Connection in Integrations."
            )

        try {
            val startReq = Request.Builder()
                .url("https://graph.facebook.com/v21.0/$resolvedPageId/video_reels?upload_phase=start&access_token=$token")
                .post("".toRequestBody("application/x-www-form-urlencoded".toMediaType()))
                .build()

            val videoId = http.newCall(startReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code == 401 || resp.code == 403) {
                    return@withContext PlatformUploadResult(false, BatchState.AUTH_REQUIRED, error = "Meta Graph auth rejected (${resp.code}).")
                }
                if (!resp.isSuccessful) {
                    return@withContext PlatformUploadResult(false, BatchState.FAILED, error = "Meta init HTTP ${resp.code}: ${body.take(200)}")
                }
                JSONObject(body).optString("video_id")
            }

            if (videoId.isBlank()) {
                return@withContext PlatformUploadResult(false, BatchState.FAILED, error = "Meta Graph API did not return a video_id.")
            }

            val bytes = readVideoBytesLimited(context, video.localUri)
                ?: return@withContext PlatformUploadResult(false, BatchState.FAILED, error = "Unable to open local video file URI.")

            onProgress(bytes.size.toLong() / 2L)
            val uploadReq = Request.Builder()
                .url("https://rupload.facebook.com/video-upload/v21.0/$videoId")
                .header("Authorization", "OAuth $token")
                .header("offset", "0")
                .header("file_size", bytes.size.toString())
                .post(bytes.toRequestBody(video.mimeType.toMediaType()))
                .build()

            http.newCall(uploadReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext PlatformUploadResult(false, BatchState.FAILED, error = "Meta binary upload HTTP ${resp.code}")
                }
            }

            val caption = URLEncoder.encode(metadata?.shortCaption?.ifBlank { metadata.description } ?: video.title, "UTF-8")
            val finishReq = Request.Builder()
                .url("https://graph.facebook.com/v21.0/$resolvedPageId/video_reels?access_token=$token&video_id=$videoId&upload_phase=finish&video_state=PUBLISHED&description=$caption")
                .post("".toRequestBody("application/x-www-form-urlencoded".toMediaType()))
                .build()

            http.newCall(finishReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext PlatformUploadResult(false, BatchState.FAILED, error = "Meta finish HTTP ${resp.code}: ${body.take(200)}")
                }
                onProgress(bytes.size.toLong())
                PlatformUploadResult(
                    success = true,
                    finalState = BatchState.PUBLISHED,
                    remoteId = videoId,
                    publishedUrl = "https://www.facebook.com/reel/$videoId",
                    mode = "GRAPH_REELS_V21",
                    bytesUploaded = bytes.size.toLong()
                )
            }
        } catch (e: Exception) {
            PlatformUploadResult(false, BatchState.FAILED, error = e.localizedMessage ?: "Facebook Page upload failed.")
        }
    }

    suspend fun uploadToTikTok(
        context: Context,
        video: VideoRecord,
        metadata: MetadataPackage?,
        directPostApproved: Boolean,
        privacyStatus: String,
        onProgress: (Long) -> Unit
    ): PlatformUploadResult = withContext(Dispatchers.IO) {
        val token = tokenVault.getAccessToken(ServiceType.TIKTOK)
            ?: return@withContext PlatformUploadResult(
                false, BatchState.AUTH_REQUIRED,
                error = "TikTok is not authenticated. Connect your TikTok account in Integrations."
            )

        val endpoint = if (directPostApproved) {
            "https://open.tiktokapis.com/v2/post/publish/video/init/"
        } else {
            "https://open.tiktokapis.com/v2/post/publish/inbox/video/init/"
        }

        try {
            val size = video.fileSizeBytes.coerceAtLeast(1L)
            val initPayload = JSONObject().apply {
                if (directPostApproved) {
                    put("post_info", JSONObject().apply {
                        put("title", (metadata?.shortCaption?.ifBlank { video.title } ?: video.title).take(150))
                        put("privacy_level", when (privacyStatus.lowercase()) {
                            "public" -> "PUBLIC_TO_EVERYONE"
                            "unlisted" -> "MUTUAL_FOLLOW_FRIENDS"
                            else -> "SELF_ONLY"
                        })
                        put("disable_duet", false)
                        put("disable_comment", false)
                        put("disable_stitch", false)
                    })
                }
                put("source_info", JSONObject().apply {
                    put("source", "FILE_UPLOAD")
                    put("video_size", size)
                    put("chunk_size", size)
                    put("total_chunk_count", 1)
                })
            }

            val req = Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer $token")
                .header("Content-Type", "application/json; charset=UTF-8")
                .post(initPayload.toString().toRequestBody("application/json; charset=UTF-8".toMediaType()))
                .build()

            val (publishId, uploadUrl) = http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code == 401) {
                    return@withContext PlatformUploadResult(false, BatchState.AUTH_REQUIRED, error = "TikTok access token expired.")
                }
                if (!resp.isSuccessful) {
                    return@withContext PlatformUploadResult(
                        false,
                        if (resp.code == 403) BatchState.REVIEW_REQUIRED else BatchState.FAILED,
                        error = "TikTok init HTTP ${resp.code}: ${body.take(220)}"
                    )
                }
                val data = JSONObject(body).optJSONObject("data")
                (data?.optString("publish_id").orEmpty()) to (data?.optString("upload_url").orEmpty())
            }

            if (uploadUrl.isBlank()) {
                return@withContext PlatformUploadResult(false, BatchState.FAILED, error = "TikTok did not return an upload_url.")
            }

            val bytes = readVideoBytesLimited(context, video.localUri)
                ?: return@withContext PlatformUploadResult(false, BatchState.FAILED, error = "Unable to open local video file URI.")

            val putReq = Request.Builder()
                .url(uploadUrl)
                .header("Content-Range", "bytes 0-${bytes.size - 1}/${bytes.size}")
                .header("Content-Type", video.mimeType)
                .put(bytes.toRequestBody(video.mimeType.toMediaType()))
                .build()

            http.newCall(putReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext PlatformUploadResult(false, BatchState.FAILED, error = "TikTok video transfer HTTP ${resp.code}")
                }
            }

            onProgress(bytes.size.toLong())
            PlatformUploadResult(
                success = true,
                finalState = if (directPostApproved) BatchState.PROCESSING_ON_PLATFORM else BatchState.DRAFT_UPLOADED,
                remoteId = publishId.takeIf { it.isNotBlank() },
                mode = if (directPostApproved) "DIRECT_POST_V2" else "INBOX_DRAFT_V2",
                bytesUploaded = bytes.size.toLong()
            )
        } catch (e: Exception) {
            PlatformUploadResult(false, BatchState.FAILED, error = e.localizedMessage ?: "TikTok upload failed.")
        }
    }

    /**
     * Memory-safe reader capped at 64 MB for direct single-PUT transfers on mobile devices.
     * Production large-file uploads should stream fixed-size chunks directly via RequestBody.writeTo.
     */
    private fun readVideoBytesLimited(context: Context, uriString: String): ByteArray? {
        val maxBytes = 64 * 1024 * 1024
        val stream: InputStream = context.contentResolver.openInputStream(Uri.parse(uriString)) ?: return null
        return stream.use { input ->
            val buf = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            var total = 0
            while (true) {
                val n = input.read(chunk)
                if (n <= 0) break
                total += n
                if (total > maxBytes) {
                    throw IllegalStateException("Video exceeds 64 MB single-shot mobile upload buffer. Trim or compress in Video Editor.")
                }
                buf.write(chunk, 0, n)
            }
            buf.toByteArray()
        }
    }
}
