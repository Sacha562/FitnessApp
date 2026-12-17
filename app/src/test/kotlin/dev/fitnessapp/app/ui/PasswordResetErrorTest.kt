package dev.fitnessapp.app.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** D159 / UX 8.2: password-reset errors and the code check. */
class PasswordResetErrorTest {
    private fun cls(msg: String) = classifyResetError(RuntimeException(msg)).first

    /** How supabase-kt words a GoTrue error: code, description, then the request it came from. */
    private fun rest(code: String, description: String, path: String = "recover") =
        RuntimeException("$code\n$description\nURL: https://abc.supabase.co/auth/v1/$path\nHeaders: [Content-Type=application/json]\nHttp Method: POST")

    @Test
    fun goTrueResetErrorsMapToTheirClasses() {
        // The built-in mailer refuses addresses outside the project's organisation.
        assertEquals(
            "not_authorized",
            classifyResetError(rest("email_address_not_authorized", "Email address \"x@y.z\" cannot be used as it is not authorized")).first,
        )
        assertEquals("code", classifyResetError(rest("otp_expired", "Token has expired or is invalid", "verify")).first)
        assertEquals("same_password", classifyResetError(rest("same_password", "New password should be different from the old password.", "user")).first)
        assertEquals("weak_password", classifyResetError(rest("weak_password", "Password should be at least 8 characters.", "user")).first)
        assertEquals("invalid_email", classifyResetError(rest("email_address_invalid", "Email address \"a@b\" is invalid")).first)
        assertEquals("email_rate_limited", classifyResetError(rest("over_email_send_rate_limit", "email rate limit exceeded")).first)
        assertEquals("rate_limited", classifyResetError(rest("over_request_rate_limit", "For security purposes, you can only request this after 52 seconds.")).first)
        // The per-address resend limit carries the email code but asks for a short wait, not "later".
        assertEquals("rate_limited", classifyResetError(rest("over_email_send_rate_limit", "For security purposes, you can only request this after 47 seconds.")).first)
        assertEquals("captcha", cls("captcha protection: request disallowed (no captcha_token found)"))
        assertEquals("offline", classifyResetError(java.io.IOException("x")).first)
    }

    @Test
    fun messagesTellWhatToDo() {
        assertEquals("Use at least 8 characters for the password.", classifyResetError(rest("weak_password", "Password should be at least 8 characters.", "user")).second)
        assertEquals(
            "Password reset by email isn't available for this account yet.",
            classifyResetError(rest("email_address_not_authorized", "Email address not authorized")).second,
        )
    }

    @Test
    fun theRequestUrlNeverDecidesTheClass() {
        assertEquals("server", classifyResetError(rest("unexpected_failure", "Database error", "verify")).first)
        assertEquals("server", cls("Internal Server Error"))
    }

    @Test
    fun aResetCodeIsSixToTenDigits() {
        assertTrue(isResetCode("123456"))
        assertTrue(isResetCode("1234567890"))
        assertFalse(isResetCode("12345"))
        assertFalse(isResetCode("12345678901"))
        assertFalse(isResetCode("12345a"))
        assertFalse(isResetCode(""))
    }
}
