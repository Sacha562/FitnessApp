package dev.fitnessapp.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.account.AccountMover
import dev.fitnessapp.app.ui.auth.mask
import dev.fitnessapp.data.account.AccountMode
import dev.fitnessapp.data.remote.AccessCheck
import io.github.jan.supabase.auth.SignOutScope
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.mfa.AuthenticatorAssuranceLevel
import io.github.jan.supabase.auth.mfa.MfaLevel
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.user.UserMfaFactor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal const val CAPTCHA_WIDGET_MESSAGE = "Security check could not load. Check your connection and try again."

/** UX 8.2: shown on the sign-in form when a server still asks to confirm the email after a sign-up (D151). */
internal const val CONFIRM_EMAIL_NOTICE = "Check your inbox to confirm your email, then sign in."

/** UX 8.2: the shortest password the sign-up form accepts (D151); the server may ask for more. */
internal const val SIGNUP_MIN_PASSWORD = 8

/**
 * UX 8.2 sign-in errors as (`error_class`, message). The CAPTCHA refusal (D95, GoTrue `captcha_failed`:
 * "captcha protection: request disallowed ...") is checked first, since its text is no credentials error.
 */
internal fun classifySignInError(e: Throwable): Pair<String, String> {
    val m = e.message.orEmpty()
    return when {
        e is java.io.IOException || e::class.simpleName == "HttpRequestException" -> "offline" to "No internet. The first sign-in needs a connection."
        m.contains("captcha", ignoreCase = true) -> "captcha" to "Security check failed. Try again."
        m.contains("Invalid login", ignoreCase = true) -> "credentials" to "Email or password is wrong."
        m.contains("rate", ignoreCase = true) -> "rate_limited" to "Too many attempts. Wait a minute and try again."
        else -> "server" to "Sign-in failed. Check your email and password."
    }
}

/**
 * UX 8.2 sign-up errors as (`error_class`, message) (D151). Only the GoTrue error code and description are read:
 * supabase-kt appends the request URL (`.../auth/v1/signup`) and headers to the message, which must not match.
 */
internal fun classifySignUpError(e: Throwable): Pair<String, String> {
    val m = e.message.orEmpty().substringBefore("\nURL:")
    fun has(vararg s: String) = s.any { m.contains(it, ignoreCase = true) }
    return when {
        e is java.io.IOException || e::class.simpleName == "HttpRequestException" -> "offline" to "No internet. Creating an account needs a connection."
        has("captcha") -> "captcha" to "Security check failed. Try again."
        has("already registered", "already been registered", "user_already_exists", "email_exists") ->
            "already_registered" to "This email already has an account. Sign in instead."
        e::class.simpleName == "AuthWeakPasswordException" || has("weak_password", "weak password", "password should") ->
            "weak_password" to (passwordMinimum(m)?.let { "Use at least $it characters for the password." } ?: "Choose a stronger password.")
        has("email_address_invalid", "validate email", "invalid format", "is invalid") -> "invalid_email" to "That email address doesn't look right."
        has("signup_disabled", "signups not allowed", "email_provider_disabled", "signups are disabled") ->
            "signup_disabled" to "New accounts can't be created at the moment."
        has("rate", "security purposes") -> "rate_limited" to "Too many attempts. Wait a minute and try again."
        else -> "server" to "Couldn't create the account. Try again later."
    }
}

/** "Password should be at least 8 characters." -> 8 (GoTrue's weak-password text), else null. */
private fun passwordMinimum(m: String): Int? = Regex("at least (\\d+) characters", RegexOption.IGNORE_CASE).find(m)?.groupValues?.get(1)?.toIntOrNull()

/**
 * D116: the TOTP factor to verify after a password sign-in, or null when no second step applies (the session
 * is already `aal2`, or the account has no verified TOTP factor). Picks the oldest factor, ties by id.
 */
internal fun totpFactorToVerify(level: MfaLevel, factors: List<UserMfaFactor>): String? {
    if (level.current != AuthenticatorAssuranceLevel.AAL1 || level.next != AuthenticatorAssuranceLevel.AAL2) return null
    return factors.filter { it.isVerified && it.factorType == "totp" }
        .sortedWith(compareBy<UserMfaFactor> { it.createdAt }.thenBy { it.id })
        .firstOrNull()?.id
}

