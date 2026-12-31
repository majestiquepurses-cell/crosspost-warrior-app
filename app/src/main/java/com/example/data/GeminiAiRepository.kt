package com.example.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.IOException

private const val TAG = "GeminiAiRepository"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

enum class AiFailureCategory(val label: String) {
    APP_CHECK("App Check rejected the request"),
    AUTHENTICATION("Firebase authentication failed"),
    CONFIGURATION("Firebase AI Logic is not configured"),
    PERMISSION("Firebase AI Logic access was denied"),
    QUOTA("Gemini quota or rate limit exceeded"),
    MODEL_UNAVAILABLE("Gemini model is unavailable"),
    INVALID_REQUEST("Gemini rejected the request"),
    NETWORK("Network connection failed"),
    TIMEOUT("Gemini request timed out"),
    EMPTY_RESPONSE("Gemini returned an empty response"),
    INVALID_RESPONSE("Gemini returned an invalid response"),
    SERVER("Firebase AI Logic server error"),
    UNKNOWN("Firebase AI Logic request failed")
}

object AiFailureClassifier {
    private val httpCode = Regex("""(?:HTTP(?: status)?\s*|code[=: ]+)(\d{3})""", RegexOption.IGNORE_CASE)

    fun classify(error: Throwable): AiFailureCategory {
        val chain = generateSequence(error) { it.cause }.toList()
        val messages = chain.joinToString(" ") { "${it.javaClass.simpleName} ${it.message.orEmpty()}" }
            .lowercase()
        val code = httpCode.find(messages)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return when {
            "app check" in messages || "app_check" in messages || "appcheck" in messages ->
                AiFailureCategory.APP_CHECK
            "firebaseauth" in messages || "unauthenticated" in messages || code == 401 ->
                AiFailureCategory.AUTHENTICATION
            "api key" in messages || "api_key" in messages || "not enabled" in messages ||
                "configuration" in messages || "billing" in messages ->
                AiFailureCategory.CONFIGURATION
            "empty response" in messages -> AiFailureCategory.EMPTY_RESPONSE
            "missing required field" in messages || "invalid score" in messages ||
                "jsonexception" in messages || "malformed json" in messages ->
                AiFailureCategory.INVALID_RESPONSE
            code == 429 || "quota" in messages || "resource exhausted" in messages ||
                "resource_exhausted" in messages || "rate limit" in messages ->
                AiFailureCategory.QUOTA
            code == 404 || "model not found" in messages || "model is not found" in messages ->
                AiFailureCategory.MODEL_UNAVAILABLE
            code == 400 || "invalid argument" in messages || "bad request" in messages ->
                AiFailureCategory.INVALID_REQUEST
            code == 403 || "permission denied" in messages || "forbidden" in messages ->
                AiFailureCategory.PERMISSION
            error is TimeoutCancellationException || "timeout" in messages || "deadline exceeded" in messages ->
                AiFailureCategory.TIMEOUT
            chain.any { it is IOException } || "unknownhost" in messages ||
                "no network" in messages || "connection reset" in messages ->
                AiFailureCategory.NETWORK
            code != null && code >= 500 || "unavailable" in messages || "overloaded" in messages ->
                AiFailureCategory.SERVER
            else -> AiFailureCategory.UNKNOWN
        }
    }

    fun userMessage(error: Throwable): String {
        val category = classify(error)
        val code = httpCode.find(generateSequence(error) { it.cause }.joinToString(" ") { it.message.orEmpty() })
            ?.groupValues?.getOrNull(1)
        val codeSuffix = code?.let { " (HTTP $it)" }.orEmpty()
        val detail = when (category) {
            AiFailureCategory.APP_CHECK ->
                "Register this app's current Firebase App Check debug token, or verify Play Integrity setup."
            AiFailureCategory.AUTHENTICATION -> "Sign in again and retry."
            AiFailureCategory.CONFIGURATION ->
                "Enable Firebase AI Logic and the Gemini Developer API for the Firebase project."
            AiFailureCategory.PERMISSION ->
                "Check Firebase AI Logic provider access, App Check enforcement, and project permissions."
            AiFailureCategory.QUOTA -> "Check the Gemini API quota and retry after the reset."
            AiFailureCategory.MODEL_UNAVAILABLE -> "Check the model availability for the configured Gemini provider."
            AiFailureCategory.INVALID_REQUEST -> "Review the request and structured response schema."
            AiFailureCategory.NETWORK -> "Check connectivity and retry."
            AiFailureCategory.TIMEOUT -> "The service did not respond in time; retry."
            AiFailureCategory.EMPTY_RESPONSE -> "Retry the request; no generated content was received."
            AiFailureCategory.INVALID_RESPONSE -> "Retry; the returned content did not match the required response format."
            AiFailureCategory.SERVER -> "Firebase AI Logic or Gemini is temporarily unavailable; retry."
            AiFailureCategory.UNKNOWN -> "Review diagnostic logs for the underlying Firebase AI Logic error."
        }
        return "${category.label}$codeSuffix. $detail"
    }

