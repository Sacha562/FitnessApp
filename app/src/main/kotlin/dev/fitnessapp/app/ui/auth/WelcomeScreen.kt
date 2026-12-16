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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.fitnessapp.app.BuildConfig
import dev.fitnessapp.app.ui.common.PrimaryButton
import dev.fitnessapp.app.ui.common.TonalButton
import dev.fitnessapp.app.ui.theme.Fit

/** UX 8.2: the line under "Use without an account" (D152). */
internal const val LOCAL_MODE_LINE = "Your data stays on this phone, with no backup. You can create an account later in Settings."

/**
 * UX 8.1-8.2: the first screen while the phone has no account (D151, D152): "Create account" (only in builds with
 * [signupEnabled], the dedicated fitness project), "Sign in" and "Use without an account".
 */
@Composable
fun WelcomeScreen(
    busy: Boolean, error: String?,
    onCreateAccount: () -> Unit, onSignIn: () -> Unit, onUseWithoutAccount: () -> Unit,
    signupEnabled: Boolean = BuildConfig.SIGNUP_ENABLED,
) {
    Surface(Modifier.fillMaxSize(), color = Fit.Ground) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Fitness", style = MaterialTheme.typography.headlineLarge.copy(fontSize = 44.sp, lineHeight = 48.sp), color = Fit.Accent)
            Text("Plans your gym week and suggests the weights, from what you log.", style = MaterialTheme.typography.bodyLarge, color = Fit.Muted)
            Spacer(Modifier.height(8.dp))
            if (busy) {
                Box(Modifier.fillMaxWidth().height(58.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp) }
            } else {
                if (signupEnabled) {
                    PrimaryButton("Create account", onCreateAccount, Modifier.fillMaxWidth())
                    TonalButton("Sign in", onSignIn, Modifier.fillMaxWidth())
                } else {
                    PrimaryButton("Sign in", onSignIn, Modifier.fillMaxWidth())
                }
                TonalButton("Use without an account", onUseWithoutAccount, Modifier.fillMaxWidth(), container = Fit.Tile)
            }
            Text(LOCAL_MODE_LINE, style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
            if (error != null) Text(error, style = MaterialTheme.typography.bodyMedium, color = Fit.Safety)
        }
    }
}
