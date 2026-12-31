package dev.fitnessapp.app.ui.today

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.planning.weekplan.PlanItem
import dev.fitnessapp.algo.planning.weekplan.WeeklyPlanner
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.format.Numbers
import dev.fitnessapp.app.planning.PlanItContent
import dev.fitnessapp.app.planning.PlanningFacts
import dev.fitnessapp.app.planning.PromptPlans
import dev.fitnessapp.app.planning.SessionBuild
import dev.fitnessapp.app.planning.TrainingWindows
import dev.fitnessapp.app.session.SessionService
import dev.fitnessapp.app.together.DayVisit
import dev.fitnessapp.app.together.VisitStart
import dev.fitnessapp.app.ui.common.FitTextField
import dev.fitnessapp.app.ui.common.showUndo
import dev.fitnessapp.app.ui.you.ProgressData
import dev.fitnessapp.app.ui.you.SIGNED_OUT_LINE
import dev.fitnessapp.app.ui.you.WindowsSheet
import dev.fitnessapp.app.uidet.HeroLine
import dev.fitnessapp.app.uidet.OwnFacts
import dev.fitnessapp.app.uidet.SessionFacts
import dev.fitnessapp.app.uidet.SessionNames
import dev.fitnessapp.app.uidet.StartAction
import dev.fitnessapp.app.uidet.TimeChip
import dev.fitnessapp.app.uidet.TodayInputs
import dev.fitnessapp.app.uidet.TodayKind
import dev.fitnessapp.app.uidet.UiProgress
import dev.fitnessapp.app.uidet.UiToday
import dev.fitnessapp.app.uidet.UiTrim
import dev.fitnessapp.app.uidet.UiVisit
import dev.fitnessapp.data.db.Scaled
import dev.fitnessapp.data.db.entity.SetLogEntity
import dev.fitnessapp.data.db.entity.WorkoutSessionEntity
import dev.fitnessapp.data.repo.ServerLimits
import dev.fitnessapp.data.repo.Setting
import dev.fitnessapp.data.sync.PendingStatus
import dev.fitnessapp.data.sync.SyncState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The bottom sheet open on Today. */
private enum class TodaySheet { NONE, CHANGE, CUSTOM, REPEAT, TIMES }