/** D116 / UX 8.2 errors of the authenticator-code step as (`error_class`, message). */
internal fun classifyMfaError(e: Throwable): Pair<String, String> {
    val m = e.message.orEmpty()
    return when {
        e is java.io.IOException || e::class.simpleName == "HttpRequestException" -> "offline" to "No internet. The first sign-in needs a connection."
        m.contains("rate", ignoreCase = true) && !m.contains("TOTP", ignoreCase = true) -> "rate_limited" to "Too many attempts. Wait a minute and try again."
        else -> "mfa_code" to "Code is wrong or expired. Try again."
    }
}

/**
 * Which top-level flow the app shows (UX 8.1): the welcome screen and its forms (D151, D152), the access check and
 * its rejection, onboarding or the main app. [SIGNING_OUT] covers the erase of D155, and stays with an error and
 * "Try again" when the erase failed.
 */
enum class Gate { STARTING, WELCOME, SIGN_IN, SIGN_UP, CHECKING, NOT_ALLOWED, SCHEMA_NOT_EXPOSED, OFFLINE, ONBOARDING, READY, SIGNING_OUT }

/** Where the app goes at start for the stored account (UX 8.1, D152, D153); [CHECK] runs the access check first. */
internal enum class StartRoute { WELCOME, READY, ONBOARDING, CHECK }

/**
 * The start route: no account opens the welcome screen; a local-only or moved phone never talks to the server and
 * opens by its profile; a syncing account that has not finished onboarding runs the access check first.
 */
internal fun startRoute(mode: AccountMode, moved: Boolean, onboarded: Boolean): StartRoute = when {
    mode == AccountMode.NONE -> StartRoute.WELCOME
    mode == AccountMode.LOCAL || moved -> if (onboarded) StartRoute.READY else StartRoute.ONBOARDING
    onboarded -> StartRoute.READY
    else -> StartRoute.CHECK
}

/**
 * Whether a signed-in auth user may become the phone's account through `AccountStore.remember` (D152, D153): only
 * while the phone has no account or already syncs with this build's server. A local-only or moved phone's rows
 * reach an account only through the move (`AccountMover`).
 */
internal fun mayRemember(mode: AccountMode, moved: Boolean): Boolean = mode == AccountMode.NONE || (mode == AccountMode.SERVER && !moved)

/** The steps of moving a local-only or moved phone's data into an account (D153, UX 15.12). */
enum class MoveStep { CHOOSE, SIGN_IN, SIGN_UP, MOVING, DONE, HAS_DATA, FAILED, REJECTED }

/** Where back leads from a move step: null closes the flow, and [MoveStep.MOVING] stays where it is. */
internal fun moveBack(step: MoveStep): MoveStep? = when (step) {
    MoveStep.SIGN_IN, MoveStep.SIGN_UP -> MoveStep.CHOOSE
    MoveStep.MOVING -> MoveStep.MOVING
    MoveStep.CHOOSE, MoveStep.DONE, MoveStep.HAS_DATA, MoveStep.FAILED, MoveStep.REJECTED -> null
}

data class AppState(
    val gate: Gate = Gate.STARTING,
    val busy: Boolean = false,
    val error: String? = null,
    val email: String? = null,
    /** The password was accepted and the authenticator code is being asked (D116). */
    val mfaPending: Boolean = false,
    /** Who the phone's rows belong to (D152). */
    val mode: AccountMode = AccountMode.NONE,
    /** A signed-in account whose server is not this build's (D153): not synced until its data moves. */
    val moved: Boolean = false,
    /** An information line on the sign-in form, e.g. [CONFIRM_EMAIL_NOTICE]. */
    val notice: String? = null,
    /** The email the sign-in or sign-up form starts with. */
    val formEmail: String = "",
    /** The open step of the move flow (D153), null while it is closed. */
    val move: MoveStep? = null,
    /** Sign-out could not erase the phone's data (D155); shown on the signing-out screen with "Try again". */
    val signOutError: String? = null,
    /**
     * The "Server needs an update" and "No connection" screens may offer "Sign out" (UX 8.3): nothing waits for upload
     * and no dead letter is left, the rule of Settings' sign-out, which erases the phone (D155).
     */
    val mayLeave: Boolean = false,
)

