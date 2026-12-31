package com.example.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Single canonical catalog of all 10 Crosspost Warrior platform/API integrations.
 */
enum class IntegrationId(
    val label: String,
    val subtitle: String,
    val category: String,
    val requiresCredentials: Boolean,
    val supportsOAuth: Boolean,
    val approvalRequired: Boolean,
    val approvalNote: String,
    val consoleUrl: String,
    val consoleLabel: String,
    val instructions: String,
    val supportedCapabilities: List<String>,
    val unsupportedCapabilities: List<String>,
    val serviceType: ServiceType? = null,
    val discoveryPlatform: DiscoverySourcePlatform? = null
) {
    YOUTUBE(
        label = "YouTube Data API",
        subtitle = "YouTube Data API v3 · Discovery & Publishing",
        category = "Video & Publishing",
        requiresCredentials = true,
        supportsOAuth = true,
        approvalRequired = false,
        approvalNote = "Standard Google Cloud OAuth works in testing; public publishing verification needed for broad rollout.",
        consoleUrl = "https://console.cloud.google.com/apis/library/youtube.googleapis.com",
        consoleLabel = "Google Cloud Console",
        instructions = "Enable YouTube Data API v3. Paste an API Key for Discovery (trending & search with real views/likes), or configure OAuth Client ID + Connect Account for uploading and private channel verification. Redirect URI: crosspostwarrior://oauth/callback/youtube.",
        supportedCapabilities = listOf("Trending charts", "Keyword & hashtag search", "Views, likes & comment stats", "Resumable video upload (OAuth)"),
        unsupportedCapabilities = listOf("Direct third-party video file downloads"),
        serviceType = ServiceType.YOUTUBE,
        discoveryPlatform = DiscoverySourcePlatform.YOUTUBE
    ),
    TIKTOK(
        label = "TikTok API",
        subtitle = "TikTok Login Kit & Content Posting API v2",
        category = "Video & Publishing",
        requiresCredentials = true,
        supportsOAuth = true,
        approvalRequired = true,
        approvalNote = "Requires TikTok Developer App Review for Direct Post (video.publish) and separate Research API approval for public video search.",
        consoleUrl = "https://developers.tiktok.com/apps/",
        consoleLabel = "TikTok Developer Portal",
        instructions = "Register an app with Login Kit + Content Posting API. Enter your Client Key (and Client Secret only if running token exchange on your backend), then tap Connect Account. Without Direct Post audit, uploads route safely to Inbox Draft mode.",
        supportedCapabilities = listOf("Creator info verification (OAuth)", "Inbox Draft video upload", "Direct Post (after audit approval)"),
        unsupportedCapabilities = listOf("Public keyword search without Research API approval"),
        serviceType = ServiceType.TIKTOK,
        discoveryPlatform = DiscoverySourcePlatform.TIKTOK
    ),
    INSTAGRAM(
        label = "Instagram / Meta Graph API",
        subtitle = "Meta Graph API v21.0 · Business & Creator",
        category = "Social & Discovery",
        requiresCredentials = true,
        supportsOAuth = true,
        approvalRequired = true,
        approvalNote = "Requires an Instagram Business/Creator account linked to a Facebook Page plus Meta App Review for instagram_basic / instagram_content_publish.",
        consoleUrl = "https://developers.facebook.com/apps/",
        consoleLabel = "Meta for Developers",
        instructions = "Create a Meta app, add Facebook Login + Instagram Graph API, enter your App ID, and connect via OAuth. Redirect URI: crosspostwarrior://oauth/callback/instagram. App Secret is optional and best stored on a secure token-exchange backend.",
        supportedCapabilities = listOf("Verify linked IG Business account", "Owned media insights (with approval)", "Reels publishing (with approval)"),
        unsupportedCapabilities = listOf("Open public video search", "Personal Instagram accounts"),
        serviceType = null,
        discoveryPlatform = DiscoverySourcePlatform.INSTAGRAM
    ),
    FACEBOOK(
        label = "Facebook / Meta Graph API",
        subtitle = "Meta Graph API v21.0 · Facebook Pages",
        category = "Video & Publishing",
        requiresCredentials = true,
        supportsOAuth = true,
        approvalRequired = true,
        approvalNote = "Publishes to Facebook Pages only (never personal profiles). Requires Meta App Review for pages_manage_posts beyond test roles.",
        consoleUrl = "https://developers.facebook.com/apps/",
        consoleLabel = "Meta for Developers",
        instructions = "Create a Meta app, add Facebook Login for Business, enter your App ID, and connect via OAuth to authorize Pages with pages_show_list, pages_read_engagement, and pages_manage_posts.",
        supportedCapabilities = listOf("Verify managed Facebook Pages", "Page Reels/Video upload", "Page engagement verification"),
        unsupportedCapabilities = listOf("Personal profile posting", "Unrestricted public video search"),
        serviceType = ServiceType.FACEBOOK,
        discoveryPlatform = DiscoverySourcePlatform.FACEBOOK
    ),
    X(
        label = "X API",
        subtitle = "X API v2 · Recent Search & Account Check",
        category = "Social & Discovery",
        requiresCredentials = true,
        supportsOAuth = false,
        approvalRequired = true,
        approvalNote = "X API v2 recent search requires a paid Basic or Pro developer tier. Free tier cannot run public search queries.",
        consoleUrl = "https://developer.x.com/en/portal/dashboard",
        consoleLabel = "X Developer Portal",
        instructions = "Create a Project & App in X Developer Portal. Generate a Bearer Token (or OAuth 2.0 User Access Token) and paste it below. Save and tap Test Connection to verify tier access and quota.",
        supportedCapabilities = listOf("Account/token verification (/2/users/me)", "Recent post/hashtag search (Basic/Pro tier)"),
        unsupportedCapabilities = listOf("Free-tier public search", "Direct video downloading"),
        serviceType = null,
        discoveryPlatform = DiscoverySourcePlatform.X
    ),
    REDDIT(
        label = "Reddit API",
        subtitle = "Public JSON Feed (Zero-Key) + Optional OAuth",
        category = "Trends & Research",
        requiresCredentials = false,
        supportsOAuth = true,
        approvalRequired = false,
        approvalNote = "Zero-key read-only search works immediately via Reddit's public JSON feed. Optional OAuth raises rate limits and accesses authorized account data.",
        consoleUrl = "https://www.reddit.com/prefs/apps",
        consoleLabel = "Reddit App Preferences",
        instructions = "No credentials required for basic public search! Optionally register an 'installed app' on Reddit to configure OAuth Client ID and Access Token for higher rate limits.",
        supportedCapabilities = listOf("Zero-key public search", "Time-filtered top posts (24h/7d/30d)", "Upvotes & comment engagement", "Optional OAuth account verification"),
        unsupportedCapabilities = listOf("Private/quarantined communities", "Raw view counts (Reddit exposes upvotes)"),
        serviceType = null,
        discoveryPlatform = DiscoverySourcePlatform.REDDIT
    ),
    PINTEREST(
        label = "Pinterest API",
        subtitle = "Pinterest API v5 · Pin Search & Boards",
        category = "Social & Discovery",
        requiresCredentials = true,
        supportsOAuth = true,
        approvalRequired = true,
        approvalNote = "Requires Pinterest Developer app approval (Standard access) for production search and pin creation endpoints.",
        consoleUrl = "https://developers.pinterest.com/apps/",
        consoleLabel = "Pinterest Developers",
        instructions = "Register an app in Pinterest Developers, enter your App ID (Client ID), and connect via OAuth (scopes: user_accounts:read, pins:read, boards:read). Redirect URI: crosspostwarrior://oauth/callback/pinterest.",
        supportedCapabilities = listOf("User account verification (/v5/user_account)", "Authorized pin search (/v5/search/pins)"),
        unsupportedCapabilities = listOf("Unauthenticated public scraping"),
        serviceType = null,
        discoveryPlatform = DiscoverySourcePlatform.PINTEREST
    ),
    VIMEO(
        label = "Vimeo API",
        subtitle = "Vimeo REST API v3.4 · Video Search & Account",
        category = "Video & Publishing",
        requiresCredentials = true,
        supportsOAuth = false,
        approvalRequired = false,
        approvalNote = "Personal Access Token works immediately for public video search and your own account verification.",
        consoleUrl = "https://developer.vimeo.com/apps",
        consoleLabel = "Vimeo Developer Portal",
        instructions = "Create an app on Vimeo, generate a Personal Access Token with 'public' (and optional 'private') scopes, paste it below, and tap Test Connection.",
        supportedCapabilities = listOf("Live keyword video search (/videos)", "View/like/comment counts & thumbnails", "Account verification (/me)"),
        unsupportedCapabilities = listOf("Protected or private third-party videos"),
        serviceType = null,
        discoveryPlatform = DiscoverySourcePlatform.VIMEO
    ),
    GEMINI(
        label = "Google Gemini API",
        subtitle = "Firebase AI Logic · App Check Protected",
        category = "AI & Intelligence",
        requiresCredentials = false,
        supportsOAuth = false,
        approvalRequired = false,
        approvalNote = "Provisioned automatically in this workspace through Firebase AI Logic with App Check. No API key needed.",
        consoleUrl = "https://console.firebase.google.com/",
        consoleLabel = "Firebase Console",
        instructions = "No API key or manual credential entry is required. Tap Test Connection to verify live Firebase AI Logic availability.",
        supportedCapabilities = listOf("Platform metadata optimization", "Grounded viral research assistant", "Trend & hook analysis"),
        unsupportedCapabilities = listOf("Manual raw API key paste (managed safely server-side)"),
        serviceType = ServiceType.GEMINI,
        discoveryPlatform = null
    ),
    GOOGLE_TRENDS(
        label = "Google Trends",
        subtitle = "Public Daily Trending Searches RSS Feed",
        category = "Trends & Research",
        requiresCredentials = false,
        supportsOAuth = false,
        approvalRequired = false,
        approvalNote = "No API key, OAuth, or developer approval required. Reads Google's official public daily trending RSS feed by country.",
        consoleUrl = "https://trends.google.com/trending",
        consoleLabel = "Google Trends Web",
        instructions = "Ready to use immediately with zero credentials! Tap Test Connection to verify live RSS reachability for your region.",
        supportedCapabilities = listOf("Zero-key daily trending topics", "Country/geo filter", "Approximate search traffic volume"),
        unsupportedCapabilities = listOf("Historical multi-year keyword volume CSV", "Engagement % (search-topic feed only)"),
        serviceType = null,
        discoveryPlatform = DiscoverySourcePlatform.GOOGLE_TRENDS
    );

    companion object {
        fun fromDiscoveryPlatform(platform: DiscoverySourcePlatform): IntegrationId? =
            entries.firstOrNull { it.discoveryPlatform == platform }

        fun fromServiceType(serviceType: ServiceType): IntegrationId? =
            entries.firstOrNull { it.serviceType == serviceType }

        fun fromRaw(raw: String?): IntegrationId? =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }
}