/**
 * Today (UX 9, D22, D166): gathers the planner's card, the challenge's day, the running or finished session, the visit with a
 * friend and the user's own choice, and lets [UiToday] turn them into the one card and its button ([TodayContent]).
 * [startVisit] is the visit whose page asked to start it: every session starts from here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayRoute(
    c: AppContainer, modifier: Modifier, onOpenSession: (id: String, resumed: Boolean) -> Unit, onOpenSync: () -> Unit, onOpenPast: (String) -> Unit = {},
    onHistory: () -> Unit = {}, onOpenTest: (enrollmentId: String) -> Unit = {},
    onOpenReliability: () -> Unit = {}, onOpenEquipment: () -> Unit = {}, onSetGoals: () -> Unit = {},
    onOpenWeek: (LocalDate) -> Unit = {}, onSignIn: () -> Unit = {}, onOpenChallenges: () -> Unit = {},
    syncing: Boolean = true, moved: Boolean = false, onSetUpAccount: () -> Unit = {}, signedOut: Boolean = false,
    onInvite: (LocalDate) -> Unit = {}, onOpenVisit: (String) -> Unit = {}, startVisit: String? = null, onStartUsed: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val zone = PlanningFacts.ZONE
    var now by remember { mutableStateOf(c.clock.now()) }
    val today = Week.localDate(now, zone)

    val active by remember { c.sessionRepository.observeActive() }.collectAsState(initial = null)
    val recentRows by remember { c.sessionRepository.observeRecent(RECENT) }.collectAsState(initial = null)
    val recent = recentRows.orEmpty()
    // A home exercise is a session of its own kind: it neither trains a day of the strip nor makes the gym day done.
    val gym = recent.filter { it.status == "finished" && it.habit_id == null }
    val finished = gym.firstOrNull { it.local_date == today.toString() }
    val latestBw by remember { c.bodyweight.observeLatest() }.collectAsState(initial = null)
    val goals by remember { c.goals.observe() }.collectAsState(initial = null)
    val profile by remember { c.profiles.observe() }.collectAsState(initial = null)
    val calendar by c.calendar.snapshot.collectAsState()
    val visits by remember { c.visits.observe() }.collectAsState(initial = null)
    val friends by remember { c.friends.observe() }.collectAsState(initial = null)
    val visitStatus by c.visitSync.status.collectAsState()

    val vm: TodayChallengeViewModel = viewModel(key = "today_challenge", factory = viewModelFactory { initializer { TodayChallengeViewModel(c) } })
    val challenge by vm.ui.collectAsState()
    val challengeRead by vm.loaded.collectAsState()
    val challengeFailed by vm.failed.collectAsState()
    val challengeBusy by vm.busy.collectAsState()
    val challengeNotice by vm.notice.collectAsState()
    val pendingHabit by vm.pendingQuick.collectAsState()
    val slotSheet by vm.sheet.collectAsState()

    // The user's own choice and its minutes hold for the day they were made on.
    var ownCode by rememberForDay<String>(today)
    var chipMin by rememberForDay<Int>(today)
    val own = OwnPick.decode(ownCode)
    var sheet by rememberSaveable { mutableStateOf(TodaySheet.NONE) }
    var mix by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var starting by remember { mutableStateOf(false) }
    var weighIn by remember { mutableStateOf(false) }
    // "Start with Sanne" long before the agreed time: asked first, because it fixes the plan of both.
    var early by remember { mutableStateOf(false) }
    // The readiness sheet of a general session (UX 16.3) with the start waiting behind it.
    var ready by remember { mutableStateOf<Pair<PreSheet, GeneralStart>?>(null) }

    // The planner and its card (M4.5, D70): rerun when sessions, the calendar, the goals, the day or the time chip change.
    var plan by remember { mutableStateOf<TodayPlan?>(null) }
    var planFailed by remember { mutableStateOf(false) }
    var planTick by remember { mutableIntStateOf(0) }
    var readAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(active?.id, recentRows?.map { it.id + it.status }, calendar.anchors, calendar.visits, goals, profile?.availability, chipMin, planTick, today) {
        // Planning a week can take long, so it waits for the first read of the inputs instead of running twice.
        if (recentRows == null || goals == null) return@LaunchedEffect
        val r = runCatching {
            withContext(Dispatchers.Default) {
                TodayPlans.load(
                    c, chipMin, activeSession = active != null, finishedToday = finished != null,
                    setupNeeded = goals?.isEmpty() == true && c.challenges.open().isEmpty(),
                )
            }
        }
        // A run cancelled because its inputs changed is not a planner failure: the next run replaces it.
        r.exceptionOrNull()?.let { if (it is CancellationException) throw it else android.util.Log.w("TodayPlan", "planner failed", it) }
        plan = r.getOrNull()
        planFailed = r.isFailure
        readAt = c.clock.now().toEpochMilli()
        plan?.let { p ->
            runCatching { TodayPlans.shown(c, p) }
            val next = withContext(Dispatchers.Default) { TodayPlans.next(c, p) }
            if (plan === p) plan = p.withNext(next)
        }
    }
    LaunchedEffect(active?.id, recent.map { it.id + it.status }, calendar.anchors, calendar.visits, planTick, today) { vm.refresh() }
    // Today's visits with friends, with their plans in words. While they are made again the card keeps what it has. It is about
    // the one that the user asked to start, or else about the first.
    var days by remember(today) { mutableStateOf<List<DayVisit>?>(null) }
    var wanted by rememberForDay<String>(today)
    val day = days?.let { all -> all.firstOrNull { it.visit.id == wanted } ?: all.firstOrNull() }
    LaunchedEffect(visits, friends, active?.id, recentRows?.map { it.id + it.status }, calendar.anchors, calendar.visits, planTick, today) {
        val all = visits ?: return@LaunchedEffect
        val names = friends?.associate { it.friend_id to it.name } ?: return@LaunchedEffect
        val r = withContext(Dispatchers.Default) { runCatching { DayVisit.all(c, all, names, today) } }
        r.exceptionOrNull()?.let { if (it is CancellationException) throw it else android.util.Log.w("Today", "the visits of today failed", it) }
        days = r.getOrDefault(emptyList())
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(day?.visit?.id) { if (day != null) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { c.visitSync.watch(MINUTE_MS) } }
    // The clock on the card (minutes of a running session, "still open") and a new day; back in the app after a while
    // everything is read again, so a build never starts from old readiness.
    LaunchedEffect(Unit) {
        while (true) {
            delay(MINUTE_MS - c.clock.now().toEpochMilli() % MINUTE_MS)
            now = c.clock.now()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        now = c.clock.now()
        if (readAt > 0 && now.toEpochMilli() - readAt > REREAD_MS) planTick++
    }
    LaunchedEffect(active?.id) { if (active != null) ownCode = null }

    // The sessions the card and the sheets show, built once per plan and choice. When the challenge's mode changes here,
    // everything built before it is dropped at once: its limits are other ones now, also when the new plan equals the old.
    var modeTick by remember { mutableIntStateOf(0) }
    val builds = remember(plan?.options, planFailed, modeTick) { TodayBuilds(c, plan?.options, plan?.week?.plan) }
    val chip = plan?.chip
    val fallbackMin = profile?.default_session_min ?: DEFAULT_MIN
    val minutes = chip?.minutes ?: chipMin ?: plan?.options?.budgetMin?.toInt() ?: fallbackMin
    val source = chip?.source ?: plan?.options?.budgetSource ?: "default"
    val primary = plan?.card?.primary?.sessionType?.let { OwnPick.Type(it) }
    val primaryBuilt = rememberBuild(builds, modeTick, primary, minutes, source)
    val ownBuilt = rememberBuild(builds, modeTick, own, minutes, source)
    val mixPick = mix.toSet().takeIf { it.isNotEmpty() && sheet == TodaySheet.CUSTOM }?.let { OwnPick.Mix(it) }
    val mixBuilt = rememberBuild(builds, modeTick, mixPick, minutes, source)

    val weeks = listOfNotNull(plan?.week?.plan, plan?.next)
    val trained = gym.filter { it.challenge_slot != null }.groupBy({ LocalDate.parse(it.local_date) }, { it.challenge_slot!! })
    val risk = UiToday.risk(challenge?.risk, weeks, trained, today, challenge?.testSlot)
    val names = remember { TodayPlans.groupLabels(c) }
    val inputs = TodayInputs(
        now = now, zone = zone, today = plan?.options, card = plan?.card, failed = planFailed, challengeRead = challengeRead && recentRows != null,
        challengeFailed = challengeFailed, setup = goals?.isEmpty() == true && challenge == null, live = liveFacts(c, active, now.toEpochMilli()), finished = finishedFacts(c, finished),
        slot = challenge?.slot, mode = challenge?.mode, built = primaryBuilt?.let(builds::facts),
        own = own?.let { p ->
            val families = when (p) {
                is OwnPick.Mix -> p.families
                is OwnPick.Type -> emptySet()
            }
            OwnFacts(ownTitle(p, plan), ownBuilt?.let(builds::facts), UiToday.pickWarning(risk, families))
        },
        trainedYesterday = gym.any { it.local_date == today.minusDays(1).toString() }, weeks = weeks, groupLabel = names, visits = calendar.visits,
        visit = day?.facts(now, visitStatus), visitRead = days != null,
    )
    val hero = UiToday.hero(inputs)
    val hard = if (hero.hard) UiToday.hardBanner(plan?.options) else null
    val chips = plan?.chips ?: UiTrim.chips(null, CHIPS, c.params.fork().int("today.max_budget_min"))

    fun log(action: String, rank: Int = 0) = scope.launch { runCatching { TodayPlans.action(c, action, rank) } }

    /**
     * Starts a general session (an empty one, a Repeat or a built one, D62) and records the readiness sheet. An elbow
     * answer that switches a protocol on or off stops the start (UX 9.8, C33): the card then shows the message and the
     * session that is left, built after the answer, and the user starts that one. The plan with a friend stays what it is, or
     * nothing starts.
     */
    fun launchGeneral(g: GeneralStart, s: PreSheet?, a: PreAnswers) {
        starting = true
        scope.launch {
            val elbow = a.elbow?.let { score -> PreSession.elbow(c, score, a.symptoms) }
            elbow?.notice?.let(vm::tell)
            if (elbow?.modeChanged == true) {
                modeTick++
                planTick++
                if (g.visit != null) c.visitSync.request(0)
                starting = false
                return@launch
            }
            val plan = g.visit?.takeIf { g.built == null }
            plan?.let { VisitStart.refusal(c, it) }?.let { refusal ->
                vm.tell("info" to refusal)
                starting = false
                return@launch
            }
            suspend fun general(): String = if (g.built != null) {
                val b = g.built
                c.sessionRepository.startBuilt(c.params, SessionBuild.items(c, b.result), SessionBuild.families(b.result, c, b.pick), b.budgetMin, b.budgetSource)
                    .also { (sid, blockId) ->
                        c.sessionPlans.record(sid, blockId, b.result, b.budgetMin)
                        // The live session reads this: the warning came with the choice, so it is not repeated per exercise (D166).
                        if (b.pick.isNotEmpty()) runCatching { TodayPlans.action(c, "start_custom", 0, sid) }
                    }.first
            } else {
                c.sessionRepository.start(c.params, repeatOf = g.repeatOf)
            }
            // To its end, also when the user leaves Today: a session never stands without the visit it belongs to.
            val id = withContext(NonCancellable) {
                if (plan != null) VisitStart.session(c, plan.visit) else general().also { sid -> g.visit?.let { c.visitSync.started(it.visit.id, sid) } }
            }
            SessionService.start(context) // user action while the activity is resumed (ANDROID.md 11.3)
            starting = false
            onOpenSession(id, false)
            s?.let { PreSession.record(c, id, it.takeIf { x -> x.plan.pre.isNotEmpty() }, it.plan, a, System.currentTimeMillis()) }
        }
    }

    /**
     * Start (UX 9.8): the prompt plan first; with nothing to ask the session starts at once. On a hard rest day the
     * choice is recorded before it, so the live session does not show the rule again (D103, D164).
     */
    fun begin(g: GeneralStart) {
        if (starting) return
        starting = true
        val anyway = hard != null
        scope.launch {
            if (anyway) runCatching { TodayPlans.action(c, "log_anyway", 0) }
            val s = runCatching {
                withContext(Dispatchers.Default) {
                    val fs = g.built?.let { PreSession.plannedFsOfBuilt(c, it.result) } ?: g.visit?.let { VisitStart.plannedFs(c, it.visit) }
                        ?: g.repeatOf?.let { PreSession.plannedFsOfSession(c, it) }.orEmpty()
                    PreSheet(PromptPlans.plan(c, home = false, plannedFs = fs, elbowRequired = false), false, System.currentTimeMillis())
                }
            }.getOrNull()
            starting = false
            if (s != null && s.plan.pre.isNotEmpty()) ready = s to g else launchGeneral(g, s, PreAnswers())
        }
    }

    /** The card's general session, from the newest plan's facts; the builder's cache returns the build the card shows. */
    fun startShown(visit: DayVisit? = null) {
        val pick = own ?: primary ?: return
        if (starting) return
        starting = true
        scope.launch {
            // Built again when the card still shows the build of the plan before this one; the same facts give the same build.
            val b = runCatching { builds.build(pick, minutes, source) }.getOrNull()
            starting = false
            if (b == null || b.result.exercises.isEmpty()) {
                // Not with a sheet open: it would cover the reason.
                snackbar.showSnackbar(UiTrim.emptyText(b?.result))
                return@launch
            }
            plan?.options?.let { o -> log("start", o.options.indexOfFirst { it.sessionType == (pick as? OwnPick.Type)?.code }.coerceAtLeast(0)) }
            begin(GeneralStart(built = b, visit = visit))
        }
    }

    fun startSlot(slot: String, visit: DayVisit? = null) = vm.start(slot, visit) { onOpenSession(it, false) }

    /** "Start with Sanne" (UX 28.5): a last look at what the friend's phone sent, then the start of what the card shows. */
    fun startDay() {
        val shown = day ?: return
        if (starting) return
        starting = true
        scope.launch {
            val now = runCatching { VisitStart.look(c, shown) }.getOrNull()
            starting = false
            val slot = now?.slot
            when {
                now == null -> snackbar.showSnackbar(VisitStart.CHANGED)
                slot != null -> startSlot(slot, now)
                now.planned -> begin(GeneralStart(visit = now))
                else -> startShown(now)
            }
        }
    }

    fun start() {
        when (hero.action) {
            StartAction.RESUME -> active?.let { SessionService.start(context); onOpenSession(it.id, true) }
            StartAction.GENERAL -> startShown()
            StartAction.SLOT -> challenge?.slotId?.let { startSlot(it) }
            StartAction.TEST -> challenge?.let { onOpenTest(it.enrollmentId) }
            StartAction.VISIT -> if (day?.early(c.clock.now(), c.platformConfig.togetherEarlyMin) == true) early = true else startDay()
            StartAction.SHEET -> sheet = TodaySheet.CHANGE
            StartAction.GOALS -> onSetGoals()
            StartAction.NONE -> Unit
        }
    }
    // Asked on the page of the visit: what the card is about, the user's own choice for today or another visit, makes way.
    LaunchedEffect(startVisit, hero.kind, hero.action, ownCode, wanted) {
        if (startVisit == null) return@LaunchedEffect
        if (ownCode != null || wanted != startVisit) {
            ownCode = null
            wanted = startVisit
        } else if (hero.kind != TodayKind.LOADING) {
            onStartUsed()
            if (hero.kind == TodayKind.VISIT && day?.visit?.id == startVisit) start()
        }
    }

    /** "Add to calendar" (UX 9.3, D82 (3)): today's recommended session into the calendar, with Undo. */
    fun planIt(p: TodayPlan, item: PlanItem) {
        sheet = TodaySheet.NONE
        scope.launch {
            val t0 = System.currentTimeMillis()
            val (marker, err) = PlanItContent.planIt(c, p.week.plan, item)
            runCatching { TodayPlans.action(c, "plan_it", 0) }
            planTick++
            if (marker == null) {
                snackbar.showSnackbar(if (err == "nothing_to_train") "Nothing to plan for today any more." else "Couldn't add to calendar.")
            } else if (snackbar.showUndo("Added to calendar", context) == SnackbarResult.ActionPerformed) {
                PlanItContent.undo(c, marker, t0)
                planTick++
            }
        }
    }

    val bwKg = latestBw?.value_num?.let { Scaled.toDouble(it, 3) }
    val bwDays = latestBw?.local_date?.let { ChronoUnit.DAYS.between(LocalDate.parse(it), today) }
    val bwStale = bwDays != null && bwDays > c.params.fork().int("bodyweight.stale_days")
    val timesSet = profile == null || TrainingWindows.isSet(profile?.availability)
    val instead = challenge?.nowName?.let(SessionNames::inline)
    val view = TodayView(
        date = today, hero = hero,
        strips = if (weeks.isEmpty()) listOf(UiToday.strip(Week.isoWeekStart(today), today, gym.map { LocalDate.parse(it.local_date) }.toSet()))
        else weeks.map { w -> UiToday.strip(w, today, gym.map { LocalDate.parse(it.local_date) }.toSet()) },
        safety = challenge?.safety,
        messages = listOfNotNull(
            challengeNotice?.let { (kind, text) -> MessageUi(text, kind == "stop" || kind == "warn", vm::dismissNotice) },
        ),
        // A visit of today that the card is not about has a line of its own, until its session runs.
        visits = days.orEmpty().filter { d -> hero.kind != TodayKind.LOADING && (hero.kind != TodayKind.VISIT || d !== day) && (active == null || active?.id != d.visit.own.session) }.map { d ->
            NoticeUi(UiVisit.aside(d.friend, d.visit.time.start, d.block, zone), Icons.Rounded.Group, "Open") { onOpenVisit(d.visit.id) }
        } + visits.orEmpty().mapNotNull { v ->
            val friend = friends?.firstOrNull { it.friend_id == v.friendId }?.name ?: return@mapNotNull null
            UiVisit.notice(v, friend, now, zone)?.let { (text, action) -> NoticeUi(text, Icons.Rounded.Group, action) { onOpenVisit(v.id) } }
        },
        notices = statusNotices(c, syncing, signedOut, onOpenSync, onOpenReliability, onOpenEquipment, onSignIn) + listOfNotNull(
            // D153: a moved account is not backed up until its data moves into an account on the new server.
            if (moved) NoticeUi(MOVED_BANNER, Icons.Rounded.CloudOff, "Set up", alert = true, onAction = onSetUpAccount) else null,
            challenge?.takeIf { it.paused }?.let { NoticeUi("${it.program} is paused", Icons.Rounded.Pause, "Open", onAction = onOpenChallenges) },
            if (goals?.isEmpty() == true && challenge != null) NoticeUi("No muscle goals yet", Icons.Rounded.TrackChanges, "Set", onAction = onSetGoals) else null,
            if (!timesSet && hero.kind != TodayKind.SETUP) NoticeUi("When do you usually train?", Icons.Rounded.Schedule, "Set") { sheet = TodaySheet.TIMES } else null,
        ),
        habits = challenge?.habits.orEmpty(), pendingHabit = pendingHabit, timesSet = timesSet,
        bodyweight = bwKg?.let { Numbers.kg(it) }, bodyweightAge = if (bwStale) "$bwDays days ago" else null,
        instead = instead, busy = starting || challengeBusy,
    )
    TodayContent(
        view,
        TodayActions(
            // Not `::start`: references to a local function are equal whatever they captured, so the button would keep an old one
            // and start the session from before an elbow answer.
            main = { start() }, change = { sheet = TodaySheet.CHANGE }, visit = { day?.let { onOpenVisit(it.visit.id) } },
            instead = { challenge?.nowSlot?.let { startSlot(it) } }, summary = { finished?.let { onOpenPast(it.id) } },
            retry = { planTick++ }, openDay = onOpenWeek, setTimes = { sheet = TodaySheet.TIMES }, weighIn = { weighIn = true }, history = onHistory,
            habitDone = { id, on -> if (on) vm.quickDone(id) else if (pendingHabit == id) vm.undoQuick() },
            habitStart = { id -> vm.startHabit(id) { onOpenSession(it, false) } },
        ),
        modifier, snackbar = { SnackbarHost(snackbar, Modifier.padding(horizontal = 12.dp)) },
    )

    if (sheet == TodaySheet.CHANGE || sheet == TodaySheet.CUSTOM) ModalBottomSheet(
        onDismissRequest = { sheet = TodaySheet.NONE }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        val pickChip: (TimeChip) -> Unit = { ch -> chipMin = ch.minutes; log("budget", ch.minutes) }
        val shownChip = chips.firstOrNull { it.minutes == minutes }
        if (sheet == TodaySheet.CUSTOM) {
            CustomContent(
                CustomUi(
                    hard, mix.toSet(), SessionNames.PARTS.mapNotNull { f -> UiToday.pickWarning(risk, f)?.let { f to it } }.toMap(), chips, shownChip,
                    built = mixBuilt?.let(builds::facts), building = mixPick != null && mixBuilt == null, empty = mixBuilt?.let { UiTrim.emptyText(it.result) },
                ),
                CustomActions(
                    back = { sheet = TodaySheet.CHANGE }, toggle = { f -> mix = if (f in mix) mix - f else mix + f }, chip = pickChip,
                    use = { ownCode = mixPick?.encode(); sheet = TodaySheet.NONE },
                ),
            )
        } else {
            val suggestions = UiToday.suggestions(inputs)
            val base = UiToday.hero(inputs.copy(own = null))
            val rest = base.kind == TodayKind.REST || base.kind == TodayKind.PLANNED_REST
            val chosen = if (own == null) suggestions.firstOrNull().takeIf { base.canChange } else suggestions.firstOrNull { it.type != null && it.type == (own as? OwnPick.Type)?.code }
            val item = plan?.let { p -> todayItem(p, now)?.takeIf { calendar.status == "ok" && calendar.writeOff == null && calendar.target != null } }
            ChangeContent(
                ChangeUi(
                    hard = hard, suggestions = suggestions, selected = chosen?.key,
                    own = if (own != null && chosen == null) hero.title + (hero.facts?.let { " · $it" } ?: "") else null,
                    notToday = plan?.options?.let { UiToday.notToday(it.excluded, NOT_TODAY_MAX, now, zone) },
                    // A challenge session takes the time its program sets; the time counts for the sessions the app builds.
                    chips = if (chosen != null && chosen.type == null) emptyList() else chips, chip = shownChip,
                    instead = instead.takeIf { !hero.hard && base.kind != TodayKind.VISIT }, friend = day?.friend.takeIf { base.kind == TodayKind.VISIT }, canPlan = own == null && base.kind == TodayKind.OPTION && item != null,
                    undo = if (own == null) null else if (rest) "Rest after all" else if (suggestions.isEmpty()) "Never mind" else null,
                ),
                ChangeActions(
                    pick = { s ->
                        val rank = suggestions.indexOf(s)
                        // The day's own card is not a choice: tapping it goes back to it.
                        ownCode = if (s.type == null || (rank == 0 && base.canChange)) null else OwnPick.Type(s.type).encode()
                        log("select_alt", rank)
                    },
                    custom = { mix = (own as? OwnPick.Mix)?.families?.toList().orEmpty(); sheet = TodaySheet.CUSTOM }, chip = pickChip,
                    instead = { sheet = TodaySheet.NONE; challenge?.nowSlot?.let { startSlot(it) } },
                    friend = { sheet = TodaySheet.NONE; day?.takeIf { base.kind == TodayKind.VISIT }?.let { onOpenVisit(it.visit.id) } ?: onInvite(today) },
                    empty = { sheet = TodaySheet.NONE; begin(GeneralStart()) }, repeat = { sheet = TodaySheet.REPEAT },
                    plan = { item?.let { i -> plan?.let { p -> planIt(p, i) } } },
                    undo = { ownCode = null; sheet = TodaySheet.NONE; if (rest) log("rest_today") }, done = { sheet = TodaySheet.NONE },
                ),
            )
        }
    }
    if (sheet == TodaySheet.REPEAT) RepeatSheet(c, onDismiss = { sheet = TodaySheet.NONE }) { sourceId ->
        sheet = TodaySheet.NONE
        begin(GeneralStart(repeatOf = sourceId))
    }
    if (sheet == TodaySheet.TIMES) WindowsSheet(profile?.availability, onDismiss = { sheet = TodaySheet.NONE }) { json ->
        sheet = TodaySheet.NONE
        scope.launch { c.profiles.set(Setting.AVAILABILITY, json) }
    }
    ready?.let { (s, g) ->
        ReadinessSheet(c, s, onDismiss = { ready = null }) { a ->
            ready = null
            launchGeneral(g, s, a)
        }
    }
    slotSheet?.let { s -> ReadinessSheet(c, s, onDismiss = vm::cancelSheet) { a -> vm.submitSheet(a) { onOpenSession(it, false) } } }
    if (early) day?.let { d ->
        AlertDialog(
            onDismissRequest = { early = false },
            title = { Text("Start now?") },
            text = { Text("You agreed on ${UiToday.time(d.visit.time.start, zone)}. When you start, the plan is fixed and ${d.friend} sees that you began.") },
            confirmButton = { TextButton(onClick = { early = false; startDay() }) { Text("Start now") } },
            dismissButton = { TextButton(onClick = { early = false }) { Text("Wait") } },
        )
    }
    if (weighIn) WeighInDialog(onDismiss = { weighIn = false }) { kg ->
        weighIn = false
        scope.launch { c.bodyweight.logWeighIn(kg) }
    }
}

