package dev.fitnessapp.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.ui.platform.LocalContext
import dev.fitnessapp.app.platform.AppClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.nav.AppKey
import dev.fitnessapp.app.nav.Routes
import dev.fitnessapp.app.nav.Tab
import dev.fitnessapp.app.ui.auth.GateMessageScreen
import dev.fitnessapp.app.ui.challenges.ChallengeDashboardRoute
import dev.fitnessapp.app.ui.challenges.ChallengeWeek
import dev.fitnessapp.app.ui.challenges.HabitDays
import dev.fitnessapp.app.ui.challenges.ChallengeSetupRoute
import dev.fitnessapp.app.ui.challenges.ChallengesRoute
import dev.fitnessapp.app.ui.auth.LoadingScreen
import dev.fitnessapp.app.ui.auth.MoveAccountFlow
import dev.fitnessapp.app.ui.auth.SignInScreen
import dev.fitnessapp.app.ui.auth.SignUpScreen
import dev.fitnessapp.app.ui.auth.WelcomeScreen
import dev.fitnessapp.app.ui.live.LiveSessionRoute
import dev.fitnessapp.app.ui.testday.TestDayRoute
import dev.fitnessapp.app.ui.onboarding.OnboardingScreen
import dev.fitnessapp.app.ui.summary.SummaryRoute
import dev.fitnessapp.app.ui.today.TodayRoute
import dev.fitnessapp.app.ui.you.DataSyncRoute
import dev.fitnessapp.app.ui.you.EraseWarningDialog
import dev.fitnessapp.app.ui.you.SIGNED_OUT_SIGN_IN
import dev.fitnessapp.app.ui.you.eraseWarning
import dev.fitnessapp.app.ui.you.EquipmentRoute
import dev.fitnessapp.app.ui.you.ReliabilityRoute
import dev.fitnessapp.app.ui.you.YouRoute
import dev.fitnessapp.app.ui.exercises.ExerciseDetailRoute
import dev.fitnessapp.app.ui.exercises.ExercisesRoute
import dev.fitnessapp.app.ui.friends.AddFriendRoute
import dev.fitnessapp.app.ui.friends.FriendAccess
import dev.fitnessapp.app.ui.friends.FriendsRoute
import dev.fitnessapp.app.ui.together.VisitRoute
import dev.fitnessapp.app.ui.history.HistoryRoute
import dev.fitnessapp.app.ui.history.SessionDetailRoute
import dev.fitnessapp.app.session.SessionService
import dev.fitnessapp.app.ui.common.FitNavBar
import dev.fitnessapp.app.ui.common.NavItem
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.data.account.AccountMode
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The gates of UX 8.1-8.3: the welcome screen and its sign-in and sign-up forms while the phone has no account
 * (D151, D152), the access check and its rejection, onboarding, then the main app with the move flow of D153 drawn
 * over it while open.
 */
