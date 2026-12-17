package dev.fitnessapp.app.ui.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.fitnessapp.app.BuildConfig
import dev.fitnessapp.app.ui.AppState
import dev.fitnessapp.app.ui.AppViewModel
import dev.fitnessapp.app.ui.MoveStep
import dev.fitnessapp.app.ui.common.LinkButton
import dev.fitnessapp.app.ui.common.PrimaryButton
import dev.fitnessapp.app.ui.common.RoundIconButton
import dev.fitnessapp.app.ui.common.Tile
import dev.fitnessapp.app.ui.common.TonalButton
import dev.fitnessapp.app.ui.theme.Fit

/** UX 15.12, D153: the explanation of a moved account, shared by Settings and the move flow. */
internal const val MOVED_LINE =
    "The app moved to a new server, and logins from before the move don't work there. Tap Create account (the same email and " +
        "password are fine) and your data moves into the new account. Until then it stays on this phone."

/** D153: a wrong password in a moved phone's move flow is most often an old login, which the new server doesn't have. */
internal const val MOVED_SIGNIN_WRONG =
    "Email or password is wrong. Logins from before the move don't work here: go back and tap Create account."

/** The move flow's sign-in error: on a [moved] phone a credentials error points to "Create account" (D153). */
internal fun moveSignInError(errorClass: String, message: String, moved: Boolean): String =
    if (moved && errorClass == "credentials") MOVED_SIGNIN_WRONG else message

/**
 * D153, UX 15.12: moves a local-only or moved phone's data into an account on this build's server, drawn over the
 * main app while [AppState.move] is set. Choose create or sign in, authenticate (MFA included), then "Moving your
 * data..." and the outcome. Back goes one step back and is blocked while the data moves.
 */
@Composable
fun MoveAccountFlow(state: AppState, vm: AppViewModel, signupEnabled: Boolean = BuildConfig.SIGNUP_ENABLED) {
    val step = state.move ?: return
    BackHandler { vm.moveBackPressed() }
    when (step) {
        MoveStep.CHOOSE -> MoveChooseScreen(
            moved = state.moved, signupEnabled = signupEnabled,
            onCreateAccount = { vm.moveTo(MoveStep.SIGN_UP) }, onSignIn = { vm.moveTo(MoveStep.SIGN_IN) }, onClose = vm::closeMove,
        )
        MoveStep.SIGN_IN -> SignInScreen(
            state.busy, state.error, vm::moveSignIn, vm::captchaFailed,
            initialEmail = state.formEmail, subtitle = "Sign in, and this phone's data moves into your account.",
            mfaPending = state.mfaPending, onMfaCode = vm::verifyMfa, onMfaCancel = vm::cancelMfa,
            notice = state.notice, onBack = vm::moveBackPressed, reset = vm.passwordReset,
        )
        MoveStep.SIGN_UP -> SignUpScreen(
            state.busy, state.error, vm::moveSignUp, vm::signUpCaptchaFailed,
            initialEmail = state.formEmail, subtitle = "Create an account, and this phone's data moves into it.",
            onBack = vm::moveBackPressed,
        )
        MoveStep.MOVING -> LoadingScreen("Moving your data…")
        MoveStep.DONE -> GateMessageScreen(
            "Your data is in your account", "Everything on this phone is now in your account and is uploading.",
            state.email, "Done", vm::closeMove, null, {},
        )
        MoveStep.HAS_DATA -> GateMessageScreen(
            "This account already has fitness data", "Use a new account, or keep using the app without one.",
            null, "Use another account", { vm.moveTo(MoveStep.CHOOSE) }, "Not now", vm::closeMove,
        )
        MoveStep.FAILED -> GateMessageScreen(
            "Your data didn't move", "Couldn't reach the server. Try again.",
            null, "Try again", vm::retryMove, "Cancel", vm::closeMove,
        )
        MoveStep.REJECTED -> GateMessageScreen(
            "This account can't use the app right now", "Registration is closed at the moment. Your data stays on this phone.",
            null, "Close", vm::closeMove, null, {},
        )
    }
}

/** The first step of the move flow (D153): create an account (when the build allows it, D151) or sign in. */
@Composable
fun MoveChooseScreen(moved: Boolean, signupEnabled: Boolean, onCreateAccount: () -> Unit, onSignIn: () -> Unit, onClose: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = Fit.Ground) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClose)
            Spacer(Modifier.height(8.dp))
            Text(if (moved) "Set up your account" else "Back up your data", style = MaterialTheme.typography.headlineMedium)
            Tile(spacing = 8.dp) {
                Text(
                    if (moved) MOVED_LINE else "Create an account, or sign in, and everything on this phone moves into it and is backed up.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text("Use an account that has no fitness data yet.", style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
            }
            if (signupEnabled) {
                PrimaryButton("Create account", onCreateAccount, Modifier.fillMaxWidth())
                TonalButton("Sign in", onSignIn, Modifier.fillMaxWidth())
            } else {
                PrimaryButton("Sign in", onSignIn, Modifier.fillMaxWidth())
            }
            LinkButton("Not now", onClose)
        }
    }
}