/**
 * State that holds for [day] only. What Android saves outlives the app's process and comes back whatever the day is then,
 * so the value is saved with its day and one of another day counts as none. [T] must fit in a Bundle.
 */
@Composable
internal fun <T : java.io.Serializable> rememberForDay(day: LocalDate): MutableState<T?> {
    val saved = rememberSaveable { mutableStateOf<Pair<String, T>?>(null) }
    return remember(day, saved) {
        object : MutableState<T?> {
            override var value: T?
                get() = saved.value?.takeIf { it.first == day.toString() }?.second
                set(v) {
                    saved.value = v?.let { day.toString() to it }
                }

            override fun component1(): T? = value

            override fun component2(): (T?) -> Unit = { value = it }
        }
    }
}

/** A general session about to start: [built], the plan of the [visit] it belongs to, a Repeat of [repeatOf], or an empty one. */
private data class GeneralStart(val built: BuiltStart? = null, val repeatOf: String? = null, val visit: DayVisit? = null)

/**
 * [pick] built for [minutes], for showing; null while it is being built (or nothing is picked) and when it failed. A new
 * plan keeps the build before it on screen until its own is ready, so the card does not flicker; a new [modeTick] does not,
 * because the build before it may hold what the challenge forbids now.
 */
@Composable
private fun rememberBuild(builds: TodayBuilds, modeTick: Int, pick: OwnPick?, minutes: Int, source: String): BuiltStart? {
    var built by remember(modeTick) { mutableStateOf<Pair<String, BuiltStart>?>(null) }
    val key = pick?.let { it.encode() + "|" + minutes }
    LaunchedEffect(builds, key, source) {
        val b = pick?.let { p ->
            runCatching { builds.build(p, minutes, source) }.onFailure { if (it is CancellationException) throw it else android.util.Log.w("TodayBuild", "build failed", it) }.getOrNull()
        }
        built = if (b != null && key != null) key to b else null
    }
    return built?.takeIf { it.first == key }?.second
}

