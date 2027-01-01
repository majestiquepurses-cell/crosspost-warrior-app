package com.example

import android.content.Context
import android.content.ContextWrapper
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import androidx.test.core.app.ApplicationProvider
import com.example.data.BatchState
import com.example.data.OperationType
import com.example.data.PublishBatch
import com.example.data.PublishingEngine
import com.example.data.PublishingJob
import com.example.data.ServiceType
import com.example.data.formatAiError
import com.example.data.handleFirestoreError
import com.example.data.stripMarkdownCodeFences
import com.example.viewmodel.findActivity
import com.example.viewmodel.mapGoogleSignInError
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.FirebaseFirestoreException
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CrosspostAuditRobolectricTest {

    @Test
    fun firebaseConfigResources_matchExpectedProjectAndDatabase() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val webClientId = ctx.getString(R.string.default_web_client_id)
        val dbId = ctx.getString(R.string.firestore_database_id)
        val recaptchaKey = ctx.getString(R.string.recaptcha_site_key)
        val projectId = ctx.getString(R.string.project_id)
        val googleAppId = ctx.getString(R.string.google_app_id)

        assertTrue("default_web_client_id should be present", webClientId.endsWith(".apps.googleusercontent.com"))
        assertEquals("gen-lang-client-0170959296", projectId)
        assertEquals("ai-studio-android-crosspos-8eb4a519-c3ea-4fd3-8c4e-1077f9ff1b59", dbId)
        assertTrue("recaptcha_site_key should be non-blank", recaptchaKey.isNotBlank())
        assertTrue("google_app_id should start with 1:", googleAppId.startsWith("1:"))
    }

    @Test
    fun serviceTypeEntries_matchFirestoreRulesAllowedSet() {
        val expected = setOf("YOUTUBE", "FACEBOOK", "TIKTOK", "GEMINI")
        assertEquals(expected, ServiceType.entries.map { it.name }.toSet())
    }

    @Test
    fun firestoreErrorHandler_extractsRootFirebaseFirestoreException() {
        // Uses canonical FirebaseFirestoreException(detailMessage: String, code: Code) argument order.
        val root = FirebaseFirestoreException(
            "Missing or insufficient permissions.",
            FirebaseFirestoreException.Code.PERMISSION_DENIED
        )
        val wrapped = RuntimeException("Repository mutation failed", root)
        val jsonText = handleFirestoreError(wrapped, OperationType.CREATE, "users/uid123/videos/v1")
        val json = JSONObject(jsonText)

        assertEquals("Missing or insufficient permissions.", json.getString("error"))
        assertEquals("create", json.getString("operationType"))
        assertEquals("users/uid123/videos/v1", json.getString("path"))
    }

    @Test
    fun mapGoogleSignInError_returnsActionableMessages() {
        assertTrue(mapGoogleSignInError(NoCredentialException("none")).contains("No Google account"))
        assertTrue(mapGoogleSignInError(GetCredentialUnsupportedException("unsupported")).contains("unsupported"))
        assertTrue(mapGoogleSignInError(GetCredentialProviderConfigurationException("missing")).contains("provider"))
        assertTrue(mapGoogleSignInError(FirebaseNetworkException("offline")).contains("Network"))
        assertTrue(mapGoogleSignInError(IllegalStateException("Developer error 10")).contains("SHA-1"))
    }

    @Test
    fun findActivity_returnsNullForApplicationContext() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val wrapped = ContextWrapper(ContextWrapper(app))
        assertNull(wrapped.findActivity())
    }

    @Test
    fun formatAiError_mapsCommonFailureCategories() {
        assertTrue(formatAiError(RuntimeException("HTTP 403 App Check token invalid")).contains("App Check"))
        assertTrue(formatAiError(RuntimeException("429 RESOURCE_EXHAUSTED quota exceeded")).contains("quota"))
        assertTrue(formatAiError(RuntimeException("504 deadline exceeded")).contains("timed out"))
        assertTrue(formatAiError(UnknownHostException("no dns")).contains("internet connection"))
        assertTrue(formatAiError(JSONException("bad json")).contains("unexpected response format"))
    }

    @Test
    fun stripMarkdownCodeFences_cleansWrappedJsonOnly() {
        val raw = "```json\n{\"title\":\"Test\"}\n```"
        assertEquals("{\"title\":\"Test\"}", stripMarkdownCodeFences(raw))
        val plain = "{\"title\":\"Plain\"}"
        assertEquals(plain, stripMarkdownCodeFences(plain))
    }

    @Test
    fun publishingEngine_approvalGateAndRetrySelectionAreEnforced() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        if (com.google.firebase.FirebaseApp.getApps(ctx).isEmpty()) {
            com.google.firebase.FirebaseApp.initializeApp(ctx)
        }
        val app = com.google.firebase.FirebaseApp.getInstance()
        assertEquals("gen-lang-client-0170959296", app.options.projectId)
        val fakeApis = com.example.data.SocialPlatformApis(com.example.data.SecureTokenVault(ctx))
        val engine = PublishingEngine(ctx, com.example.data.FirestoreRepository(ctx), fakeApis)

        val unapproved = PublishBatch(id = "b1", approved = false, approvedByUid = null, state = BatchState.READY_FOR_REVIEW.name)
        assertFalse(engine.canStartPublishing(unapproved))

        val approvedNoUid = PublishBatch(id = "b2", approved = true, approvedByUid = "", state = BatchState.APPROVED.name)
        assertFalse(engine.canStartPublishing(approvedNoUid))

        val approved = PublishBatch(id = "b3", approved = true, approvedByUid = "uid_123", state = BatchState.APPROVED.name)
        assertTrue(engine.canStartPublishing(approved))

        val jobs = listOf(
            PublishingJob(id = "j1", batchId = "b3", state = BatchState.PUBLISHED.name),
            PublishingJob(id = "j2", batchId = "b3", state = BatchState.FAILED.name),
            PublishingJob(id = "j3", batchId = "b3", state = BatchState.QUEUED.name)
        )
        assertEquals(listOf("j2"), engine.selectJobsToExecute(jobs, retryFailedOnly = true).map { it.id })
        assertEquals(listOf("j2", "j3"), engine.selectJobsToExecute(jobs, retryFailedOnly = false).map { it.id })
    }
}