data class CredentialFieldSpec(
    val key: String,
    val label: String,
    val placeholder: String,
    val isSecret: Boolean,
    val requiredForDirectTest: Boolean = false,
    val helper: String = ""
)

fun IntegrationId.credentialFields(): List<CredentialFieldSpec> = when (this) {
    IntegrationId.YOUTUBE -> listOf(
        CredentialFieldSpec("api_key", "YouTube Data API Key (for Discovery)", "AIza...", isSecret = true, helper = "Needed for trending/search without OAuth"),
        CredentialFieldSpec("client_id", "OAuth Client ID (for Publishing)", "xxxxx.apps.googleusercontent.com", isSecret = false),
        CredentialFieldSpec("redirect_uri", "OAuth Redirect URI", "crosspostwarrior://oauth/callback/youtube", isSecret = false),
        CredentialFieldSpec("access_token", "Access Token (after OAuth exchange)", "", isSecret = true),
        CredentialFieldSpec("refresh_token", "Refresh Token (optional)", "", isSecret = true)
    )
    IntegrationId.TIKTOK -> listOf(
        CredentialFieldSpec("client_id", "Client Key", "", isSecret = false, requiredForDirectTest = true),
        CredentialFieldSpec("client_secret", "Client Secret (optional · backend exchange)", "", isSecret = true),
        CredentialFieldSpec("redirect_uri", "OAuth Redirect URI", "crosspostwarrior://oauth/callback/tiktok", isSecret = false),
        CredentialFieldSpec("access_token", "Access Token (after OAuth exchange)", "", isSecret = true),
        CredentialFieldSpec("refresh_token", "Refresh Token (optional)", "", isSecret = true)
    )
    IntegrationId.INSTAGRAM -> listOf(
        CredentialFieldSpec("app_id", "Meta App ID", "", isSecret = false, requiredForDirectTest = true),
        CredentialFieldSpec("app_secret", "Meta App Secret (optional · backend exchange)", "", isSecret = true),
        CredentialFieldSpec("redirect_uri", "OAuth Redirect URI", "crosspostwarrior://oauth/callback/instagram", isSecret = false),
        CredentialFieldSpec("access_token", "User / Page Access Token", "", isSecret = true)
    )
    IntegrationId.FACEBOOK -> listOf(
        CredentialFieldSpec("app_id", "Meta App ID", "", isSecret = false, requiredForDirectTest = true),
        CredentialFieldSpec("app_secret", "Meta App Secret (optional · backend exchange)", "", isSecret = true),
        CredentialFieldSpec("redirect_uri", "OAuth Redirect URI", "crosspostwarrior://oauth/callback/facebook", isSecret = false),
        CredentialFieldSpec("access_token", "User / Page Access Token", "", isSecret = true),
        CredentialFieldSpec("refresh_token", "Refresh Token (optional)", "", isSecret = true)
    )
    IntegrationId.X -> listOf(
        CredentialFieldSpec("bearer_token", "Bearer / Access Token", "", isSecret = true, requiredForDirectTest = true, helper = "Used for X API v2 verification and search"),
        CredentialFieldSpec("api_key", "API Key (optional)", "", isSecret = true),
        CredentialFieldSpec("client_id", "OAuth 2.0 Client ID (optional)", "", isSecret = false),
        CredentialFieldSpec("client_secret", "OAuth 2.0 Client Secret (optional)", "", isSecret = true)
    )
    IntegrationId.REDDIT -> listOf(
        CredentialFieldSpec("client_id", "OAuth Client ID (optional)", "", isSecret = false, helper = "Leave blank to use zero-key public JSON feed"),
        CredentialFieldSpec("client_secret", "OAuth Client Secret (optional)", "", isSecret = true),
        CredentialFieldSpec("access_token", "OAuth Access Token (optional)", "", isSecret = true)
    )
    IntegrationId.PINTEREST -> listOf(
        CredentialFieldSpec("app_id", "App ID / Client ID", "", isSecret = false, requiredForDirectTest = true),
        CredentialFieldSpec("app_secret", "App Secret / Client Secret (optional)", "", isSecret = true),
        CredentialFieldSpec("redirect_uri", "OAuth Redirect URI", "crosspostwarrior://oauth/callback/pinterest", isSecret = false),
        CredentialFieldSpec("access_token", "Access Token (after OAuth exchange)", "", isSecret = true),
        CredentialFieldSpec("refresh_token", "Refresh Token (optional)", "", isSecret = true)
    )
    IntegrationId.VIMEO -> listOf(
        CredentialFieldSpec("access_token", "Personal Access Token", "", isSecret = true, requiredForDirectTest = true, helper = "Create in Vimeo Developer Portal with 'public' scope"),
        CredentialFieldSpec("client_id", "Client ID (optional)", "", isSecret = false),
        CredentialFieldSpec("client_secret", "Client Secret (optional)", "", isSecret = true)
    )
    IntegrationId.GEMINI -> emptyList()
    IntegrationId.GOOGLE_TRENDS -> emptyList()
}

