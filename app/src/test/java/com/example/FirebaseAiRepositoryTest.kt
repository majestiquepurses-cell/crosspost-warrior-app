package com.example

import com.example.data.AiFailureCategory
import com.example.data.AiFailureClassifier
import com.example.data.AiGenerationClient
import com.example.data.GeminiAiRepository
import com.example.data.Platform
import com.example.data.VideoRecord
import com.google.firebase.ai.type.Schema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class FirebaseAiRepositoryTest {

    @Test
    fun connectionTestRequiresExpectedLiveProbeResponse() = runBlocking {
        val repository = GeminiAiRepository(FakeGenerator { _, _, onChunk ->
            onChunk("unrelated response")
        })

        val result = repository.testConnection()

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("not marked connected"))
    }

    @Test
    fun transientPrimaryFailureUsesSupportedFallbackModel() = runBlocking {
        val calls = mutableListOf<String>()
        val repository = GeminiAiRepository(FakeGenerator { model, _, onChunk ->
            calls += model
            if (model == "gemini-2.5-flash") throw IOException("network unavailable")
            onChunk("READY")
        })

        assertEquals("READY", repository.testConnection().getOrThrow())
        assertEquals(listOf("gemini-2.5-flash", "gemini-2.5-flash-lite"), calls)
    }

    @Test
    fun appCheckRejectionDoesNotRetryWithFallback() = runBlocking {
        val calls = mutableListOf<String>()
        val repository = GeminiAiRepository(FakeGenerator { model, _, _ ->
            calls += model
            throw IllegalStateException("App Check token rejected (HTTP 403)")
        })

        assertTrue(repository.testConnection().isFailure)
        assertEquals(listOf("gemini-2.5-flash"), calls)
        assertEquals(
            AiFailureCategory.APP_CHECK,
            AiFailureClassifier.classify(IllegalStateException("App Check token rejected (HTTP 403)"))
        )
    }

    @Test
    fun quotaAndPermissionErrorsAreNotRetriedWithFallback() {
        assertFalse(AiFailureClassifier.shouldRetryWithFallback(IllegalStateException("HTTP 429 quota exceeded")))
        assertFalse(AiFailureClassifier.shouldRetryWithFallback(IllegalStateException("HTTP 403 permission denied")))
        assertFalse(AiFailureClassifier.shouldRetryWithFallback(IllegalStateException("HTTP 400 invalid argument")))
        assertEquals(
            AiFailureCategory.QUOTA,
            AiFailureClassifier.classify(IllegalStateException("HTTP 429 quota exceeded"))
        )
        assertEquals(
            AiFailureCategory.MODEL_UNAVAILABLE,
            AiFailureClassifier.classify(IllegalStateException("HTTP 404 model not found"))
        )
        assertEquals(
            AiFailureCategory.SERVER,
            AiFailureClassifier.classify(IllegalStateException("HTTP 503 service unavailable"))
        )
        assertEquals(
            AiFailureCategory.TIMEOUT,
            AiFailureClassifier.classify(IllegalStateException("request timeout"))
        )
        assertEquals(
            AiFailureCategory.AUTHENTICATION,
            AiFailureClassifier.classify(IllegalStateException("HTTP 401 unauthenticated"))
        )
    }

    @Test
    fun callerCancellationIsPropagatedAndDoesNotTriggerFallback() = runBlocking {
        var callCount = 0
        val repository = GeminiAiRepository(FakeGenerator { _, _, _ ->
            callCount++
            throw CancellationException("caller cancelled")
        })

        try {
            repository.testConnection()
            throw AssertionError("Expected cancellation to propagate.")
        } catch (_: CancellationException) {
            assertEquals(1, callCount)
        }
    }

    @Test
    fun metadataGenerationRejectsMalformedJsonInsteadOfInventingFields() = runBlocking {
        val repository = GeminiAiRepository(FakeGenerator { _, _, onChunk ->
            onChunk("""{"title":"Only a title"}""")
        })

        val result = repository.optimizeForPlatform(VideoRecord(title = "Source"), Platform.YOUTUBE, "clear")

        assertTrue(result.isFailure)
        assertEquals(
            AiFailureCategory.INVALID_RESPONSE,
            AiFailureClassifier.classify(result.exceptionOrNull()!!)
        )
    }

    @Test
    fun metadataGenerationUsesRealStructuredResult() = runBlocking {
        val response = """
            {
              "title":"A real generated title",
              "alternateTitles":["Alternative"],
              "description":"Generated description",
              "hashtags":["video"],
              "shortCaption":"Short",
              "longCaption":"Long",
              "subjectSummary":"Subject",
              "targetAudience":"Creators",
              "recommendedCategory":"Education",
              "improvements":["Improve the opening"],
              "qualityScore":80,
              "titleScore":81,
              "descriptionScore":82,
              "keywordScore":83,
              "audienceScore":84,
              "completenessScore":85,
              "scoreRationale":"Specific source-grounded rationale"
            }
        """.trimIndent()
        val repository = GeminiAiRepository(FakeGenerator { _, _, onChunk -> onChunk(response) })

        val generated = repository.optimizeForPlatform(
            VideoRecord(title = "Source video"),
            Platform.YOUTUBE,
            "informative"
        ).getOrThrow()

        assertEquals("A real generated title", generated.title)
        assertEquals(80, generated.qualityScore)
        assertEquals("Short", generated.shortCaption)
    }

    private class FakeGenerator(
        private val response: suspend (String, String, (String) -> Unit) -> Unit
    ) : AiGenerationClient {
        override suspend fun generate(
            modelName: String,
            prompt: String,
            schema: Schema?,
            onChunk: (String) -> Unit
        ) = response(modelName, prompt, onChunk)
    }
}
