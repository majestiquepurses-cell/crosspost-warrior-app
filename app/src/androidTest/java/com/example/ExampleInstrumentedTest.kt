package com.example

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.ui.screens.AuthScreen
import org.junit.Rule
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented test, which will execute on an Android device.
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
@RunWith(AndroidJUnit4::class)
class ExampleInstrumentedTest {

  @get:Rule
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  @Test
  fun useAppContext() {
    // Context of the app under test.
    val appContext = InstrumentationRegistry.getInstrumentation().targetContext
    assertEquals(BuildConfig.APPLICATION_ID, appContext.packageName)
  }

  @Test
  fun firebaseWebOauthClientIdIsGeneratedForInstalledApplication() {
    val appContext = InstrumentationRegistry.getInstrumentation().targetContext
    val resourceId = appContext.resources.getIdentifier(
      "default_web_client_id",
      "string",
      appContext.packageName
    )

    assertTrue("Google Services plugin must generate default_web_client_id", resourceId != 0)
    assertTrue(
      "Generated OAuth client ID must be a Web client",
      appContext.getString(resourceId).endsWith(".apps.googleusercontent.com")
    )
  }

  @Test
  fun freshSignInScreenOffersGoogleAndGuestEntryWithoutAutoLaunchingPicker() {
    composeRule.setContent {
      AuthScreen(
        onAuthSuccess = {},
        onContinueAsGuest = {},
        attemptAutomaticSignIn = false
      )
    }

    composeRule.onNodeWithTag("google_sign_in_button").assertExists().assertIsDisplayed()
    composeRule.onNodeWithTag("guest_mode_button").assertExists().assertIsDisplayed()
  }

  @Test
  fun guestEntryCallbackRunsWhenSelected() {
    var guestSelected = false
    composeRule.setContent {
      AuthScreen(
        onAuthSuccess = {},
        onContinueAsGuest = { guestSelected = true },
        attemptAutomaticSignIn = false
      )
    }

    composeRule.onNodeWithText("Continue as Guest (Local Preview)").performClick()
    composeRule.runOnIdle { assertTrue(guestSelected) }
  }
}
