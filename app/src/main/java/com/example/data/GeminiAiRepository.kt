package com.example.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

private const val TAG = "GeminiAiRepository"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

internal fun stripMarkdownCodeFences(raw: String): String {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("```")) return trimmed
    val withoutStart = trimmed.removePrefix("```json").removePrefix("```JSON").removePrefix("```")
    return withoutStart.removeSuffix("```").trim()
}

internal fun formatAiError(error: Throwable): String {
    val msg = error.message.orEmpty()
    val lower = msg.lowercase()
    return when {
        "app check" in lower || "403" in lower || "unauthenticated" in lower || "permission_denied" in lower ->
            "Firebase App Check rejected this Gemini request (HTTP 403). If running a sideloaded debug build, register the Logcat debug token in Firebase Console -> App Check."
        error is QuotaExceededException || "429" in lower || "resource_exhausted" in lower || "quota" in lower || "rate limit" in lower ->
            "Gemini rate limit or quota reached. Wait a moment and try again."
        error is RequestTimeoutException || error is TimeoutCancellationException || error is SocketTimeoutException || "504" in lower || "deadline exceeded" in lower ->
            "Gemini request timed out. Check your connection and try again."
        error is UnknownHostException || error is ConnectException || error is IOException ->
            "Unable to reach Firebase AI Logic. Check your internet connection and retry."
        error is JSONException ->
            "Gemini returned an unexpected response format. Please retry the request."
        error is IllegalStateException || error is IllegalArgumentException ->
            msg.ifBlank { "Gemini AI request could not be completed." }
        else -> msg.ifBlank { "Gemini AI request failed. Please try again." }
    }
}

data class GeneratedOptimizationResult(
    val title: String,
    val alternateTitles: List<String>,
    val description: String,
    val hashtags: List<String>,
    val shortCaption: String,
    val longCaption: String,
    val subjectSummary: String,
    val targetAudience: String,
    val recommendedCategory: String,
    val improvements: List<String>,
    val qualityScore: Int,
    val titleScore: Int,
    val descriptionScore: Int,
    val keywordScore: Int,
    val audienceScore: Int,
    val completenessScore: Int,
    val scoreRationale: String
)

data class GeneratedProposalResult(
    val problem: String,
    val proposedChange: String,
    val expectedBenefit: String,
    val risks: String,
    val testingProcedure: String,
    val targetPlatform: String
)

data class AiResearchMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val groundedVideoCount: Int = 0
)

/**
 * Routes all Gemini requests through Firebase AI Logic (App Check protected, no API key).
 * Uses gemini-4-hydrogen (ThinkingLevel.LOW) primary with automatic failover to
 * gemini-3.5-flash-lite (ThinkingLevel.MINIMAL) on transient failures only.
 */
class GeminiAiRepository {

