package dev.fitnessapp.app.ui.auth

import dev.fitnessapp.app.ui.classifySignInError
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** D153: a moved phone's move flow tells an old login apart from other sign-in errors. */
class MoveWordingTest {
    private fun error(msg: String, moved: Boolean): String {
        val (cls, text) = classifySignInError(RuntimeException(msg))
        return moveSignInError(cls, text, moved)
    }

    @Test
    fun aWrongPasswordOnAMovedPhonePointsToCreateAccount() {
        assertEquals(MOVED_SIGNIN_WRONG, error("Invalid login credentials", moved = true))
    }

    @Test
    fun otherPhonesAndOtherErrorsKeepTheirMessage() {
        assertEquals("Email or password is wrong.", error("Invalid login credentials", moved = false))
        assertEquals("Too many attempts. Wait a minute and try again.", error("rate limit exceeded", moved = true))
    }

    @Test
    fun theMovedTextSaysOldLoginsDontCarryOver() {
        assertTrue(MOVED_LINE.contains("logins from before the move don't work there"))
        assertTrue(MOVED_LINE.contains("Create account"))
    }
}
