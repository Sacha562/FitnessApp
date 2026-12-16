package dev.fitnessapp.app.ui.auth

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.fitnessapp.app.ui.theme.FitnessTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** UX 8.2: the welcome screen (D151, D152), the sign-up form and the move flow's first step (D153). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WelcomeScreensTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun createAccountOnlyInBuildsWithSignUp() {
        var local = 0
        compose.setContent { FitnessTheme { WelcomeScreen(false, null, {}, {}, { local++ }, signupEnabled = true) } }
        compose.onNodeWithText("Create account").assertIsDisplayed()
        compose.onNodeWithText("Sign in").assertIsDisplayed()
        compose.onNodeWithText(LOCAL_MODE_LINE).assertIsDisplayed()
        compose.onNodeWithText("Use without an account").performClick()
        assertEquals(1, local)
    }

    @Test
    fun withoutSignUpTheWelcomeOffersSignInAndLocalOnly() {
        compose.setContent { FitnessTheme { WelcomeScreen(false, null, {}, {}, {}, signupEnabled = false) } }
        compose.onNodeWithText("Create account").assertDoesNotExist()
        compose.onNodeWithText("Sign in").assertIsDisplayed()
        compose.onNodeWithText("Use without an account").assertIsDisplayed()
    }

    @Test
    fun signUpNeedsTheMinimumLengthAndSkipsTheCaptchaWithoutASiteKey() {
        var sent: Triple<String, String, String?>? = null
        compose.setContent {
            FitnessTheme { SignUpScreen(false, null, { e, p, t -> sent = Triple(e, p, t) }, {}, siteKey = "", minPassword = 8) }
        }
        compose.onNodeWithText("At least 8 characters.").assertIsDisplayed()
        compose.onNodeWithText("Email").performTextInput("a@b.nl")
        compose.onNodeWithText("Password").performTextInput("short")
        compose.onNodeWithText("Create account").assertIsNotEnabled()
        compose.onNodeWithText("Password").performTextInput("enough")
        compose.onNodeWithText("Create account").assertIsEnabled().performClick()
        assertEquals(Triple("a@b.nl", "shortenough", null), sent)
    }

    @Test
    fun moveChoiceExplainsAMovedAccount() {
        compose.setContent { FitnessTheme { MoveChooseScreen(moved = true, signupEnabled = false, onCreateAccount = {}, onSignIn = {}, onClose = {}) } }
        compose.onNodeWithText(MOVED_LINE).assertIsDisplayed()
        compose.onNodeWithText("Create account").assertDoesNotExist()
        compose.onNodeWithText("Not now").assertIsDisplayed()
    }
}