private fun ownTitle(p: OwnPick, plan: TodayPlan?): String = when (p) {
    is OwnPick.Mix -> SessionNames.mix(p.families)
    is OwnPick.Type -> plan?.options?.options?.firstOrNull { it.sessionType == p.code }?.label?.let(SessionNames::label) ?: SessionNames.type(p.code) ?: "Session"
}

/** The running session on the card: its name, minutes, sets and which exercises are done. */
@Composable
private fun liveFacts(c: AppContainer, s: WorkoutSessionEntity?, nowMs: Long): SessionFacts? {
    s ?: return null
    val exercises by remember(s.id) { c.sessionRepository.observeExercises(s.id) }.collectAsState(initial = emptyList())
    val sets by remember(s.id) { c.sessionRepository.observeSets(s.id) }.collectAsState(initial = emptyList())
    val rows = exercises.filter { it.status != "removed" && it.status != "skipped" }
    val lines = rows.map { e ->
        val count = doneSets(sets.filter { it.session_exercise_id == e.id })
        val closed = e.status == "done"
        // An exercise ended early leaves nothing to do; a challenge's warm-up item has no working sets of its own.
        val planned = if (closed && count > 0) count else maxOf(e.planned_sets ?: 0, count)
        val done = if (closed) planned else count
        Triple(HeroLine(c.catalog.byId(e.exercise_id)?.nameEn ?: "Exercise", closed || planned in 1..done), done, planned)
    }
    return SessionFacts(
        if (s.habit_id != null) lines.firstOrNull()?.first?.name ?: "Home exercise" else SessionNames.logged(s.challenge_slot, s.families),
        s.started_at?.let { ((nowMs - it) / MINUTE_MS).toInt() } ?: 0, lines.sumOf { it.second }, lines.sumOf { it.third }, exercises = lines.map { it.first },
    )
}