/** UX 8.2: "Use without an account" failed. */
internal const val LOCAL_START_ERROR = "Couldn't start the app without an account. Try again."

/** UX 8.2 / 15.12: the phone's data could not be erased (D155); the signing-out screen offers "Try again". */
internal const val SIGN_OUT_ERROR = "Couldn't remove this phone's data. Try again."

/**
 * The gate (UX 8.1-8.3). Without an account the welcome screen offers "Create account" (D151, when the build allows
 * it), "Sign in" and "Use without an account" (D152). After a sign-in or sign-up the access probe runs, then one sync
 * pulls an existing profile (a reinstall keeps its onboarding), and only then is a local profile created; nothing is
 * written locally before access is granted. Once onboarded the app opens offline without any check. A local-only
 * phone and a moved one (D153) never call the server at start, and their auth user is never remembered: their data
 * reaches an account only through the move flow ([moveSignIn], [moveSignUp]).
 */
class AppViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state

    init {
        viewModelScope.launch {
            runCatching { c.supabase.auth.awaitInitialization() }
            val mode = c.account.mode()
            val moved = c.account.serverMoved(c.serverUrl)
            when {
                mode == AccountMode.NONE -> {
                    // A session without an account (a sign-in that never finished): start clean, locally only.
                    if (c.supabase.auth.currentSessionOrNull() != null) runCatching { c.supabase.auth.clearSession() }
                }
                moved -> {
                    // D153: the stored session belongs to the old server; drop it locally and never remember its user.
                    // A recorded move keeps its session: it belongs to the new account the move is finishing into.
                    if (c.account.pendingAdoption() == null) runCatching { c.supabase.auth.clearSession() }
                }
                mode == AccountMode.SERVER -> {
                    // Offline with an expired token the auth client reports no user while its refresh fails; the
                    // remembered account keeps the app usable (offline-first) until an explicit sign-out.
                    val user = c.supabase.auth.currentUserOrNull()
                    if (user != null) c.account.remember(user.id, user.email, c.serverUrl)
                }
                else -> Unit
            }
            refreshAccount()
            val profile = when {
                mode == AccountMode.NONE -> null
                mode == AccountMode.LOCAL || moved -> c.profiles.get() ?: c.profiles.ensure()
                else -> c.profiles.get()
            }
            when (startRoute(mode, moved, profile?.onboarding_completed_at != null)) {
                StartRoute.WELCOME -> _state.update { it.copy(gate = Gate.WELCOME) }
                StartRoute.READY -> _state.update { it.copy(gate = Gate.READY) }
                StartRoute.ONBOARDING -> _state.update { it.copy(gate = Gate.ONBOARDING) }
                StartRoute.CHECK -> check()
            }
        }
    }

    /** Copies the account store's mode, moved flag and email into the state (D152, D153). */
    private fun refreshAccount() {
        val mode = c.account.mode()
        _state.update {
            it.copy(
                mode = mode, moved = c.account.serverMoved(c.serverUrl),
                email = if (mode == AccountMode.SERVER) c.supabase.auth.currentUserOrNull()?.email ?: c.account.email() else null,
            )
        }
    }

    /** Welcome -> the sign-in form (UX 8.2). */
    fun openSignIn() = _state.update { it.copy(gate = Gate.SIGN_IN, error = null, notice = null) }

    /** Welcome -> the sign-up form (UX 8.2, D151). */
    fun openSignUp() = _state.update { it.copy(gate = Gate.SIGN_UP, error = null, notice = null) }

    /** Back from a form to the welcome screen (not while a request runs); a half-finished code step is dropped (D116). */
    fun backToWelcome() {
        if (_state.value.busy) return
        if (_state.value.mfaPending) cancelMfa()
        _state.update { it.copy(gate = Gate.WELCOME, error = null, notice = null) }
    }

    fun signIn(email: String, password: String, captchaToken: String?) = authenticate(email, password, captchaToken) {
        rememberSignedIn(email)
    }

    /**
     * D151: creates an account. With email confirmation off a session exists at once and the app continues as after
     * a sign-in; a server that still confirms emails gets the notice and the sign-in form with the email filled in.
     */
    fun signUp(email: String, password: String, captchaToken: String?) = register(
        email, password, captchaToken,
        confirmFirst = { e -> _state.update { it.copy(gate = Gate.SIGN_IN, notice = CONFIRM_EMAIL_NOTICE, formEmail = e) } },
    ) { rememberSignedIn(email) }

    /**
     * The auth user becomes the phone's account, then the access check and onboarding run (UX 8.2-8.3). A phone
     * without an account first erases what is left on it (D155), so the account starts empty.
     */
    private suspend fun rememberSignedIn(email: String) {
        val u = c.supabase.auth.currentUserOrNull() ?: return
        if (!mayRemember(c.account.mode(), c.account.serverMoved(c.serverUrl))) {
            // The phone already holds rows of a local-only or moved account; they reach an account only by the move.
            runCatching { c.supabase.auth.signOut(SignOutScope.LOCAL) }
            _state.update { it.copy(error = "This phone already holds data. Close the app, open it again and set up the account in Settings.") }
            return
        }
        if (c.account.mode() == AccountMode.NONE) {
            try {
                c.localWiper.clearLeftovers()
            } catch (e: Exception) {
                runCatching { c.supabase.auth.signOut(SignOutScope.LOCAL) }
                _state.update { it.copy(error = SIGN_OUT_ERROR) }
                return
            }
        }
        c.account.remember(u.id, u.email, c.serverUrl)
        refreshAccount()
        _state.update { it.copy(email = u.email ?: email.trim(), notice = null) }
        check()
    }

    /**
     * "Use without an account" (D152): a random local user id and a profile, then onboarding. No access check and no
     * sync; nothing is queued for upload.
     */
    fun useWithoutAccount() {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try {
                startLocal()
            } catch (e: Exception) {
                // The welcome screen stays, so the phone must not keep the local account startLocal may have stored.
                runCatching { c.account.forget() }
                refreshAccount()
                _state.update { it.copy(error = LOCAL_START_ERROR) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    /** A phone without an account first erases what is left on it (D155), then gets its local id. */
    private suspend fun startLocal() {
        c.localWiper.clearLeftovers()
        c.account.startLocal()
        val p = c.profiles.ensure()
        runCatching { c.fgsEvent("local_mode_started", emptyMap()) }
        refreshAccount()
        _state.update {
            it.copy(gate = if (p.onboarding_completed_at != null) Gate.READY else Gate.ONBOARDING, error = null, notice = null, mfaPending = false)
        }
    }

    /**
     * Sign in again after the session expired (D94): only the remembered account is accepted, so one account's
     * rows are never uploaded under another; then the upload resumes. No access check, no onboarding. Only offered
     * while the phone syncs (D152), so the account is never local-only or moved here.
     */
    fun reauth(email: String, password: String, captchaToken: String?, onDone: () -> Unit) = authenticate(
        email, password, captchaToken,
        accept = {
            val u = c.supabase.auth.currentUserOrNull()
            val remembered = c.account.userId()
            val ok = u != null && remembered != null && u.id == remembered && c.syncActive()
            if (!ok) {
                runCatching { c.supabase.auth.signOut(SignOutScope.LOCAL) }
                val who = c.account.email()?.let(::mask) ?: "another account"
                _state.update { it.copy(error = "This phone holds the data of $who. Sign in with that account.") }
            }
            ok
        },
    ) {
        val u = c.supabase.auth.currentUserOrNull() ?: return@authenticate
        c.account.remember(u.id, u.email, c.serverUrl)
        _state.update { it.copy(email = u.email ?: email.trim()) }
        c.sync.syncNow()
        onDone()
    }

    /** The TOTP factor and the rest of the sign-in while the authenticator code is asked (D116). */
    private var mfaFactorId: String? = null
    private var afterMfa: (suspend () -> Unit)? = null

    /** Verifies the authenticator code (D116); the session becomes `aal2`, then the sign-in continues. */
    fun verifyMfa(code: String) {
        val factorId = mfaFactorId ?: return
        val then = afterMfa ?: return
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try {
                c.supabase.auth.mfa.createChallengeAndVerify(factorId = factorId, code = code.trim())
                mfaFactorId = null
                afterMfa = null
                _state.update { it.copy(mfaPending = false) }
                then()
            } catch (e: Exception) {
                val (cls, msg) = classifyMfaError(e)
                _state.update { it.copy(error = msg) }
                runCatching { c.fgsEvent("signin_failed", mapOf("error_class" to cls)) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    /** Cancel on the code step (D116): the half-finished `aal1` session is signed out; the password form returns. */
    fun cancelMfa() {
        mfaFactorId = null
        afterMfa = null
        _state.update { it.copy(mfaPending = false, error = null) }
        viewModelScope.launch { runCatching { c.supabase.auth.signOut(SignOutScope.LOCAL) } }
    }

    fun clearError() = _state.update { it.copy(error = null, notice = null) }

    /** The Turnstile widget gave no token (D95); [code] is the widget's error code, kept out of telemetry. */
    fun captchaFailed(@Suppress("UNUSED_PARAMETER") code: String) {
        _state.update { it.copy(error = CAPTCHA_WIDGET_MESSAGE) }
        viewModelScope.launch { runCatching { c.fgsEvent("signin_failed", mapOf("error_class" to "captcha_widget")) } }
    }

    /** The Turnstile widget gave no token on the sign-up form (D95, D151). */
    fun signUpCaptchaFailed(@Suppress("UNUSED_PARAMETER") code: String) {
        _state.update { it.copy(error = CAPTCHA_WIDGET_MESSAGE) }
        viewModelScope.launch { runCatching { c.fgsEvent("signup_failed", mapOf("error_class" to "captcha")) } }
    }

    /**
     * Password sign-in; [accept] may refuse the signed-in account before anything else happens. With a verified
     * TOTP factor the code step comes next (D116) and [then] runs after it; otherwise [then] runs at once.
     */
    private fun authenticate(
        email: String, password: String, captchaToken: String?,
        accept: suspend () -> Boolean = { true }, then: suspend () -> Unit,
    ) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try {
                c.supabase.auth.signInWith(Email) {
                    this.email = email.trim()
                    this.password = password
                    this.captchaToken = captchaToken
                }
                if (!accept()) return@launch
                val mfa = c.supabase.auth.mfa
                val factorId = totpFactorToVerify(mfa.getAuthenticatorAssuranceLevel(), mfa.verifiedFactors)
                if (factorId != null) {
                    mfaFactorId = factorId
                    afterMfa = then
                    _state.update { it.copy(mfaPending = true) }
                } else {
                    then()
                }
            } catch (e: Exception) {
                val (cls, msg) = classifySignInError(e)
                _state.update { it.copy(error = msg) }
                // Written only when a user id is known (a previous sign-in on this device); never the email (UX 20.9).
                runCatching { c.fgsEvent("signin_failed", mapOf("error_class" to cls)) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    /**
     * Email sign-up (D151). [then] runs when the server returned a session (email confirmation off); [confirmFirst]
     * gets the trimmed email when the server asks to confirm it first. A new account has no TOTP factor (D116).
     */
    private fun register(
        email: String, password: String, captchaToken: String?,
        confirmFirst: (String) -> Unit, then: suspend () -> Unit,
    ) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null, notice = null) }
            try {
                // supabase-kt returns the new user only when no session was created (confirmation pending).
                val pending = c.supabase.auth.signUpWith(Email) {
                    this.email = email.trim()
                    this.password = password
                    this.captchaToken = captchaToken
                }
                if (pending != null || c.supabase.auth.currentSessionOrNull() == null) confirmFirst(email.trim()) else then()
            } catch (e: Exception) {
                val (cls, msg) = classifySignUpError(e)
                _state.update { it.copy(error = msg) }
                // Like signin_failed: written only when the phone has a user id (UX 20.9); never the email.
                runCatching { c.fgsEvent("signup_failed", mapOf("error_class" to cls)) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    /** Re-runs the access probe (UX 8.3 "Check again") and the first pull. */
    fun check() {
        viewModelScope.launch {
            _state.update { it.copy(gate = Gate.CHECKING, error = null) }
            when (val r = c.accessCheck.run()) {
                AccessCheck.Result.Allowed -> {
                    runCatching { c.syncEngine.run("signin") }
                    val p = c.profiles.ensure()
                    _state.update { it.copy(gate = if (p.onboarding_completed_at != null) Gate.READY else Gate.ONBOARDING) }
                }
                AccessCheck.Result.NotAllowed -> {
                    _state.update { it.copy(gate = Gate.NOT_ALLOWED) }
                    // The row cannot be pushed (RLS rejects an account without access); it stays local as a record.
                    runCatching { c.fgsEvent("allowlist_rejected", emptyMap()) }
                }
                AccessCheck.Result.SchemaNotExposed -> {
                    val leave = mayLeave()
                    _state.update { it.copy(gate = Gate.SCHEMA_NOT_EXPOSED, mayLeave = leave) }
                }
                is AccessCheck.Result.Failed -> {
                    val p = c.profiles.get()
                    val leave = mayLeave()
                    _state.update {
                        it.copy(
                            gate = when {
                                p?.onboarding_completed_at != null -> Gate.READY
                                p != null -> Gate.ONBOARDING
                                else -> Gate.OFFLINE
                            },
                            error = "Server unreachable (${r.errorClass}). Try again when you have a connection.",
                            mayLeave = leave,
                        )
                    }
                }
            }
        }
    }

    fun onboardingDone() = _state.update { it.copy(gate = Gate.READY) }

    /** Sign-out is blocked while unsynced or dead-lettered rows exist (DATA_MODEL 11.10). */
    suspend fun canSignOut(): Boolean = c.db.outbox().depth() == 0 && c.sync.deadLetters().isEmpty()

    private suspend fun mayLeave(): Boolean = runCatching { canSignOut() }.getOrDefault(false)

    /**
     * Settings sign-out (D155), after the upload check and the confirmation, and "Sign out" on the "Server needs an
     * update" and "No connection" screens (UX 8.3), which offer it only when the same check passes: the phone's
     * fitness data is erased, the session ends and the welcome screen opens. Signing in again restores the data from
     * the server.
     */
    fun signOut() {
        viewModelScope.launch {
            if (!canSignOut()) return@launch
            leaveAccount()
        }
    }

    /**
     * UX 8.3 "Sign out" on the rejection screen: the account never had access, so nothing of it can upload and the
     * upload check does not apply; the erase of D155 removes what the check wrote (the `allowlist_rejected` row).
     */
    fun signOutRejected() {
        viewModelScope.launch { leaveAccount() }
    }

    /**
     * UX 8.3 "Use without an account": the auth session is signed out and the account's rows erased (D155) as in
     * [signOutRejected], then local mode starts (D152).
     */
    fun useWithoutAccountRejected() {
        viewModelScope.launch { leaveThenLocal() }
    }

    private suspend fun leaveThenLocal() {
        if (!leaveAccount(welcome = false, thenLocal = true)) return
        try {
            startLocal()
        } catch (e: Exception) {
            runCatching { c.account.forget() }
            _state.value = AppState(gate = Gate.WELCOME, error = LOCAL_START_ERROR)
        }
    }

    /** What "Try again" on the signing-out screen continues with: local mode after the erase (UX 8.3), or the welcome screen. */
    private var retryThenLocal = false

    /**
     * "Try again" after a failed erase (D155): the erase runs again from the start. The account is already forgotten
     * and the erase recorded, so the app start would finish it as well.
     */
    fun retrySignOut() {
        if (_state.value.gate != Gate.SIGNING_OUT || _state.value.signOutError == null) return
        viewModelScope.launch { if (retryThenLocal) leaveThenLocal() else leaveAccount() }
    }

    /**
     * Ends the account (D155): erase the phone's fitness data, end the session, forget the account, then the welcome
     * screen unless [welcome] is false. A failed erase keeps the signing-out screen with the error and "Try again"
     * ([retrySignOut]): the account is forgotten by then, so no screen of it can return.
     */
    private suspend fun leaveAccount(welcome: Boolean = true, thenLocal: Boolean = false): Boolean {
        _state.update { it.copy(gate = Gate.SIGNING_OUT, signOutError = null) }
        try {
            c.localWiper.wipe()
        } catch (e: Exception) {
            retryThenLocal = thenLocal
            _state.update { it.copy(gate = Gate.SIGNING_OUT, signOutError = SIGN_OUT_ERROR) }
            return false
        }
        runCatching { c.supabase.auth.signOut() }
        runCatching { c.supabase.auth.clearSession() }
        c.account.forget()
        mfaFactorId = null
        afterMfa = null
        _state.value = AppState(gate = if (welcome) Gate.WELCOME else Gate.SIGNING_OUT)
        return true
    }

    // ---- D153: move a local-only or moved phone's data into an account on this build's server ----

    /**
     * Settings or the Today banner opens the move flow; only a local-only or moved phone has one. Decided by the
     * account, not by whether the phone syncs: a build without sync (the sandbox, F27) has accounts that need no move.
     */
    fun openMove() {
        if (!c.account.needsMove(c.serverUrl)) return
        _state.update { it.copy(move = MoveStep.CHOOSE, error = null, notice = null, formEmail = c.account.email().orEmpty()) }
    }

    fun moveTo(step: MoveStep) {
        if (_state.value.move == MoveStep.MOVING) return
        _state.update { it.copy(move = step, error = null, notice = null) }
    }

    /** Back inside the move flow (UX 15.12): blocked while a request runs and while the data moves. */
    fun moveBackPressed() {
        val step = _state.value.move ?: return
        if (_state.value.busy) return
        if (_state.value.mfaPending) cancelMfa()
        when (val to = moveBack(step)) {
            MoveStep.MOVING -> Unit
            null -> closeMove()
            else -> moveTo(to)
        }
    }

    /**
     * Closes the move flow. A session that never moved anything (a failed move, a refused account) is signed out
     * locally, so the phone stays as it was: local-only or moved, with no auth user.
     */
    fun closeMove() {
        val step = _state.value.move ?: return
        if (step == MoveStep.MOVING) return
        _state.update { it.copy(move = null, error = null, notice = null) }
        if (step != MoveStep.DONE && c.account.needsMove(c.serverUrl)) {
            viewModelScope.launch {
                if (c.supabase.auth.currentSessionOrNull() != null) {
                    runCatching { c.supabase.auth.signOut(SignOutScope.LOCAL) }
                    runCatching { c.supabase.auth.clearSession() }
                }
            }
        }
    }

    /** The move flow's sign-in: any account on this build's server (not D94's "same account only"), MFA included. */
    fun moveSignIn(email: String, password: String, captchaToken: String?) = authenticate(email, password, captchaToken) { runMove() }

    /** The move flow's sign-up (D151); a server that confirms emails first sends the user to the sign-in step. */
    fun moveSignUp(email: String, password: String, captchaToken: String?) = register(
        email, password, captchaToken,
        confirmFirst = { e -> _state.update { it.copy(move = MoveStep.SIGN_IN, notice = CONFIRM_EMAIL_NOTICE, formEmail = e) } },
    ) { runMove() }

    /** "Try again" after a failed move: the session is still there. */
    fun retryMove() {
        if (_state.value.move != MoveStep.FAILED) return
        viewModelScope.launch { runMove() }
    }

    /**
     * The access check first (a closed registration refuses the account before any row changes), then the move.
     * Never throws: an unexpected failure leaves the session for a retry, like [AccountMover.Outcome.Failed].
     */
    private suspend fun runMove() {
        _state.update { it.copy(move = MoveStep.MOVING, error = null, notice = null) }
        val access = runCatching { c.accessCheck.run() }.getOrElse { AccessCheck.Result.Failed("exception") }
        when (access) {
            AccessCheck.Result.Allowed -> Unit
            AccessCheck.Result.NotAllowed -> {
                runCatching { c.supabase.auth.signOut(SignOutScope.LOCAL) }
                runCatching { c.supabase.auth.clearSession() }
                _state.update { it.copy(move = MoveStep.REJECTED) }
                return
            }
            else -> {
                _state.update { it.copy(move = MoveStep.FAILED) }
                return
            }
        }
        val outcome = try {
            c.accountMover.moveIntoSignedInAccount()
        } catch (e: Exception) {
            AccountMover.Outcome.Failed(e::class.simpleName ?: "exception")
        }
        when (outcome) {
            is AccountMover.Outcome.Moved -> {
                refreshAccount()
                _state.update { it.copy(move = MoveStep.DONE) }
            }
            AccountMover.Outcome.AccountHasData -> _state.update { it.copy(move = MoveStep.HAS_DATA) }
            is AccountMover.Outcome.Failed -> _state.update { it.copy(move = MoveStep.FAILED) }
        }
    }
}