@Composable
fun AppRoot(c: AppContainer, route: MutableStateFlow<Routes.Target?>) {
    val vm: AppViewModel = viewModel(factory = viewModelFactory { initializer { AppViewModel(c) } })
    val state by vm.state.collectAsState()
    when (state.gate) {
        Gate.STARTING, Gate.CHECKING -> LoadingScreen(if (state.gate == Gate.CHECKING) "Checking your account…" else "")
        // D155: the erase (rejection screen, another account, "Erase this phone's data"); a failed erase keeps this
        // screen with "Try again", and the account is already forgotten.
        Gate.SIGNING_OUT -> if (state.signOutError == null) LoadingScreen(if (state.erasing) "Erasing this phone's data…" else "Signing out…") else GateMessageScreen(
            if (state.erasing) "Erasing didn't finish" else "Signing out didn't finish",
            if (state.erasing) "The app finishes removing this phone's data when you try again, or the next time it opens."
            else "Your data is safe in your account. The app finishes removing it from this phone when you try again, or the next time it opens.",
            null, "Try again", vm::retrySignOut, null, {}, error = state.signOutError,
        )
        Gate.WELCOME -> WelcomeScreen(state.busy, state.error, vm::openSignUp, vm::openSignIn, vm::useWithoutAccount)
        Gate.SIGN_IN -> {
            BackHandler { vm.backToWelcome() }
            SignInScreen(
                state.busy, state.error, vm::signIn, vm::captchaFailed,
                initialEmail = state.formEmail, notice = state.notice, onBack = vm::backToWelcome,
                mfaPending = state.mfaPending, onMfaCode = vm::verifyMfa, onMfaCancel = vm::cancelMfa,
                reset = vm.passwordReset,
            )
        }
        Gate.SIGN_UP -> {
            BackHandler { vm.backToWelcome() }
            SignUpScreen(state.busy, state.error, vm::signUp, vm::signUpCaptchaFailed, initialEmail = state.formEmail, onBack = vm::backToWelcome)
        }
        // UX 8.3: no access (an account outside the allowlist while registration is closed, D151's kill switch).
        Gate.NOT_ALLOWED -> GateMessageScreen(
            "This account can't use the app right now",
            "Registration is closed at the moment. Check again later, or use the app without an account.",
            state.email, "Check again", vm::check, "Sign out", vm::signOutRejected,
            tertiary = "Use without an account", onTertiary = vm::useWithoutAccountRejected,
        )
        // UX 8.3: "Sign out" keeps the phone's data (D155), so nothing can be lost and it is always offered.
        Gate.SCHEMA_NOT_EXPOSED -> GateMessageScreen(
            "Server needs an update", "The app can't use the server yet. Try again later.", state.email, "Check again", vm::check,
            "Sign out", vm::signOut,
        )
        Gate.OFFLINE -> GateMessageScreen(
            "No connection", state.error ?: "The first sign-in needs internet.", state.email, "Try again", vm::check,
            "Sign out", vm::signOut,
        )
        Gate.ONBOARDING -> OnboardingScreen(c, vm::onboardingDone)
        Gate.READY -> Box(Modifier.fillMaxSize()) {
            MainNav(c, vm, route, overlay = state.move != null, mode = state.mode, moved = state.moved, signedOut = state.signedOut)
            // D153: drawn over the main app so its back stack and tab survive the flow.
            if (state.move != null) MoveAccountFlow(state, vm)
        }
    }
}