/** Today's finished session on the card; its new bests follow when they are known. */
@Composable
private fun finishedFacts(c: AppContainer, s: WorkoutSessionEntity?): SessionFacts? {
    s ?: return null
    val sets by remember(s.id) { c.sessionRepository.observeSets(s.id) }.collectAsState(initial = emptyList())
    var bests by remember(s.id) { mutableIntStateOf(0) }
    LaunchedEffect(s.id, sets.size) {
        bests = withContext(Dispatchers.Default) { runCatching { UiProgress.sessionBests(ProgressData.bests(c).mapValues { it.value.bests }, s.id, null).size }.getOrDefault(0) }
    }
    val minutes = if (s.started_at != null && s.finished_at != null) ((s.finished_at!! - s.started_at!!) / MINUTE_MS).toInt() else 0
    return SessionFacts(SessionNames.logged(s.challenge_slot, s.families), minutes, sets.groupBy { it.session_exercise_id }.values.sumOf(::doneSets), bests = bests)
}

/** Working sets of one exercise; an L+R pair counts as one (C7), and the attempts of a round as one set. */
private fun doneSets(sets: List<SetLogEntity>): Int =
    sets.filter { it.deleted_at == null && it.set_kind != "warmup" }.distinctBy { it.set_index to it.side }.sumOf { if (it.side == "both") 2 else 1 } / 2