    private val optimizationSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string("Best optimized non-clickbait title for the platform"),
            "alternateTitles" to Schema.array(Schema.string(), "3-4 alternative title options"),
            "description" to Schema.string("Platform-appropriate description with natural keywords"),
            "hashtags" to Schema.array(Schema.string(), "5-8 relevant non-spam hashtags without # duplicates"),
            "shortCaption" to Schema.string("Concise punchy caption"),
            "longCaption" to Schema.string("Storytelling longer caption"),
            "subjectSummary" to Schema.string("Identified subject and core topic"),
            "targetAudience" to Schema.string("Primary audience persona"),
            "recommendedCategory" to Schema.string("Recommended platform category"),
            "improvements" to Schema.array(Schema.string(), "3 actionable content improvements"),
            "qualityScore" to Schema.integer("Overall metadata quality score 0-100"),
            "titleScore" to Schema.integer("Title clarity score 0-100"),
            "descriptionScore" to Schema.integer("Description relevance score 0-100"),
            "keywordScore" to Schema.integer("Keyword relevance score 0-100"),
            "audienceScore" to Schema.integer("Audience suitability score 0-100"),
            "completenessScore" to Schema.integer("Metadata completeness score 0-100"),
            "scoreRationale" to Schema.string("Clear explanation of the scores and recommendations")
        )
    )

    private val proposalSchema = Schema.obj(
        properties = mapOf(
            "problem" to Schema.string("Concrete issue found in current publishing/analytics data"),
            "proposedChange" to Schema.string("Specific change to metadata, timing, or platform mix"),
            "expectedBenefit" to Schema.string("Expected impact on views or engagement"),
            "risks" to Schema.string("Trade-offs or risks to monitor"),
            "testingProcedure" to Schema.string("How the creator can A/B test or verify the change"),
            "targetPlatform" to Schema.string("YOUTUBE, FACEBOOK, TIKTOK, or ALL")
        )
    )

    private val viralAnalysisSchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string("Concise synthesis of patterns strictly from the provided real videos"),
            "winningHooks" to Schema.array(Schema.string(), "3-5 observable title/hook patterns from the retrieved videos"),
            "emergingNiches" to Schema.array(Schema.string(), "3-5 specific niche angles derived from the retrieved list"),
            "recommendedHashtags" to Schema.array(Schema.string(), "6-10 relevant non-spam hashtags"),
            "recommendedKeywords" to Schema.array(Schema.string(), "6-10 SEO keywords matching the topic"),
            "contentStrategy" to Schema.string("Practical original-content production strategy (never re-uploading others' copyrighted work)")
        )
    )

    private fun buildJsonModel(modelName: String, level: ThinkingLevel, schema: Schema): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            }
        )

    private val primaryOptimizationModel by lazy {
        buildJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, optimizationSchema)
    }

    private val fallbackOptimizationModel by lazy {
        buildJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, optimizationSchema)
    }

    private val primaryProposalModel by lazy {
        buildJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, proposalSchema)
    }

    private val fallbackProposalModel by lazy {
        buildJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, proposalSchema)
    }

    private val primaryViralModel by lazy {
        buildJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, viralAnalysisSchema)
    }

    private val fallbackViralModel by lazy {
        buildJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, viralAnalysisSchema)
    }

    private val primaryTextModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            }
        )
    }

    private val fallbackTextModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            }
        )
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) || TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; failing over to flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary model transient error; failing over to flash-lite", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun testConnection(): Result<String> = try {
        val text = runWithFallback(primaryTextModel, fallbackTextModel) { model ->
            val buf = StringBuilder()
            model.generateContentStream("Respond with exactly: READY").collect { chunk ->
                chunk.text?.let { buf.append(it) }
            }
            buf.toString().trim()
        }
        if (text.isNotBlank()) Result.success(text)
        else Result.failure(IllegalStateException("Gemini returned an empty response."))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Gemini connection test failed", e)
        Result.failure(IllegalStateException(formatAiError(e), e))
    }

    suspend fun optimizeForPlatform(
        video: VideoRecord,
        platform: Platform,
        tone: String,
        onPartialProgress: (Int) -> Unit = {}
    ): Result<GeneratedOptimizationResult> = try {
        val prompt = """
            You are Crosspost Warrior's video content optimization strategist.
            Optimize metadata specifically for ${platform.label} (respect platform norms and limits).
            Avoid misleading clickbait, avoid hashtag spam, and keep copy authentic and high-retention.

            Video Context:
            - Title: ${video.title}
            - Filename: ${video.filename}
            - Category: ${video.category}
            - Tags: ${video.tags.joinToString(", ").ifBlank { "none" }}
            - Aspect Ratio: ${video.aspectRatio} (${video.width}x${video.height})
            - Duration: ${formatDuration(video.durationMs)}
            - Creator Notes: ${video.notes.orEmpty().ifBlank { "none" }}
            - Desired Tone: $tone

            Provide honest, explainable 0-100 quality scores across title clarity, description relevance,
            keywords, audience fit, and completeness, plus actionable improvements.
        """.trimIndent()

        val jsonText = runWithFallback(primaryOptimizationModel, fallbackOptimizationModel) { model ->
            val buf = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text.orEmpty()
                if (delta.isNotEmpty()) {
                    buf.append(delta)
                    onPartialProgress(buf.length)
                }
            }
            buf.toString()
        }

        val cleanedJson = stripMarkdownCodeFences(jsonText)
        if (cleanedJson.isBlank()) {
            return Result.failure(IllegalStateException("Gemini returned empty optimization JSON."))
        }

        val json = JSONObject(cleanedJson)
        val altArr = json.optJSONArray("alternateTitles")
        val hashArr = json.optJSONArray("hashtags")
        val impArr = json.optJSONArray("improvements")

        Result.success(
            GeneratedOptimizationResult(
                title = json.optString("title", video.title),
                alternateTitles = List(altArr?.length() ?: 0) { altArr!!.optString(it) }.filter { it.isNotBlank() },
                description = json.optString("description", ""),
                hashtags = List(hashArr?.length() ?: 0) { hashArr!!.optString(it) }.filter { it.isNotBlank() },
                shortCaption = json.optString("shortCaption", ""),
                longCaption = json.optString("longCaption", ""),
                subjectSummary = json.optString("subjectSummary", ""),
                targetAudience = json.optString("targetAudience", ""),
                recommendedCategory = json.optString("recommendedCategory", video.category),
                improvements = List(impArr?.length() ?: 0) { impArr!!.optString(it) }.filter { it.isNotBlank() },
                qualityScore = json.optInt("qualityScore", 0).coerceIn(0, 100),
                titleScore = json.optInt("titleScore", 0).coerceIn(0, 100),
                descriptionScore = json.optInt("descriptionScore", 0).coerceIn(0, 100),
                keywordScore = json.optInt("keywordScore", 0).coerceIn(0, 100),
                audienceScore = json.optInt("audienceScore", 0).coerceIn(0, 100),
                completenessScore = json.optInt("completenessScore", 0).coerceIn(0, 100),
                scoreRationale = json.optString("scoreRationale", "")
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Gemini optimization failed", e)
        Result.failure(IllegalStateException(formatAiError(e), e))
    }

    suspend fun brainstormResearchIdeas(topic: String, onStream: (String) -> Unit): Result<String> = try {
        val prompt = """
            Provide 5 concise, high-potential short-form and long-form video content ideas for: "$topic".
            Include target platform fit (YouTube, Facebook Reels, TikTok) and one crisp keyword angle per idea.
            Keep formatting clean and scannable in plain text.
        """.trimIndent()
        val full = runWithFallback(primaryTextModel, fallbackTextModel) { model ->
            val buf = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text.orEmpty()
                if (delta.isNotEmpty()) {
                    buf.append(delta)
                    onStream(buf.toString())
                }
            }
            buf.toString()
        }
        if (full.isNotBlank()) Result.success(full)
        else Result.failure(IllegalStateException("Gemini returned no brainstorm ideas."))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Gemini brainstorm failed", e)
        Result.failure(IllegalStateException(formatAiError(e), e))
    }

    suspend fun generateImprovementProposal(
        videosCount: Int,
        publishedCount: Int,
        failedCount: Int,
        analyticsSummary: String
    ): Result<GeneratedProposalResult> = try {
        val prompt = """
            Analyze this creator's real Crosspost Warrior performance snapshot and propose ONE concrete,
            measurable improvement to workflow, titles, descriptions, or platform strategy.
            Do NOT invent unavailable metrics; ground recommendations only in the data below:
            - Imported videos: $videosCount
            - Published jobs: $publishedCount
            - Failed jobs: $failedCount
            - Real analytics summary: $analyticsSummary
        """.trimIndent()

        val jsonText = runWithFallback(primaryProposalModel, fallbackProposalModel) { model ->
            val buf = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buf.append(chunk.text.orEmpty())
            }
            buf.toString()
        }
        val cleanedJson = stripMarkdownCodeFences(jsonText)
        if (cleanedJson.isBlank()) {
            return Result.failure(IllegalStateException("Gemini returned empty proposal JSON."))
        }
        val json = JSONObject(cleanedJson)
        Result.success(
            GeneratedProposalResult(
                problem = json.optString("problem", "Insufficient performance data tracked yet."),
                proposedChange = json.optString("proposedChange", ""),
                expectedBenefit = json.optString("expectedBenefit", ""),
                risks = json.optString("risks", ""),
                testingProcedure = json.optString("testingProcedure", ""),
                targetPlatform = json.optString("targetPlatform", "ALL")
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Proposal generation failed", e)
        Result.failure(IllegalStateException(formatAiError(e), e))
    }

    /**
     * Analyzes ONLY real retrieved discovery videos (never fabricates videos or statistics).
     */
    suspend fun analyzeDiscoveredVideos(videos: List<DiscoveredVideo>): Result<ViralAnalysisResult> = try {
        if (videos.isEmpty()) {
            return Result.failure(IllegalArgumentException("Fetch real videos in Viral Discovery before running analysis."))
        }
        val contextLines = videos.take(15).joinToString("\n") { v ->
            val viewsStr = if (v.viewCount > 0) "${v.viewCount} views" else "views unavailable"
            val engStr = v.engagementRate?.let { "%.2f%% eng".format(it) } ?: "eng unavailable"
            "- [${v.source}] \"${v.title}\" by ${v.channelTitle.ifBlank { "Unknown" }} ($viewsStr, $engStr, ${formatDuration(v.durationMs)})"
        }
        val prompt = """
            You are Crosspost Warrior's Viral Intelligence analyst.
            Analyze ONLY the real retrieved videos listed below. Do NOT invent video titles, channels, view counts, or statistics that are not listed.
            Focus on transferable hook structures, niches, keywords, and original video ideas the creator can produce lawfully.

            Retrieved Videos (${videos.size}):
            $contextLines
        """.trimIndent()

        val jsonText = runWithFallback(primaryViralModel, fallbackViralModel) { model ->
            val buf = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buf.append(chunk.text.orEmpty())
            }
            buf.toString()
        }
        val cleanedJson = stripMarkdownCodeFences(jsonText)
        if (cleanedJson.isBlank()) {
            return Result.failure(IllegalStateException("Gemini returned empty viral analysis JSON."))
        }
        val json = JSONObject(cleanedJson)
        fun readList(key: String): List<String> {
            val arr = json.optJSONArray(key) ?: return emptyList()
            return List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        }
        Result.success(
            ViralAnalysisResult(
                summary = json.optString("summary", ""),
                winningHooks = readList("winningHooks"),
                emergingNiches = readList("emergingNiches"),
                recommendedHashtags = readList("recommendedHashtags"),
                recommendedKeywords = readList("recommendedKeywords"),
                contentStrategy = json.optString("contentStrategy", ""),
                analyzedCount = videos.size
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Viral video analysis failed", e)
        Result.failure(IllegalStateException(formatAiError(e), e))
    }

    /**
     * Natural-language research assistant grounded strictly in the creator's retrieved discovery results
     * and library inventory. Explicitly refuses to fabricate videos or metrics.
     */
    suspend fun askResearchAssistant(
        question: String,
        country: String,
        language: String,
        discoveredVideos: List<DiscoveredVideo>,
        libraryVideos: List<VideoRecord>,
        onStream: (String) -> Unit
    ): Result<String> = try {
        val discoveryContext = if (discoveredVideos.isEmpty()) {
            "No live Viral Discovery results are currently loaded. Explicitly note this if asked about specific trending videos or numbers; do NOT invent videos or view counts."
        } else {
            discoveredVideos.take(12).joinToString("\n") { v ->
                "- \"${v.title}\" | ${v.channelTitle} | ${BulkUrlParser.formatCompactCount(v.viewCount)} views | ${v.engagementRate?.let { "%.2f%%".format(it) } ?: "n/a"} eng | ${v.source}"
            }
        }
        val libraryContext = if (libraryVideos.isEmpty()) {
            "Content Library currently has 0 videos."
        } else {
            "Content Library (${libraryVideos.size} videos): " +
                libraryVideos.take(10).joinToString("; ") { "${it.title} (${it.category}, ${it.aspectRatio})" }
        }
        val prompt = """
            You are Crosspost Warrior's Gemini AI Research Assistant.
            Target Region: $country | Language: $language.
            GROUNDING RULES:
            - Never invent specific video titles, channels, view counts, or engagement percentages.
            - Clearly distinguish between observable facts in the retrieved data below and general creative strategy advice.
            - Recommend original, lawful, high-retention content angles (YouTube, Facebook Pages, TikTok).

            Real Retrieved Discovery Data:
            $discoveryContext

            Creator Library Context:
            $libraryContext

            User Question:
            $question
        """.trimIndent()

        val full = runWithFallback(primaryTextModel, fallbackTextModel) { model ->
            val buf = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text.orEmpty()
                if (delta.isNotEmpty()) {
                    buf.append(delta)
                    onStream(buf.toString())
                }
            }
            buf.toString()
        }
        if (full.isNotBlank()) Result.success(full)
        else Result.failure(IllegalStateException("Gemini returned an empty research response."))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Research assistant failed", e)
        Result.failure(IllegalStateException(formatAiError(e), e))
    }
}