/** The main app behind the gates: its tabs, and the pages on top of them. */
@Composable
internal fun MainNav(
    c: AppContainer, appVm: AppViewModel, route: MutableStateFlow<Routes.Target?>, overlay: Boolean, mode: AccountMode, moved: Boolean,
    signedOut: Boolean,
) {
    // D152/D153/D155: whether this phone syncs follows the account's mode, server and sign-out; re-read when they change.
    val syncing = remember(mode, moved, signedOut) { c.syncActive() }
    val backStack = rememberSaveable(saver = BackStackSaver) { mutableStateListOf<AppKey>(AppKey.Main) }
    var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
    // A day tapped in Today's week strip: the Plan tab opens at that week with the day marked (UX 9.7, D82, D114).
    var weekFocus by remember { mutableStateOf<java.time.LocalDate?>(null) }
    // "Start with Sanne" on the page of a visit: Today starts it, as every session (UX 28.4).
    var startVisit by remember { mutableStateOf<String?>(null) }
    val pending by route.collectAsState()
    val scope = rememberCoroutineScope()

    /** Opens [k]. A page is never open twice: one that lies below comes up. */
    fun push(k: AppKey) {
        if (backStack.lastOrNull() == k) return
        backStack.remove(k)
        backStack.add(k)
    }

    fun pop() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    // After a restart an open session comes back to the front (UX 3.4), under the page that a notification asks for.
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(pending) {
        val target = pending // a delegated property does not smart-cast
        val active = c.sessionRepository.observeActiveOnce()
        val session = active?.let(::sessionKey)
        if (!started && session != null && session !in backStack && target != Routes.Target.CurrentSession) {
            push(session)
            restored(c, active.id)
        }
        started = true
        when (target) {
            null, Routes.Target.Today -> {}
            Routes.Target.DataSync -> push(AppKey.DataSync)
            Routes.Target.CurrentSession -> if (session != null) {
                if (session !in backStack) c.sessionEvent(active.id, "session_resumed", mapOf("via" to "notification"))
                push(session)
            }
            // N-HABIT Start (ANDROID.md 17): the habit's home mini-session; an open session wins.
            is Routes.Target.Habit -> {
                c.reminders.action("start")
                val key = session ?: runCatching {
                    val now = java.time.Instant.now()
                    val day = HabitDays.of(c, dev.fitnessapp.algo.core.clock.Week.localDate(now, ChallengeWeek.ZONE), now) ?: error("no running challenge")
                    c.challengeSessions.startHabit(day, target.habitId, "notification").also { dev.fitnessapp.app.session.SessionService.start(c.appContext) }
                }.getOrNull()?.let(AppKey::LiveSession)
                key?.let(::push)
            }
            Routes.Target.Update -> c.updates.checkNow()
            // N-PROGRAM-UPDATE (D145): the challenge's dashboard.
            is Routes.Target.Challenge -> push(AppKey.ChallengeDashboard(target.enrollmentId))
            is Routes.Target.Visit -> push(AppKey.Visit(target.visitId))
        }
        route.value = null
    }

    // `screen_viewed` on navigation, at most once per screen and `SCREEN_VIEW_MIN_GAP_MS` (UX 20.9).
    val top = backStack.lastOrNull()
    val screen = screenName(top, tab)
    val lastViews = remember { mutableMapOf<String, Long>() }
    LaunchedEffect(screen) {
        val now = AppClock.nowMs()
        if (now - (lastViews[screen] ?: 0L) >= SCREEN_VIEW_MIN_GAP_MS) {
            lastViews[screen] = now
            c.screenViewed(screen, emptyMap())
        }
    }

    fun openSignIn() {
        appVm.clearError()
        push(AppKey.SignIn)
    }

    // Whether this phone can have friends: they need an account that syncs with this build's server (UX 28.2).
    val access = when {
        mode == AccountMode.LOCAL || moved -> FriendAccess.NO_ACCOUNT
        signedOut -> FriendAccess.SIGNED_OUT
        !syncing -> FriendAccess.OFF
        else -> FriendAccess.OK
    }

    /** "With a friend" (UX 28.3): a new invite, for [date] when it was opened from a day; somebody without friends adds one first. */
    fun invite(date: java.time.LocalDate?) {
        push(AppKey.Visit(date = date?.toString()))
        if (access == FriendAccess.OK) scope.launch { if (c.db.friends().all().isEmpty()) push(AppKey.AddFriend) }
    }

    fun openSession(id: String, via: String) {
        scope.launch {
            // A test session (UX 14.9) resumes in its wizard, any other in the live session.
            push(c.sessionRepository.session(id)?.let(::sessionKey) ?: AppKey.LiveSession(id))
            if (via != "start") c.sessionEvent(id, "session_resumed", mapOf("via" to via))
        }
    }

    NavDisplay(
        backStack = backStack,
        onBack = { pop() },
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
        entryProvider = entryProvider {
            entry<AppKey.Main> {
                Scaffold(
                    containerColor = Fit.Ground,
                    bottomBar = {
                        FitNavBar(NAV_ITEMS, Tab.entries.indexOf(tab), onSelect = { i ->
                            val t = Tab.entries[i]
                            if (tab == t) scope.launch { c.screenViewed(screenName(AppKey.Main, t), mapOf("tab_reselected" to true)) }
                            tab = t
                        })
                    },
                ) { pad ->
                    val m = Modifier.padding(pad)
                    when (tab) {
                        Tab.TODAY -> TodayRoute(
                            c, m, onOpenSession = { id, resumed -> openSession(id, if (resumed) "today_card" else "start") }, onOpenSync = { push(AppKey.DataSync) },
                            onOpenTest = { push(AppKey.TestDay(it, null)) },
                            onOpenPast = { push(AppKey.SessionDetail(it)) }, onHistory = { push(AppKey.History) },
                            onOpenReliability = { push(AppKey.Reliability) }, onOpenEquipment = { push(AppKey.Equipment) },
                            onSetGoals = { push(AppKey.Preferences) },
                            onOpenWeek = { d -> weekFocus = d; tab = Tab.PLAN },
                            onSignIn = { openSignIn() }, onOpenChallenges = { push(AppKey.Challenges) },
                            syncing = syncing, moved = moved, onSetUpAccount = appVm::openMove, signedOut = signedOut,
                            onInvite = { invite(it) }, onOpenVisit = { push(AppKey.Visit(it)) }, startVisit = startVisit, onStartUsed = { startVisit = null },
                        )
                        Tab.GOALS -> dev.fitnessapp.app.ui.week.GoalsRoute(c, m, onSetGoals = { push(AppKey.Preferences) })
                        Tab.PLAN -> dev.fitnessapp.app.ui.week.PlanRoute(
                            c, m, onOpenCalendars = { push(AppKey.Calendars) },
                            onOpenToday = { tab = Tab.TODAY }, focus = weekFocus, onFocusUsed = { weekFocus = null },
                            onInvite = { invite(it) }, onOpenVisit = { push(AppKey.Visit(it)) },
                        )
                        Tab.EXERCISES -> ExercisesRoute(c, m, onOpen = { push(AppKey.ExerciseDetail(it, "list")) }, onCreate = { push(AppKey.CustomExercise(it)) })
                        Tab.SETTINGS -> YouRoute(
                            c, appVm, m, onDataSync = { push(AppKey.DataSync) }, onEquipment = { push(AppKey.Equipment) },
                            onReliability = { push(AppKey.Reliability) }, onHistory = { push(AppKey.History) }, onCalendars = { push(AppKey.Calendars) },
                            onPreferences = { push(AppKey.Preferences) }, onPrompts = { push(AppKey.Prompts) }, onProgress = { push(AppKey.Progress) },
                            onChallenges = { push(AppKey.Challenges) }, onSetUpAccount = appVm::openMove, onSignIn = { openSignIn() },
                            onFriends = { push(AppKey.Friends) },
                        )
                    }
                }
            }
            entry<AppKey.LiveSession> { k ->
                LiveSessionRoute(
                    c, k.sessionId,
                    onMinimise = { via ->
                        pop()
                        scope.launch { c.sessionEvent(k.sessionId, "session_minimised", mapOf("via" to via)) }
                    },
                    onFinished = { id ->
                        pop()
                        push(AppKey.Summary(id))
                    },
                    onAbandoned = { pop() },
                )
            }
            entry<AppKey.Summary> { k -> SummaryRoute(c, k.sessionId, onDone = { pop() }) }
            entry<AppKey.DataSync> {
                DataSyncRoute(
                    c, onBack = { pop() }, onSignIn = { openSignIn() }, syncing = syncing, moved = moved, onSetUpAccount = appVm::openMove,
                    movable = mode == AccountMode.LOCAL || moved, signedOut = signedOut,
                )
            }
            // D94: sign in again after the session expired; D155: sign in after a sign-out, where another account first
            // gets the erase warning.
            entry<AppKey.SignIn> {
                val s by appVm.state.collectAsState()
                // Leaving the form mid-code (back) drops the half-finished aal1 session (D116), and with the erase warning
                // open the other account's session (D155).
                // A configuration change (rotation, dark mode, font scale) recreates the activity and disposes this too: the
                // form is not left then, so neither the code step nor the warning is cancelled.
                val activity = LocalContext.current.findActivity()
                DisposableEffect(Unit) {
                    onDispose {
                        if (activity?.isChangingConfigurations == true) return@onDispose
                        if (appVm.state.value.mfaPending) appVm.cancelMfa()
                        if (appVm.state.value.switchPrompt != null) appVm.cancelSwitch()
                    }
                }
                SignInScreen(
                    s.busy, s.error, { email, password, token -> appVm.reauth(email, password, token) { pop() } },
                    appVm::captchaFailed,
                    initialEmail = c.account.email() ?: "",
                    subtitle = if (s.signedOut) SIGNED_OUT_SIGN_IN else "Your sign-in expired. Sign in again to upload your data.",
                    mfaPending = s.mfaPending, onMfaCode = appVm::verifyMfa, onMfaCancel = appVm::cancelMfa, onBack = { pop() },
                    reset = appVm.passwordReset,
                    // D159: before a sign-out only the phone's own account may sign in again, so only it can be reset.
                    resetEmail = if (s.signedOut) null else c.account.email(),
                )
                s.switchPrompt?.let { p ->
                    EraseWarningDialog(
                        eraseWarning(p.owner, p.newAccount, p.unuploaded), "Erase and sign in",
                        onConfirm = appVm::confirmSwitch, onDismiss = appVm::cancelSwitch,
                    )
                }
            }
            entry<AppKey.Equipment> { EquipmentRoute(c, onBack = { pop() }) }
            entry<AppKey.Reliability> { ReliabilityRoute(c, onBack = { pop() }) }
            entry<AppKey.Calendars> { dev.fitnessapp.app.ui.calendar.CalendarsRoute(c, onBack = { pop() }) }
            entry<AppKey.Preferences> { dev.fitnessapp.app.ui.you.PreferencesRoute(c, onBack = { pop() }) }
            entry<AppKey.Prompts> { dev.fitnessapp.app.ui.you.PromptsRoute(c, onBack = { pop() }) }
            entry<AppKey.Progress> { dev.fitnessapp.app.ui.you.ProgressRoute(c, onBack = { pop() }) }
            entry<AppKey.History> { HistoryRoute(c, onBack = { pop() }, onOpen = { push(AppKey.SessionDetail(it)) }) }
            entry<AppKey.Friends> {
                FriendsRoute(
                    c, access, onBack = { pop() }, onAdd = { push(AppKey.AddFriend) }, onSetUpAccount = appVm::openMove, onSignIn = { openSignIn() },
                    onInvite = { invite(null) }, onOpenVisit = { push(AppKey.Visit(it)) },
                )
            }
            entry<AppKey.AddFriend> { AddFriendRoute(c, onClose = { pop() }) }
            entry<AppKey.Visit> { k ->
                VisitRoute(
                    c, k.visitId, k.date?.let(java.time.LocalDate::parse), access, onClose = { pop() }, onAddFriend = { push(AppKey.AddFriend) },
                    onSetUpAccount = appVm::openMove, onSignIn = { openSignIn() },
                    onStart = { id ->
                        while (backStack.size > 1) pop()
                        tab = Tab.TODAY
                        startVisit = id
                    },
                    onOpenSession = { openSession(it, "visit") },
                )
            }
            entry<AppKey.SessionDetail> { k ->
                SessionDetailRoute(
                    c, k.sessionId, onBack = { pop() },
                    onOpenExercise = { push(AppKey.ExerciseDetail(it, "history")) },
                    onReopened = { id ->
                        pop()
                        SessionService.start(c.appContext)
                        push(AppKey.LiveSession(id))
                    },
                )
            }
            entry<AppKey.CustomExercise> { k ->
                dev.fitnessapp.app.ui.exercises.CustomExerciseRoute(c, k.name, onBack = { pop() }, onSaved = { id -> pop(); push(AppKey.ExerciseDetail(id, "list")) })
            }
            entry<AppKey.ExerciseDetail> { k -> ExerciseDetailRoute(c, k.exerciseId, k.from, onBack = { pop() }, onOpen = { push(AppKey.ExerciseDetail(it, "alternatives")) }) }
            entry<AppKey.Challenges> {
                ChallengesRoute(c, Modifier, onOpen = { push(AppKey.ChallengeDashboard(it)) }, onSetup = { push(AppKey.ChallengeSetup(it)) }, onBack = { pop() })
            }
            entry<AppKey.ChallengeDashboard> { k -> ChallengeDashboardRoute(c, k.enrollmentId, onBack = { pop() }, onTestDay = { push(AppKey.TestDay(k.enrollmentId, null)) }) }
            entry<AppKey.TestDay> { k ->
                TestDayRoute(
                    c, k.enrollmentId, k.sessionId,
                    onStarted = { id ->
                        pop()
                        push(AppKey.TestDay(k.enrollmentId, id))
                    },
                    onMinimise = { pop() }, onDone = { pop() },
                )
            }
            entry<AppKey.ChallengeSetup> { k ->
                ChallengeSetupRoute(c, k.definitionId, onBack = { pop() }, onStarted = { id ->
                    pop()
                    push(AppKey.ChallengeDashboard(id))
                })
            }
        },
    )
    // D98 (3): the update prompt, on the main tabs only (never over a session, test day, summary or the move flow).
    if (top == AppKey.Main && !overlay) dev.fitnessapp.app.update.UpdatePrompt(c.updates)
}