data class IntegrationState(
    val id: IntegrationId,
    val status: ConnectionStatus = if (!id.requiresCredentials) ConnectionStatus.CONFIGURED_NOT_TESTED else ConnectionStatus.DISCONNECTED,
    val configuredFieldMasks: Map<String, String> = emptyMap(),
    val accountName: String = "",
    val accountId: String? = null,
    val grantedPermissions: List<String> = emptyList(),
    val quotaInfo: String? = null,
    val directPostAvailable: Boolean = false,
    val lastTestedAtMs: Long? = null,
    val lastError: String? = null,
    val isTesting: Boolean = false
) {
    val hasCredentials: Boolean get() = configuredFieldMasks.isNotEmpty()
    val isConnected: Boolean get() = status == ConnectionStatus.CONNECTED
    val isReadyForDiscovery: Boolean get() = when (id) {
        IntegrationId.REDDIT, IntegrationId.GOOGLE_TRENDS -> status != ConnectionStatus.ERROR
        IntegrationId.YOUTUBE -> isConnected || configuredFieldMasks.containsKey("api_key") || configuredFieldMasks.containsKey("access_token")
        else -> isConnected
    }
}

data class IntegrationTestResult(
    val ok: Boolean,
    val status: ConnectionStatus,
    val accountName: String = "",
    val accountId: String? = null,
    val grantedPermissions: List<String> = emptyList(),
    val quotaInfo: String? = null,
    val directPostAvailable: Boolean = false,
    val error: String? = null
)