    fun shouldRetryWithFallback(error: Throwable): Boolean = when (classify(error)) {
        AiFailureCategory.MODEL_UNAVAILABLE,
        AiFailureCategory.NETWORK,
        AiFailureCategory.TIMEOUT,
        AiFailureCategory.SERVER -> true
        AiFailureCategory.APP_CHECK,
        AiFailureCategory.AUTHENTICATION,
        AiFailureCategory.CONFIGURATION,
        AiFailureCategory.PERMISSION,
        AiFailureCategory.QUOTA,
        AiFailureCategory.INVALID_REQUEST,
        AiFailureCategory.EMPTY_RESPONSE,
        AiFailureCategory.INVALID_RESPONSE,
        AiFailureCategory.UNKNOWN -> false
    }
}

interface AiGenerationClient {
    suspend fun generate(
        modelName: String,
        prompt: String,
        schema: Schema?,
        onChunk: (String) -> Unit
    )
}

class FirebaseAiGenerationClient : AiGenerationClient {
    override suspend fun generate(
        modelName: String,
        prompt: String,
        schema: Schema?,
        onChunk: (String) -> Unit
    ) {
        val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                if (schema != null) {
                    responseMimeType = "application/json"
                    responseSchema = schema
                    maxOutputTokens = 4096
                }
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            }
        )
        model.generateContentStream(prompt).collect { chunk ->
            chunk.text?.let(onChunk)
        }
    }
}

class AiRequestException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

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
 * Routes Gemini requests through Firebase AI Logic and the Google AI backend.
 * A real endpoint probe is required before reporting a connected state.
 */