/** UX 20.2 `session_restored`: the app came back with a session in progress. */
private suspend fun restored(c: AppContainer, sessionId: String) {
    val rest = c.db.restTimers().latest(sessionId)?.state?.takeIf { it == "running" || it == "overtime" } ?: "none"
    val last = c.db.events().lastActivity(sessionId, emptyList())
    c.sessionEvent(sessionId, "session_restored", mapOf("rest_state" to rest, "ms_since_last_event" to (last?.let { AppClock.nowMs() - it } ?: 0L)))
}

/** The UX screen id of the visible destination (UX 3.1), the `screen` envelope column of `screen_viewed`. */
private fun screenName(k: AppKey?, tab: Tab): String = when (k) {
    AppKey.Main, null -> when (tab) {
        Tab.TODAY -> "today"
        Tab.GOALS -> "goals"
        Tab.PLAN -> "plan"
        Tab.EXERCISES -> "exercises"
        Tab.SETTINGS -> "settings"
    }
    AppKey.Challenges -> "challenges"
    is AppKey.LiveSession -> "session.live"
    is AppKey.Summary -> "session.summary"
    AppKey.DataSync -> "you.data"
    AppKey.Equipment -> "you.equipment"
    AppKey.Reliability -> "you.rest"
    AppKey.Calendars -> "you.calendars"
    AppKey.Preferences -> "you.preferences"
    AppKey.Prompts -> "you.prompts"
    AppKey.Progress -> "you.progress"
    AppKey.History -> "you.history"
    AppKey.Friends -> "you.friends"
    AppKey.AddFriend -> "you.friends.add"
    is AppKey.Visit -> "together.invite"
    is AppKey.SessionDetail -> "you.session_detail"
    is AppKey.ExerciseDetail -> "exercises.detail"
    is AppKey.CustomExercise -> "exercises.custom"
    is AppKey.ChallengeDashboard -> "challenges.dashboard"
    is AppKey.ChallengeSetup -> "challenge.setup"
    is AppKey.TestDay -> "test.wizard"
    AppKey.SignIn -> "onboarding.signin"
}