/** Today's recommended general session in this week's plan, the item "Add to calendar" writes (D82 (3)). */
private fun todayItem(p: TodayPlan, now: Instant): PlanItem? =
    p.week.plan.days.firstOrNull { it.date == p.options.date }?.items?.firstOrNull { it.kind == WeeklyPlanner.KIND_RECOMMENDED && it.start.isAfter(now) }

/** Finished sessions read for the strip, the finished card and yesterday's session. */
private const val RECENT = 20

private const val MINUTE_MS = 60_000L

/** Back in the app after this long, the plan is worked out again. */
private const val REREAD_MS = 10 * MINUTE_MS

/** The profile's default session length before a profile exists (DATA_MODEL 9.3.1). */
private const val DEFAULT_MIN = 75

private val CHIPS = listOf(45, 60, 75)

private const val NOT_TODAY_MAX = 2

/** UX 9.2, D153: the Today banner of a moved account; it opens the move flow. */
internal const val MOVED_BANNER = "The app moved to a new server. Create a new account there to keep your backup."

/**
 * The status notices (ANDROID.md 7.9): each reliability problem, then one sync line. The sync lines (failed and
 * waiting uploads, "Sign in again", D94) show only while the phone [syncing] (D152, D153); a [signedOut] account
 * (D155) has the line "Signed out: not syncing" with "Sign in" instead.
 */