/**
 * Unified Integrations Manager backed by:
 * - Android Keystore AES-256-GCM (SecureTokenVault) for ALL secret credentials
 * - Local non-secret JSON cache for verification metadata (status, timestamps, permissions, quota)
 * - Existing SocialPlatformApis & GeminiAiRepository clients (zero duplication)
 */
class IntegrationsManager(
    private val appContext: Context,
    private val tokenVault: SecureTokenVault,
    private val socialApis: SocialPlatformApis,
    private val aiRepo: GeminiAiRepository
) {
    private val stateFile: File by lazy { File(appContext.filesDir, "integrations_status_cache.json") }

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    suspend fun loadAllStates(): List<IntegrationState> = withContext(Dispatchers.IO) {
        val cached = readStatusCache()
        IntegrationId.entries.map { id ->
            val masks = mutableMapOf<String, String>()
            id.credentialFields().forEach { field ->
                val raw = tokenVault.getIntegrationField(id.name.lowercase(), field.key)
                if (!raw.isNullOrBlank()) {
                    masks[field.key] = if (field.isSecret) SecureTokenVault.maskSecret(raw) else raw
                }
            }
            val meta = cached[id.name]
            val defaultStatus = when {
                !id.requiresCredentials -> ConnectionStatus.CONFIGURED_NOT_TESTED
                masks.isNotEmpty() -> ConnectionStatus.CONFIGURED_NOT_TESTED
                else -> ConnectionStatus.DISCONNECTED
            }
            // Never report CONNECTED if credentials were removed
            val savedStatus = meta?.optString("status")?.takeIf { it.isNotBlank() }?.let { ConnectionStatus.fromRaw(it) }
            val resolvedStatus = when {
                id.requiresCredentials && masks.isEmpty() -> ConnectionStatus.DISCONNECTED
                savedStatus == ConnectionStatus.CONNECTED && id.requiresCredentials && masks.isEmpty() -> ConnectionStatus.DISCONNECTED
                savedStatus != null -> savedStatus
                else -> defaultStatus
            }
            val perms = meta?.optJSONArray("permissions")?.let { arr ->
                List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
            }.orEmpty()
            IntegrationState(
                id = id,
                status = resolvedStatus,
                configuredFieldMasks = masks,
                accountName = meta?.optString("accountName").orEmpty(),
                accountId = meta?.optString("accountId")?.takeIf { it.isNotBlank() },
                grantedPermissions = perms,
                quotaInfo = meta?.optString("quotaInfo")?.takeIf { it.isNotBlank() },
                directPostAvailable = meta?.optBoolean("directPostAvailable", false) ?: false,
                lastTestedAtMs = meta?.optLong("lastTestedAtMs", 0L)?.takeIf { it > 0L },
                lastError = meta?.optString("lastError")?.takeIf { it.isNotBlank() }
            )
        }
    }

    suspend fun saveFields(id: IntegrationId, values: Map<String, String>) = withContext(Dispatchers.IO) {
        val allowedKeys = id.credentialFields().map { it.key }.toSet()
        values.forEach { (k, v) ->
            if (k in allowedKeys) {
                val trimmed = v.trim()
                // Only overwrite if user entered a non-blank value (empty keeps existing when editing)
                if (trimmed.isNotBlank()) {
                    tokenVault.saveIntegrationField(id.name.lowercase(), k, trimmed)
                }
            }
        }
        // Entering credentials NEVER marks a platform CONNECTED — always requires Test Connection.
        persistStatus(
            id = id,
            status = ConnectionStatus.CONFIGURED_NOT_TESTED,
            accountName = "",
            accountId = null,
            permissions = emptyList(),
            quotaInfo = "Credentials saved encrypted · Tap Test Connection to verify.",
            directPostAvailable = false,
            lastTestedAtMs = null,
            lastError = null
        )
    }

    suspend fun removeCredentials(id: IntegrationId) = withContext(Dispatchers.IO) {
        val fieldKeys = id.credentialFields().map { it.key }
        tokenVault.clearIntegrationFields(id.name.lowercase(), fieldKeys)
        id.serviceType?.let { svc ->
            if (svc != ServiceType.GEMINI) tokenVault.clearPlatformSecrets(svc)
        }
        persistStatus(
            id = id,
            status = if (id.requiresCredentials) ConnectionStatus.DISCONNECTED else ConnectionStatus.CONFIGURED_NOT_TESTED,
            accountName = "",
            accountId = null,
            permissions = emptyList(),
            quotaInfo = if (id.requiresCredentials) null else "Ready to test zero-key public feed",
            directPostAvailable = false,
            lastTestedAtMs = null,
            lastError = null
        )
    }

    suspend fun buildOAuthUrl(id: IntegrationId): Result<String> {
        id.serviceType?.let { svc ->
            if (svc != ServiceType.GEMINI) return socialApis.buildAuthorizationUrl(svc)
        }
        val state = tokenVault.createAndStoreOAuthState(
            when (id) {
                IntegrationId.INSTAGRAM -> ServiceType.FACEBOOK
                else -> ServiceType.YOUTUBE
            }
        )
        return when (id) {
            IntegrationId.INSTAGRAM -> {
                val appId = tokenVault.getIntegrationField("instagram", "app_id")
                    ?: return Result.failure(IllegalStateException("Save your Meta App ID first."))
                val redirect = URLEncoder.encode(
                    tokenVault.getIntegrationField("instagram", "redirect_uri")
                        ?: "crosspostwarrior://oauth/callback/instagram",
                    "UTF-8"
                )
                val scope = URLEncoder.encode("instagram_basic,pages_show_list,instagram_content_publish", "UTF-8")
                Result.success("https://www.facebook.com/v21.0/dialog/oauth?client_id=$appId&redirect_uri=$redirect&response_type=code&scope=$scope&state=$state")
            }
            IntegrationId.PINTEREST -> {
                val appId = tokenVault.getIntegrationField("pinterest", "app_id")
                    ?: return Result.failure(IllegalStateException("Save your Pinterest App ID first."))
                val redirect = URLEncoder.encode(
                    tokenVault.getIntegrationField("pinterest", "redirect_uri")
                        ?: "crosspostwarrior://oauth/callback/pinterest",
                    "UTF-8"
                )
                val scope = URLEncoder.encode("user_accounts:read,pins:read,boards:read", "UTF-8")
                Result.success("https://www.pinterest.com/oauth/?client_id=$appId&redirect_uri=$redirect&response_type=code&scope=$scope&state=$state")
            }
            IntegrationId.REDDIT -> {
                val clientId = tokenVault.getIntegrationField("reddit", "client_id")
                    ?: return Result.failure(IllegalStateException("Reddit public search works zero-key! Add a Reddit OAuth Client ID only if you want account sign-in."))
                val redirect = URLEncoder.encode("crosspostwarrior://oauth/callback/reddit", "UTF-8")
                Result.success("https://www.reddit.com/api/v1/authorize.compact?client_id=$clientId&response_type=code&state=$state&redirect_uri=$redirect&duration=permanent&scope=identity,read")
            }
            else -> Result.failure(IllegalStateException("${id.label} does not use OAuth Connect Account."))
        }
    }

    suspend fun testConnection(id: IntegrationId): IntegrationTestResult = withContext(Dispatchers.IO) {
        val result = try {
            when (id) {
                IntegrationId.YOUTUBE -> testYouTube()
                IntegrationId.FACEBOOK -> wrapSocialVerify(ServiceType.FACEBOOK, "Meta Graph API v21.0")
                IntegrationId.TIKTOK -> wrapSocialVerify(ServiceType.TIKTOK, "TikTok Content Posting API v2")
                IntegrationId.INSTAGRAM -> testInstagram()
                IntegrationId.X -> testX()
                IntegrationId.REDDIT -> testReddit()
                IntegrationId.PINTEREST -> testPinterest()
                IntegrationId.VIMEO -> testVimeo()
                IntegrationId.GEMINI -> testGemini()
                IntegrationId.GOOGLE_TRENDS -> testGoogleTrends()
            }
        } catch (e: Exception) {
            IntegrationTestResult(
                ok = false,
                status = ConnectionStatus.ERROR,
                error = e.localizedMessage ?: "Connection test failed."
            )
        }

        persistStatus(
            id = id,
            status = result.status,
            accountName = result.accountName,
            accountId = result.accountId,
            permissions = result.grantedPermissions,
            quotaInfo = result.quotaInfo,
            directPostAvailable = result.directPostAvailable,
            lastTestedAtMs = System.currentTimeMillis(),
            lastError = result.error
        )
        result
    }

    private suspend fun wrapSocialVerify(service: ServiceType, quotaLabel: String): IntegrationTestResult {
        val v = socialApis.verifyConnection(service)
        return IntegrationTestResult(
            ok = v.ok,
            status = v.status,
            accountName = v.accountName,
            accountId = v.accountId,
            grantedPermissions = v.grantedScopes,
            quotaInfo = if (v.ok) quotaLabel else null,
            directPostAvailable = v.directPostAvailable,
            error = v.error
        )
    }

    private suspend fun testYouTube(): IntegrationTestResult {
        val oauthToken = tokenVault.getIntegrationField("youtube", "access_token")
        val apiKey = tokenVault.getIntegrationField("youtube", "api_key")
        if (!oauthToken.isNullOrBlank()) {
            val v = socialApis.verifyConnection(ServiceType.YOUTUBE)
            if (v.ok) {
                return IntegrationTestResult(
                    ok = true,
                    status = ConnectionStatus.CONNECTED,
                    accountName = v.accountName,
                    accountId = v.accountId,
                    grantedPermissions = v.grantedScopes,
                    quotaInfo = "OAuth active · Publishing & discovery ready",
                    directPostAvailable = true
                )
            }
            if (apiKey.isNullOrBlank()) {
                return IntegrationTestResult(false, v.status, error = v.error)
            }
        }
        if (apiKey.isNullOrBlank()) {
            val hasClientId = !tokenVault.getIntegrationField("youtube", "client_id").isNullOrBlank()
            return IntegrationTestResult(
                ok = false,
                status = if (hasClientId) ConnectionStatus.CONFIGURED_NOT_TESTED else ConnectionStatus.DISCONNECTED,
                error = if (hasClientId) "Client ID saved. Complete OAuth sign-in or add a YouTube Data API Key for discovery."
                else "Enter a YouTube Data API Key (for discovery) or configure OAuth."
            )
        }
        val encKey = URLEncoder.encode(apiKey, "UTF-8")
        val req = Request.Builder()
            .url("https://www.googleapis.com/youtube/v3/videos?part=id&chart=mostPopular&maxResults=1&regionCode=US&key=$encKey")
            .get()
            .build()
        return http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            when {
                resp.isSuccessful -> IntegrationTestResult(
                    ok = true,
                    status = ConnectionStatus.CONNECTED,
                    accountName = "YouTube Data API v3 Key",
                    grantedPermissions = listOf("public_discovery", "video_statistics"),
                    quotaInfo = "API key valid · Default quota ~10,000 units/day"
                )
                resp.code == 403 && body.contains("quotaExceeded", ignoreCase = true) -> IntegrationTestResult(
                    ok = false,
                    status = ConnectionStatus.ERROR,
                    quotaInfo = "Daily quota exceeded",
                    error = "YouTube Data API quota exceeded (HTTP 403). Try again after midnight PT."
                )
                resp.code == 400 || resp.code == 403 -> IntegrationTestResult(
                    ok = false,
                    status = ConnectionStatus.AUTH_REQUIRED,
                    error = "YouTube API key rejected (HTTP ${resp.code}). Confirm YouTube Data API v3 is enabled and key restrictions allow this app."
                )
                else -> IntegrationTestResult(
                    ok = false,
                    status = ConnectionStatus.ERROR,
                    error = "YouTube API HTTP ${resp.code}."
                )
            }
        }
    }

    private suspend fun testInstagram(): IntegrationTestResult {
        val token = tokenVault.getIntegrationField("instagram", "access_token")
            ?: return IntegrationTestResult(
                ok = false,
                status = if (!tokenVault.getIntegrationField("instagram", "app_id").isNullOrBlank()) ConnectionStatus.CONFIGURED_NOT_TESTED else ConnectionStatus.DISCONNECTED,
                error = "Connect via Meta OAuth or save a Page/User Access Token with instagram_basic permission."
            )
        val req = Request.Builder()
            .url("https://graph.facebook.com/v21.0/me/accounts?fields=id,name,instagram_business_account&access_token=${URLEncoder.encode(token, "UTF-8")}")
            .get()
            .build()
        return http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 400 || resp.code == 401) {
                return IntegrationTestResult(false, ConnectionStatus.AUTH_REQUIRED, error = "Meta token invalid or expired (HTTP ${resp.code}).")
            }
            if (!resp.isSuccessful) {
                return IntegrationTestResult(false, ConnectionStatus.ERROR, error = "Meta Graph HTTP ${resp.code}.")
            }
            val data = JSONObject(body).optJSONArray("data") ?: JSONArray()
            for (i in 0 until data.length()) {
                val obj = data.getJSONObject(i)
                val ig = obj.optJSONObject("instagram_business_account")
                if (ig != null && ig.optString("id").isNotBlank()) {
                    return IntegrationTestResult(
                        ok = true,
                        status = ConnectionStatus.CONNECTED,
                        accountName = obj.optString("name", "Instagram Business"),
                        accountId = ig.optString("id"),
                        grantedPermissions = listOf("instagram_basic", "pages_show_list"),
                        quotaInfo = "Linked IG Business account verified"
                    )
                }
            }
            IntegrationTestResult(
                ok = false,
                status = ConnectionStatus.REQUIRES_APPROVAL,
                error = "Token is valid, but no Instagram Business account was found linked to your authorized Facebook Pages."
            )
        }
    }

    private suspend fun testX(): IntegrationTestResult {
        val token = tokenVault.getIntegrationField("x", "bearer_token")
            ?: return IntegrationTestResult(
                ok = false,
                status = ConnectionStatus.DISCONNECTED,
                error = "Paste an X API v2 Bearer Token from the X Developer Portal."
            )
        val req = Request.Builder()
            .url("https://api.x.com/2/users/me")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        return http.newCall(req).execute().use { resp ->
            val remaining = resp.header("x-rate-limit-remaining")
            when {
                resp.isSuccessful -> {
                    val user = JSONObject(resp.body?.string().orEmpty()).optJSONObject("data")
                    val handle = user?.optString("username")?.takeIf { it.isNotBlank() }?.let { "@$it" } ?: "X Account"
                    IntegrationTestResult(
                        ok = true,
                        status = ConnectionStatus.CONNECTED,
                        accountName = handle,
                        accountId = user?.optString("id"),
                        grantedPermissions = listOf("users.read", "tweet.read"),
                        quotaInfo = if (remaining != null) "Rate limit remaining: $remaining" else "X API v2 verified"
                    )
                }
                resp.code == 403 -> {
                    // App-only bearer token cannot call /2/users/me; verify search endpoint reachability
                    testXAppOnlySearch(token)
                }
                resp.code == 401 -> IntegrationTestResult(false, ConnectionStatus.AUTH_REQUIRED, error = "X Bearer Token rejected (HTTP 401).")
                resp.code == 429 -> IntegrationTestResult(false, ConnectionStatus.ERROR, quotaInfo = "Rate limited (429)", error = "X API rate limit reached.")
                else -> IntegrationTestResult(false, ConnectionStatus.ERROR, error = "X API HTTP ${resp.code}.")
            }
        }
    }

    private fun testXAppOnlySearch(token: String): IntegrationTestResult {
        val req = Request.Builder()
            .url("https://api.x.com/2/tweets/search/recent?query=video&max_results=10")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        return http.newCall(req).execute().use { resp ->
            val remaining = resp.header("x-rate-limit-remaining")
            when {
                resp.isSuccessful -> IntegrationTestResult(
                    ok = true,
                    status = ConnectionStatus.CONNECTED,
                    accountName = "X App-Only Bearer",
                    grantedPermissions = listOf("recent_search"),
                    quotaInfo = if (remaining != null) "Search quota remaining: $remaining" else "Recent search active"
                )
                resp.code == 403 -> IntegrationTestResult(
                    ok = false,
                    status = ConnectionStatus.REQUIRES_APPROVAL,
                    error = "X Free tier does not include search access (HTTP 403). Upgrade to X API Basic/Pro tier."
                )
                else -> IntegrationTestResult(false, ConnectionStatus.ERROR, error = "X Search HTTP ${resp.code}.")
            }
        }
    }

    private suspend fun testReddit(): IntegrationTestResult {
        val token = tokenVault.getIntegrationField("reddit", "access_token")
        return if (!token.isNullOrBlank()) {
            val req = Request.Builder()
                .url("https://oauth.reddit.com/api/v1/me")
                .header("Authorization", "Bearer $token")
                .header("User-Agent", "android:com.aistudio.crosspostwarrior:v2.1")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val name = JSONObject(resp.body?.string().orEmpty()).optString("name", "Reddit User")
                    IntegrationTestResult(
                        ok = true,
                        status = ConnectionStatus.CONNECTED,
                        accountName = "u/$name",
                        grantedPermissions = listOf("identity", "read"),
                        quotaInfo = "OAuth active · Higher rate limit"
                    )
                } else {
                    IntegrationTestResult(false, ConnectionStatus.AUTH_REQUIRED, error = "Reddit OAuth HTTP ${resp.code}. Clear token to use zero-key public feed.")
                }
            }
        } else {
            val req = Request.Builder()
                .url("https://www.reddit.com/search.json?q=video&limit=1&raw_json=1")
                .header("User-Agent", "android:com.aistudio.crosspostwarrior:v2.1")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    IntegrationTestResult(
                        ok = true,
                        status = ConnectionStatus.CONNECTED,
                        accountName = "Public JSON Feed (No Key)",
                        grantedPermissions = listOf("public_search"),
                        quotaInfo = "Reachable · Zero-key read-only feed"
                    )
                } else {
                    IntegrationTestResult(false, ConnectionStatus.ERROR, error = "Reddit public feed HTTP ${resp.code}.")
                }
            }
        }
    }

    private suspend fun testPinterest(): IntegrationTestResult {
        val token = tokenVault.getIntegrationField("pinterest", "access_token")
            ?: return IntegrationTestResult(
                ok = false,
                status = if (!tokenVault.getIntegrationField("pinterest", "app_id").isNullOrBlank()) ConnectionStatus.CONFIGURED_NOT_TESTED else ConnectionStatus.DISCONNECTED,
                error = "Connect via Pinterest OAuth or enter a valid Access Token."
            )
        val req = Request.Builder()
            .url("https://api.pinterest.com/v5/user_account")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        return http.newCall(req).execute().use { resp ->
            when {
                resp.isSuccessful -> {
                    val j = JSONObject(resp.body?.string().orEmpty())
                    IntegrationTestResult(
                        ok = true,
                        status = ConnectionStatus.CONNECTED,
                        accountName = j.optString("username", "Pinterest Account"),
                        grantedPermissions = listOf("user_accounts:read", "pins:read"),
                        quotaInfo = "Pinterest API v5 verified"
                    )
                }
                resp.code == 401 -> IntegrationTestResult(false, ConnectionStatus.AUTH_REQUIRED, error = "Pinterest token expired or invalid (401).")
                resp.code == 403 -> IntegrationTestResult(false, ConnectionStatus.REQUIRES_APPROVAL, error = "Pinterest app approval required for this endpoint (403).")
                else -> IntegrationTestResult(false, ConnectionStatus.ERROR, error = "Pinterest API HTTP ${resp.code}.")
            }
        }
    }

    private suspend fun testVimeo(): IntegrationTestResult {
        val token = tokenVault.getIntegrationField("vimeo", "access_token")
            ?: return IntegrationTestResult(
                ok = false,
                status = ConnectionStatus.DISCONNECTED,
                error = "Paste a Vimeo Personal Access Token with 'public' scope."
            )
        val req = Request.Builder()
            .url("https://api.vimeo.com/me")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.vimeo.*+json;version=3.4")
            .get()
            .build()
        return http.newCall(req).execute().use { resp ->
            val rem = resp.header("X-RateLimit-Remaining")
            when {
                resp.isSuccessful -> {
                    val j = JSONObject(resp.body?.string().orEmpty())
                    IntegrationTestResult(
                        ok = true,
                        status = ConnectionStatus.CONNECTED,
                        accountName = j.optString("name", "Vimeo Account"),
                        accountId = j.optString("uri").substringAfterLast('/'),
                        grantedPermissions = listOf("public", "video_search"),
                        quotaInfo = if (rem != null) "Rate limit remaining: $rem" else "Vimeo API v3.4 verified"
                    )
                }
                resp.code == 401 -> IntegrationTestResult(false, ConnectionStatus.AUTH_REQUIRED, error = "Vimeo token rejected (HTTP 401).")
                else -> IntegrationTestResult(false, ConnectionStatus.ERROR, error = "Vimeo API HTTP ${resp.code}.")
            }
        }
    }

    private suspend fun testGemini(): IntegrationTestResult {
        return aiRepo.testConnection().fold(
            onSuccess = {
                IntegrationTestResult(
                    ok = true,
                    status = ConnectionStatus.CONNECTED,
                    accountName = "Firebase AI Logic (App Check)",
                    grantedPermissions = listOf("text_generation", "research_analysis"),
                    quotaInfo = "Server-managed · No client key required"
                )
            },
            onFailure = { err ->
                IntegrationTestResult(
                    ok = false,
                    status = ConnectionStatus.ERROR,
                    error = err.localizedMessage ?: "Firebase AI Logic check failed."
                )
            }
        )
    }

    private fun testGoogleTrends(): IntegrationTestResult {
        val req = Request.Builder()
            .url("https://trends.google.com/trending/rss?geo=US")
            .header("User-Agent", "CrosspostWarrior/2.1")
            .get()
            .build()
        return http.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) {
                IntegrationTestResult(
                    ok = true,
                    status = ConnectionStatus.CONNECTED,
                    accountName = "Google Trends RSS (No Key)",
                    grantedPermissions = listOf("daily_trending_rss"),
                    quotaInfo = "Reachable · Zero-key public feed"
                )
            } else {
                IntegrationTestResult(false, ConnectionStatus.ERROR, error = "Google Trends RSS HTTP ${resp.code}.")
            }
        }
    }

    private fun readStatusCache(): Map<String, JSONObject> = runCatching {
        if (!stateFile.exists()) return emptyMap()
        val root = JSONObject(stateFile.readText())
        val map = mutableMapOf<String, JSONObject>()
        root.keys().forEach { key ->
            root.optJSONObject(key)?.let { map[key] = it }
        }
        map
    }.getOrDefault(emptyMap())

    private fun persistStatus(
        id: IntegrationId,
        status: ConnectionStatus,
        accountName: String,
        accountId: String?,
        permissions: List<String>,
        quotaInfo: String?,
        directPostAvailable: Boolean,
        lastTestedAtMs: Long?,
        lastError: String?
    ) {
        runCatching {
            val root = if (stateFile.exists()) runCatching { JSONObject(stateFile.readText()) }.getOrDefault(JSONObject()) else JSONObject()
            val entry = JSONObject().apply {
                put("status", status.name)
                put("accountName", accountName)
                put("accountId", accountId ?: "")
                put("permissions", JSONArray(permissions))
                put("quotaInfo", quotaInfo ?: "")
                put("directPostAvailable", directPostAvailable)
                put("lastTestedAtMs", lastTestedAtMs ?: 0L)
                put("lastError", lastError ?: "")
            }
            root.put(id.name, entry)
            stateFile.writeText(root.toString())
        }
    }
}
