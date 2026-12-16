package dev.fitnessapp.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.fitnessapp.app.BuildConfig
import dev.fitnessapp.app.ui.SIGNUP_MIN_PASSWORD
import dev.fitnessapp.app.ui.common.FitTextField
import dev.fitnessapp.app.ui.common.LinkButton
import dev.fitnessapp.app.ui.common.PrimaryButton
import dev.fitnessapp.app.ui.common.RoundIconButton
import dev.fitnessapp.app.ui.common.Tile
import dev.fitnessapp.app.ui.common.TonalButton
import dev.fitnessapp.app.ui.theme.Fit

/**
 * UX 8.2: sign in with an email account; the password is never stored. With a Turnstile site key (D95) "Sign in"
 * first gets a fresh CAPTCHA token, which [onSignIn] receives; without one the token is null. [notice] is an
 * information line above the fields (D151: "Check your inbox ..."); [onBack] adds a back button.
 */
@Composable
fun SignInScreen(
    busy: Boolean, error: String?, onSignIn: (email: String, password: String, captchaToken: String?) -> Unit,
    onCaptchaError: (code: String) -> Unit,
    initialEmail: String = "", subtitle: String = "Sign in with your account",
    siteKey: String = BuildConfig.TURNSTILE_SITE_KEY, captchaBaseUrl: String = BuildConfig.TURNSTILE_BASE_URL,
    mfaPending: Boolean = false, onMfaCode: (code: String) -> Unit = {}, onMfaCancel: () -> Unit = {},
    notice: String? = null, onBack: (() -> Unit)? = null,
) {
    if (mfaPending) {
        MfaCodeForm(busy, error, onMfaCode, onMfaCancel)
        return
    }
    var email by rememberSaveable { mutableStateOf(initialEmail) }
    var password by rememberSaveable { mutableStateOf("") }
    var show by rememberSaveable { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    if (checking) {
        TurnstileDialog(
            siteKey, captchaBaseUrl,
            onToken = { t -> checking = false; onSignIn(email, password, t) },
            onError = { c -> checking = false; onCaptchaError(c) },
            onCancel = { checking = false },
        )
    }
    Surface(Modifier.fillMaxSize(), color = Fit.Ground) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (onBack != null) RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", { if (!busy) onBack() })
            Text("Fitness", style = MaterialTheme.typography.headlineLarge.copy(fontSize = 44.sp, lineHeight = 48.sp), color = Fit.Accent)
            Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = Fit.Muted)
            if (notice != null) Tile(spacing = 4.dp) { Text(notice, style = MaterialTheme.typography.bodyMedium) }
            FitTextField(
                value = email, onValueChange = { email = it }, label = "Email", singleLine = true, enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.EmailAddress },
            )
            FitTextField(
                value = password, onValueChange = { password = it }, label = "Password", singleLine = true, enabled = !busy,
                visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = { LinkButton(if (show) "Hide" else "Show", { show = !show }) },
                modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
                isError = error != null,
                supportingText = error?.let { { Text(it, color = Fit.Safety) } },
            )
            Text("First sign-in needs internet; after that it works offline.", style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
            if (busy) {
                Box(Modifier.fillMaxWidth().height(58.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp) }
            } else {
                PrimaryButton(
                    "Sign in", { if (siteKey.isEmpty()) onSignIn(email, password, null) else checking = true },
                    Modifier.fillMaxWidth(), enabled = email.isNotBlank() && password.isNotEmpty() && !checking,
                )
            }
        }
    }
}

/**
 * UX 8.2, D151: create an account with an email and a password. There is no email confirmation, so the account works
 * at once; the CAPTCHA runs only in builds with a Turnstile site key (as on [SignInScreen]). The password must have
 * at least [minPassword] characters before "Create account" is enabled.
 */