/** The screen of an open session: the test-day wizard for a `kind = test` challenge session (UX 14.9), else the live session. */
private fun sessionKey(s: dev.fitnessapp.data.db.entity.WorkoutSessionEntity): AppKey {
    val enrollment = s.enrollment_id
    return if (s.kind == "test" && enrollment != null) AppKey.TestDay(enrollment, s.id) else AppKey.LiveSession(s.id)
}

private const val SCREEN_VIEW_MIN_GAP_MS = 1_000L

/** The floating navigation tile's destinations, in [Tab] order (UX 3.1, 4.3). */
private val NAV_ITEMS = listOf(
    NavItem("Today", Icons.Rounded.FitnessCenter),
    NavItem("Goals", Icons.Rounded.TrackChanges),
    NavItem("Plan", Icons.Rounded.CalendarMonth),
    NavItem("Exercises", Icons.AutoMirrored.Rounded.FormatListBulleted),
    NavItem("Settings", Icons.Rounded.Settings),
)

private val BackStackSaver = listSaver<SnapshotStateList<AppKey>, String>(
    save = { stack -> stack.map(AppKey::encode) },
    restore = { saved -> mutableStateListOf<AppKey>().apply { addAll(saved.mapNotNull(AppKey::decode).ifEmpty { listOf(AppKey.Main) }) } },
)

/** The activity behind a Compose context (wrapped by themes and the like). */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