class GeminiAiRepository(
    private val generationClient: AiGenerationClient = FirebaseAiGenerationClient()
) {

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

    private suspend fun generateWithFallback(
        prompt: String,
        schema: Schema? = null,
        onPartial: (String) -> Unit = {}
    ): String {
        val primary = "gemini-2.5-flash"
        val fallback = "gemini-2.5-flash-lite"
        try {
            val result = StringBuilder()
            withTimeout(PRIMARY_TIMEOUT_MS) {
                generationClient.generate(primary, prompt, schema) { delta ->
                    result.append(delta)
                    onPartial(result.toString())
                }
            }
            return result.toString()
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; trying fallback model.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!AiFailureClassifier.shouldRetryWithFallback(e)) throw e
            Log.w(TAG, "Primary model failed (${AiFailureClassifier.classify(e)}); trying fallback model.", e)
        }
        val result = StringBuilder()
        try {
            withTimeout(FALLBACK_TIMEOUT_MS) {
                generationClient.generate(fallback, prompt, schema) { delta ->
                    result.append(delta)
                    onPartial(result.toString())
                }
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw AiRequestException(AiFailureClassifier.userMessage(e), e)
        }
        return result.toString()
    }

    private fun diagnosed(operation: String, error: Exception): AiRequestException {
        Log.e(TAG, "$operation failed; category=${AiFailureClassifier.classify(error)}", error)
        return AiRequestException("${AiFailureClassifier.userMessage(error)} [$operation]", error)
    }

    private fun requiredText(json: JSONObject, field: String): String =
        json.optString(field).takeIf { it.isNotBlank() && it != "null" }
            ?: throw AiRequestException("Gemini response is missing required field '$field'.")

    private fun parseOptimization(jsonText: String, video: VideoRecord): GeneratedOptimizationResult {
        val json = JSONObject(jsonText)
        val altArr = json.optJSONArray("alternateTitles")
        val hashArr = json.optJSONArray("hashtags")
        val impArr = json.optJSONArray("improvements")
        fun score(field: String): Int {
            if (!json.has(field) || json.isNull(field)) {
                throw AiRequestException("Gemini response is missing required score '$field'.")
            }
            val value = json.optInt(field, -1)
            if (value !in 0..100) throw AiRequestException("Gemini returned an invalid score '$field'.")
            return value
        }
        return GeneratedOptimizationResult(
            title = requiredText(json, "title"),
            alternateTitles = List(altArr?.length() ?: 0) { altArr!!.optString(it) }.filter { it.isNotBlank() },
            description = requiredText(json, "description"),
            hashtags = List(hashArr?.length() ?: 0) { hashArr!!.optString(it) }.filter { it.isNotBlank() },
            shortCaption = requiredText(json, "shortCaption"),
            longCaption = requiredText(json, "longCaption"),
            subjectSummary = requiredText(json, "subjectSummary"),
            targetAudience = requiredText(json, "targetAudience"),
            recommendedCategory = json.optString("recommendedCategory").ifBlank { video.category },
            improvements = List(impArr?.length() ?: 0) { impArr!!.optString(it) }.filter { it.isNotBlank() },
            qualityScore = score("qualityScore"),
            titleScore = score("titleScore"),
            descriptionScore = score("descriptionScore"),
            keywordScore = score("keywordScore"),
            audienceScore = score("audienceScore"),
            completenessScore = score("completenessScore"),
            scoreRationale = requiredText(json, "scoreRationale")
        )
    }

    suspend fun testConnection(): Result<String> = try {
        val text = generateWithFallback("Reply with exactly the single word READY.").trim()
        if (text.equals("READY", ignoreCase = true)) Result.success(text)
        else Result.failure(
            AiRequestException(
                if (text.isBlank()) AiFailureClassifier.userMessage(IllegalStateException("empty response"))
                else "Gemini connection test returned an unexpected response; expected READY. The service is not marked connected."
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(diagnosed("connection test", e))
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

        val jsonText = generateWithFallback(prompt, optimizationSchema) { partial ->
            onPartialProgress(partial.length)
        }

        if (jsonText.isBlank()) {
            return Result.failure(AiRequestException(AiFailureClassifier.userMessage(IllegalStateException("empty response"))))
        }

        Result.success(parseOptimization(jsonText, video))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(diagnosed("metadata optimization", e))
    }

    suspend fun brainstormResearchIdeas(topic: String, onStream: (String) -> Unit): Result<String> = try {
        val prompt = """
            Provide 5 concise, high-potential short-form and long-form video content ideas for: "$topic".
            Include target platform fit (YouTube, Facebook Reels, TikTok) and one crisp keyword angle per idea.
            Keep formatting clean and scannable in plain text.
        """.trimIndent()
        val full = generateWithFallback(prompt, onPartial = onStream)
        if (full.isNotBlank()) Result.success(full)
        else Result.failure(AiRequestException(AiFailureClassifier.userMessage(IllegalStateException("empty response"))))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(diagnosed("research brainstorm", e))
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

        val jsonText = generateWithFallback(prompt, proposalSchema)
        val json = JSONObject(jsonText)
        Result.success(
            GeneratedProposalResult(
                problem = requiredText(json, "problem"),
                proposedChange = requiredText(json, "proposedChange"),
                expectedBenefit = requiredText(json, "expectedBenefit"),
                risks = requiredText(json, "risks"),
                testingProcedure = requiredText(json, "testingProcedure"),
                targetPlatform = requiredText(json, "targetPlatform")
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(diagnosed("improvement proposal", e))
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

        val jsonText = generateWithFallback(prompt, viralAnalysisSchema)
        val json = JSONObject(jsonText)
        fun readList(key: String): List<String> {
            val arr = json.optJSONArray(key) ?: return emptyList()
            return List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        }
        Result.success(
            ViralAnalysisResult(
                summary = requiredText(json, "summary"),
                winningHooks = readList("winningHooks"),
                emergingNiches = readList("emergingNiches"),
                recommendedHashtags = readList("recommendedHashtags"),
                recommendedKeywords = readList("recommendedKeywords"),
                contentStrategy = requiredText(json, "contentStrategy"),
                analyzedCount = videos.size
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(diagnosed("viral video analysis", e))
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

        val full = generateWithFallback(prompt, onPartial = onStream)
        if (full.isNotBlank()) Result.success(full)
        else Result.failure(AiRequestException(AiFailureClassifier.userMessage(IllegalStateException("empty response"))))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(diagnosed("research assistant", e))
    }
}
