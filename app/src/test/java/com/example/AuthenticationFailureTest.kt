package com.example

import android.app.Activity
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.viewmodel.FirebaseAccountGateway
import com.example.viewmodel.GoogleIdTokenProvider
import com.example.viewmodel.completeGoogleSignIn
import com.example.viewmodel.authenticationFailureMessage
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AuthenticationFailureTest {

    @Test
    fun credentialPickerCancellationIsDistinctFromFailure() {
        val message = authenticationFailureMessage(
            GetCredentialCancellationException("User cancelled")
        )

        assertTrue(message.startsWith("CANCELLED:"))
    }

    @Test
    fun missingGoogleAccountHasActionableMessage() {
        val message = authenticationFailureMessage(NoCredentialException("No credentials"))

        assertTrue(message.startsWith("NO_CREDENTIAL:"))
        assertTrue(message.contains("tap Sign in with Google"))
    }

    @Test
    fun cancelledSignInHasAVisibleExplanation() {
        val message = authenticationFailureMessage(
            GetCredentialCancellationException("User cancelled")
        )

        assertTrue(message.startsWith("CANCELLED:"))
        assertTrue(message.contains("Choose an account"))
    }

    @Test
    fun unexpectedSignInFailureStillHasAnActionableMessage() {
        val message = authenticationFailureMessage(IllegalStateException("unexpected failure"))

        assertTrue(message.startsWith("CREDENTIAL:"))
        assertTrue(message.contains("Check Play Services"))
    }

    @Test
    fun invalidGoogleIdTokenPointsToOAuthConfiguration() {
        val message = authenticationFailureMessage(
            FirebaseAuthInvalidCredentialsException("ERROR_INVALID_CREDENTIAL", "bad token")
        )

        assertTrue(message.startsWith("INVALID_CREDENTIAL:"))
        assertTrue(message.contains("SHA-1"))
        assertTrue(message.contains("ERROR_INVALID_CREDENTIAL"))
    }

    @Test
    fun disabledFirebaseUserIsNotReportedAsNetworkFailure() {
        val message = authenticationFailureMessage(
            FirebaseAuthInvalidUserException("ERROR_USER_DISABLED", "disabled")
        )

        assertTrue(message.startsWith("USER_DISABLED:"))
        assertTrue(message.contains("Contact the project administrator"))
    }

    @Test
    fun firestorePermissionFailureIsDistinctFromAuthenticationFailure() {
        val error = FirebaseFirestoreException(
            "Rules denied profile setup",
            null,
            FirebaseFirestoreException.Code.PERMISSION_DENIED
        )

        val message = authenticationFailureMessage(error)

        assertTrue(message.startsWith("FIRESTORE_PERMISSION:"))
        assertTrue(message.contains("deploy rules"))
        assertTrue(message.contains("Firestore code=PERMISSION_DENIED"))
    }

    @Test
    fun signInSuccessIsReturnedOnlyAfterTokenAndProfileVerification() = runBlocking {
        val steps = mutableListOf<String>()
        val account = FakeAccountGateway(steps)
        val provider = object : GoogleIdTokenProvider {
            override suspend fun getIdToken(activity: Activity, clientId: String, interactive: Boolean): String {
                assertEquals("web-client-id", clientId)
                assertTrue(interactive)
                steps += "credential"
                return "mock-google-id-token"
            }
        }

        val uid = completeGoogleSignIn(
            activity = Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java)
                .setup().get(),
            clientId = "web-client-id",
            interactive = true,
            credentialProvider = provider,
            accountGateway = account
        )

        assertEquals("verified-user", uid)
        assertEquals(listOf("credential", "firebase-sign-in", "token-and-profile"), steps)
    }

    @Test
    fun mismatchedFirebaseSessionIsNotReportedAsSuccessfulSignIn() = runBlocking {
        val account = FakeAccountGateway(mutableListOf(), verifiedUid = "different-user")
        val provider = object : GoogleIdTokenProvider {
            override suspend fun getIdToken(activity: Activity, clientId: String, interactive: Boolean) =
                "mock-google-id-token"
        }

        try {
            completeGoogleSignIn(
                activity = Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java)
                    .setup().get(),
                clientId = "web-client-id",
                interactive = true,
                credentialProvider = provider,
                accountGateway = account
            )
            throw AssertionError("A different Firebase account must not be accepted.")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("does not match"))
        }
    }

    private class FakeAccountGateway(
        private val steps: MutableList<String>,
        private val verifiedUid: String = "verified-user"
    ) : FirebaseAccountGateway {
        override suspend fun signInWithGoogleIdToken(idToken: String): String {
            assertEquals("mock-google-id-token", idToken)
            steps += "firebase-sign-in"
            return "verified-user"
        }

        override suspend fun verifySessionAndInitializeProfile(): String {
            steps += "token-and-profile"
            return verifiedUid
        }
    }
}
