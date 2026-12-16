package dev.fitnessapp.app.ui

import dev.fitnessapp.data.account.AccountMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** UX 8.2 sign-up errors (D151) and the account gate of D152 and D153. */
class SignUpErrorTest {
    private fun cls(msg: String) = classifySignUpError(RuntimeException(msg)).first

    /** How supabase-kt words a GoTrue error: code, description, then the request it came from. */
    private fun rest(code: String, description: String) =
        RuntimeException("$code\n$description\nURL: https://abc.supabase.co/auth/v1/signup\nHeaders: [Content-Type=application/json]\nHttp Method: POST")

    @Test
    fun goTrueSignUpErrorsMapToTheirClasses() {
        assertEquals("already_registered", cls("User already registered"))
        assertEquals("already_registered", classifySignUpError(rest("user_already_exists", "User already registered")).first)
        assertEquals("weak_password", cls("Password should be at least 6 characters."))
        assertEquals("weak_password", classifySignUpError(rest("weak_password", "Password is known to be weak and easy to guess")).first)
        assertEquals("invalid_email", cls("Unable to validate email address: invalid format"))
        assertEquals("invalid_email", classifySignUpError(rest("email_address_invalid", "Email address \"a@b\" is invalid")).first)
        assertEquals("signup_disabled", cls("Signups not allowed for this instance"))
        assertEquals("rate_limited", cls("email rate limit exceeded"))
        assertEquals("rate_limited", classifySignUpError(rest("over_request_rate_limit", "For security purposes, you can only request this after 30 seconds.")).first)
        assertEquals("captcha", cls("captcha protection: request disallowed (no captcha_token found)"))
        assertEquals("offline", classifySignUpError(java.io.IOException("x")).first)
    }

    @Test
    fun theRequestUrlNeverDecidesTheClass() {
        // ".../auth/v1/signup" in the message is no "signup disabled".
        assertEquals("server", classifySignUpError(rest("unexpected_failure", "Database error saving new user")).first)
        assertEquals("server", cls("Internal Server Error"))
    }

    @Test
    fun weakPasswordMessageNamesTheServersMinimum() {
        assertEquals("Use at least 10 characters for the password.", classifySignUpError(rest("weak_password", "Password should be at least 10 characters.")).second)
        assertEquals("Choose a stronger password.", classifySignUpError(rest("weak_password", "Password is known to be weak and easy to guess")).second)
    }

    @Test
    fun messagesAreShortAndPlain() {
        assertEquals("This email already has an account. Sign in instead.", classifySignUpError(RuntimeException("User already registered")).second)
        assertEquals("New accounts can't be created at the moment.", classifySignUpError(RuntimeException("Signups not allowed for this instance")).second)
    }

    @Test
    fun startRouteFollowsTheAccountMode() {
        assertEquals(StartRoute.WELCOME, startRoute(AccountMode.NONE, moved = false, onboarded = false))
        // Local-only and moved phones never run the access check (no server call at start).
        assertEquals(StartRoute.ONBOARDING, startRoute(AccountMode.LOCAL, moved = false, onboarded = false))
        assertEquals(StartRoute.READY, startRoute(AccountMode.LOCAL, moved = false, onboarded = true))
        assertEquals(StartRoute.READY, startRoute(AccountMode.SERVER, moved = true, onboarded = true))
        assertEquals(StartRoute.ONBOARDING, startRoute(AccountMode.SERVER, moved = true, onboarded = false))
        // A syncing account: onboarded opens offline, otherwise the access check runs first.
        assertEquals(StartRoute.READY, startRoute(AccountMode.SERVER, moved = false, onboarded = true))
        assertEquals(StartRoute.CHECK, startRoute(AccountMode.SERVER, moved = false, onboarded = false))
        // D155: a signed-out account opens offline by its profile, without the access check.
        assertEquals(StartRoute.READY, startRoute(AccountMode.SERVER, moved = false, onboarded = true, signedOut = true))
        assertEquals(StartRoute.ONBOARDING, startRoute(AccountMode.SERVER, moved = false, onboarded = false, signedOut = true))
    }

    @Test
    fun anAuthUserIsRememberedOnlyWithoutAnAccountOrWhileSyncing() {
        assertTrue(mayRemember(AccountMode.NONE, moved = false))
        assertTrue(mayRemember(AccountMode.SERVER, moved = false))
        assertFalse(mayRemember(AccountMode.LOCAL, moved = false))
        assertFalse(mayRemember(AccountMode.SERVER, moved = true))
    }

    @Test
    fun backInTheMoveFlow() {
        assertEquals(MoveStep.CHOOSE, moveBack(MoveStep.SIGN_IN))
        assertEquals(MoveStep.CHOOSE, moveBack(MoveStep.SIGN_UP))
        // Blocked while the data moves.
        assertEquals(MoveStep.MOVING, moveBack(MoveStep.MOVING))
        listOf(MoveStep.CHOOSE, MoveStep.DONE, MoveStep.HAS_DATA, MoveStep.FAILED, MoveStep.REJECTED).forEach { assertNull(moveBack(it), it.name) }
    }
}