@Composable
fun SignUpScreen(
    busy: Boolean, error: String?, onSignUp: (email: String, password: String, captchaToken: String?) -> Unit,
    onCaptchaError: (code: String) -> Unit,
    initialEmail: String = "", subtitle: String = "Create your account",
    siteKey: String = BuildConfig.TURNSTILE_SITE_KEY, captchaBaseUrl: String = BuildConfig.TURNSTILE_BASE_URL,
    minPassword: Int = SIGNUP_MIN_PASSWORD, onBack: (() -> Unit)? = null,
) {
    var email by rememberSaveable { mutableStateOf(initialEmail) }
    var password by rememberSaveable { mutableStateOf("") }
    var show by rememberSaveable { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    if (checking) {
        TurnstileDialog(
            siteKey, captchaBaseUrl,
            onToken = { t -> checking = false; onSignUp(email, password, t) },
            onError = { c -> checking = false; onCaptchaError(c) },
            onCancel = { checking = false },
        )
    }
    Surface(Modifier.fillMaxSize(), color = Fit.Ground) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (onBack != null) RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", { if (!busy) onBack() })
            Text("Fitness", style = MaterialTheme.typography.headlineLarge.copy(fontSize = 44.sp, lineHeight = 48.sp), color = Fit.Accent)
            Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = Fit.Muted)
            FitTextField(
                value = email, onValueChange = { email = it }, label = "Email", singleLine = true, enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.EmailAddress },
            )
            FitTextField(
                value = password, onValueChange = { password = it }, label = "Password", singleLine = true, enabled = !busy,
                visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = { LinkButton(if (show) "Hide" else "Show", { show = !show }) },
                modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.NewPassword },
                isError = error != null,
                supportingText = {
                    if (error != null) Text(error, color = Fit.Safety) else Text("At least $minPassword characters.", color = Fit.Muted)
                },
            )
            Text("Creating an account needs internet; after that the app works offline.", style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
            if (busy) {
                Box(Modifier.fillMaxWidth().height(58.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp) }
            } else {
                PrimaryButton(
                    "Create account", { if (siteKey.isEmpty()) onSignUp(email, password, null) else checking = true },
                    Modifier.fillMaxWidth(), enabled = email.isNotBlank() && password.length >= minPassword && !checking,
                )
            }
        }
    }
}

/** D116 / UX 8.2: the authenticator code after a correct password, for accounts with a TOTP factor. */
@Composable
private fun MfaCodeForm(busy: Boolean, error: String?, onCode: (String) -> Unit, onCancel: () -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    val complete = code.length == MFA_CODE_LENGTH
    Surface(Modifier.fillMaxSize(), color = Fit.Ground) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Fitness", style = MaterialTheme.typography.headlineLarge.copy(fontSize = 44.sp, lineHeight = 48.sp), color = Fit.Accent)
            Text("Enter the 6-digit code from your authenticator app", style = MaterialTheme.typography.bodyLarge, color = Fit.Muted)
            FitTextField(
                value = code, onValueChange = { v -> code = v.filter(Char::isDigit).take(MFA_CODE_LENGTH) },
                label = "Code", singleLine = true, enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.SmsOtpCode },
                isError = error != null,
                supportingText = error?.let { { Text(it, color = Fit.Safety) } },
            )
            if (busy) {
                Box(Modifier.fillMaxWidth().height(58.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp) }
            } else {
                PrimaryButton("Verify", { onCode(code) }, Modifier.fillMaxWidth(), enabled = complete)
                TonalButton("Cancel", onCancel, Modifier.fillMaxWidth(), container = Fit.Tile)
            }
        }
    }
}

private const val MFA_CODE_LENGTH = 6

/**
 * UX 8.3, the other blocking states before onboarding and the steps of the move flow (D153): a message, the masked
 * account, an optional [error] line and up to three actions.
 */
@Composable
fun GateMessageScreen(
    title: String, body: String, email: String?, primary: String, onPrimary: () -> Unit, secondary: String?, onSecondary: () -> Unit,
    tertiary: String? = null, onTertiary: () -> Unit = {}, error: String? = null,
) {
    Surface(Modifier.fillMaxSize(), color = Fit.Ground) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(32.dp))
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Tile(spacing = 8.dp) {
                Text(body, style = MaterialTheme.typography.bodyLarge)
                if (email != null) Text("Signed in as " + mask(email), style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
            }
            if (error != null) Text(error, style = MaterialTheme.typography.bodyMedium, color = Fit.Safety)
            TonalButton(primary, onPrimary, Modifier.fillMaxWidth())
            if (secondary != null) TonalButton(secondary, onSecondary, Modifier.fillMaxWidth(), container = Fit.Tile)
            if (tertiary != null) TonalButton(tertiary, onTertiary, Modifier.fillMaxWidth(), container = Fit.Tile)
        }
    }
}

@Composable
fun LoadingScreen(text: String) {
    Surface(Modifier.fillMaxSize(), color = Fit.Ground) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            CircularProgressIndicator(trackColor = Fit.Raised)
            Spacer(Modifier.height(16.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
        }
    }
}

/** "y***@e***.com" (UX 8.3). */
fun mask(email: String): String {
    val at = email.indexOf('@')
    if (at <= 0) return "***"
    val domain = email.substring(at + 1)
    val dot = domain.lastIndexOf('.')
    val host = if (dot > 0) domain.substring(0, dot) else domain
    val tld = if (dot > 0) domain.substring(dot) else ""
    return email.take(1) + "***@" + host.take(1) + "***" + tld
}