@Composable
private fun statusNotices(
    c: AppContainer, syncing: Boolean, signedOut: Boolean, onOpenSync: () -> Unit, onOpenReliability: () -> Unit, onOpenEquipment: () -> Unit, onSignIn: () -> Unit,
): List<NoticeUi> {
    val context = LocalContext.current
    val outbox by remember { c.sync.observeOutbox() }.collectAsState(initial = 0 to null)
    val dead by remember { c.sync.observeDeadLetters() }.collectAsState(initial = 0)
    val sync by c.sync.state.collectAsState()
    val pending = PendingStatus.of(sync, outbox.first, outbox.second, System.currentTimeMillis(), c.platformConfig.sync)
    val syncText = when {
        signedOut -> SIGNED_OUT_LINE
        !syncing -> null
        dead > 0 -> if (dead == 1) "1 change could not be uploaded" else "$dead changes could not be uploaded"
        sync is SyncState.NeedsSignIn -> "Sign in again to upload your data"
        sync is SyncState.NotAllowed -> "This account is not enabled for upload"
        sync is SyncState.SchemaNotExposed || sync is SyncState.Unreachable -> "Can't reach the server; changes are kept on this phone."
        sync is SyncState.SchemaDrift -> "Server update needed"
        sync is SyncState.ServerReadOnly -> "Server is full; changes are kept on this phone."
        else -> pendingLine(pending)
    }
    // An expired sign-in (D94) and a sign-out (D155) open the sign-in form; every other sync line opens Data and sync.
    val signIn = signedOut || (dead == 0 && sync is SyncState.NeedsSignIn)
    return listOfNotNull(
        if (!c.device.notificationsAllowed()) NoticeUi("Notifications are off: the rest alarm cannot show", Icons.Rounded.NotificationsOff, "Fix", true, onOpenReliability) else null,
        if (!c.device.canScheduleExactAlarms()) NoticeUi("Exact alarms are off: the rest alarm may be late", Icons.Rounded.NotificationsOff, "Fix", true, onOpenReliability) else null,
        if (context.getSharedPreferences("onboarding", Context.MODE_PRIVATE).getBoolean("equipment_later", false)) {
            NoticeUi("Equipment not confirmed yet", Icons.Rounded.FitnessCenter, "Check", onAction = onOpenEquipment)
        } else {
            null
        },
        syncText?.let { NoticeUi(it, Icons.Rounded.CloudOff, if (signIn) "Sign in" else "Details", true, if (signIn) onSignIn else onOpenSync) },
    )
}

/** UX 7.1 wording; null when nothing is worth showing. */
fun pendingLine(p: PendingStatus): String? = when (p) {
    PendingStatus.None -> null
    is PendingStatus.Offline -> "Offline. ${p.count} changes are saved on this phone and will upload automatically."
    is PendingStatus.Long -> "Upload is retrying. Oldest change waiting: ${p.oldestAgeH} h."
}

@Composable
fun WeighInDialog(onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var text by remember { mutableStateOf("") }
    val kg = text.replace(',', '.').toDoubleOrNull()?.takeIf { it in ServerLimits.BODYWEIGHT_KG }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log weight") },
        text = {
            FitTextField(
                value = text, onValueChange = { text = it }, label = "Bodyweight (kg)", singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        confirmButton = { TextButton(onClick = { kg?.let(onSave) }, enabled = kg != null) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
