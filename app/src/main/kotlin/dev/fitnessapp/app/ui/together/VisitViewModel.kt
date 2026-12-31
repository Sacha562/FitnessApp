package dev.fitnessapp.app.ui.together

import android.util.Log
import androidx.compose.runtime.saveable.listSaver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.planning.PlanItContent
import dev.fitnessapp.app.planning.PlanningFacts
import dev.fitnessapp.app.planning.WeekPlans
import dev.fitnessapp.app.together.PlanView
import dev.fitnessapp.app.together.VisitDay
import dev.fitnessapp.app.together.VisitDays
import dev.fitnessapp.app.together.VisitSides
import dev.fitnessapp.app.together.VisitSync
import dev.fitnessapp.app.together.challenge
import dev.fitnessapp.app.together.ownSession
import dev.fitnessapp.app.uidet.OwnSession
import dev.fitnessapp.app.uidet.PlanUi
import dev.fitnessapp.app.uidet.SessionMove
import dev.fitnessapp.app.uidet.SessionNames
import dev.fitnessapp.app.uidet.UiTrim
import dev.fitnessapp.app.uidet.UiVisit
import dev.fitnessapp.app.uidet.VisitAct
import dev.fitnessapp.app.uidet.VisitChoices
import dev.fitnessapp.app.uidet.VisitDraft
import dev.fitnessapp.app.uidet.VisitFacts
import dev.fitnessapp.app.uidet.VisitPage
import dev.fitnessapp.app.uidet.VisitPart
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.data.db.local.FriendEntity
import dev.fitnessapp.data.together.OwnPart
import dev.fitnessapp.data.together.StepKind
import dev.fitnessapp.data.together.TogetherException
import dev.fitnessapp.data.together.TogetherFailure
import dev.fitnessapp.data.together.Visit
import dev.fitnessapp.data.together.VisitState
import dev.fitnessapp.data.together.VisitStep
import dev.fitnessapp.data.together.VisitTime
import dev.fitnessapp.data.together.Who
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** The page of one visit: what it says, the choices of the word the user tapped, and what went wrong last. */
data class VisitUi(
    val page: VisitPage = VisitPage(),
    val friend: String = "",
    val open: VisitChoices? = null,
    val busy: Boolean = false,
    val message: String? = null,
    /** The session that is running, for "Open your session". */
    val running: String? = null,
)

/**
 * What the user has chosen on the page of a visit and not sent yet. It outlives the app being closed by Android (UX 3.4), and holds
 * for as long as the visit's terms are what they were ([about]).
 */
data class VisitKept(val about: String, val friendId: String?, val draft: VisitDraft, val timeChosen: Boolean, val editing: Boolean) {
    companion object {
        /** In plain values, which another version of the app can read as well. */
        val Saver = listSaver<VisitKept?, Any?>(
            save = { k -> k?.run { listOf(about, friendId, draft.day.toString(), draft.start.toString(), draft.wanted, ArrayList(draft.wish), draft.other, timeChosen, editing) }.orEmpty() },
            restore = { v ->
                val wish = (v[5] as List<*>).map { it as String }.toSet()
                VisitKept(v[0] as String, v[1] as String?, VisitDraft(LocalDate.parse(v[2] as String), LocalTime.parse(v[3] as String), v[4] as Int, wish, v[6] as Boolean), v[7] as Boolean, v[8] as Boolean)
            },
        )
    }
}

/**
 * One gym visit with a friend, from the invite until it is over (UX 28.3, 28.4). [id] is the one of a visit that exists ([existing]),
 * or the one that a new invite will get, which starts on [firstDay] when that day can be chosen. The id of a new invite is made
 * before it is sent: when the server got the invite but its answer was lost, the page finds the visit by it. [restored] is what the
 * page had [kept] before. [UiVisit] decides what the page says; here are the choices and the steps.
 */
class VisitViewModel(private val c: AppContainer, val id: String, private val existing: Boolean, private val firstDay: LocalDate?, private val restored: VisitKept? = null) : ViewModel() {
    private data class State(
        val now: Instant,
        /** What the page last knew of the visit's terms; null until it has looked. */
        val about: String? = null,
        val gone: Boolean = false,
        val friendId: String? = null,
        val draft: VisitDraft? = null,
        /** The user chose the start time, so that another day keeps it. */
        val timeChosen: Boolean = false,
        val editing: Boolean = false,
        val days: List<VisitDay>? = null,
        val needs: Map<LocalDate, Int> = emptyMap(),
        val move: SessionMove = SessionMove.Unknown,
        /** The challenge could not be read. */
        val unread: Boolean = false,
        val open: VisitPart? = null,
        val otherTime: Boolean = false,
        val busy: Boolean = false,
        val message: String? = null,
        val canKeep: Boolean = false,
        val kept: Boolean = false,
        val mine: OwnSession = OwnSession.NONE,
        val running: String? = null,
    )

    /** The user's own session of the visit and the joint plan, in words. */
    private data class Shown(val title: String, val plan: PlanUi)

    private val state = MutableStateFlow(State(c.clock.now(), friendId = restored?.friendId, draft = restored?.draft, timeChosen = restored?.timeChosen == true, editing = restored?.editing == true))
    private val visit = c.visits.observe().map { all -> all.firstOrNull { it.id == id } }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val friends = c.friends.observe().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private var moving: Job? = null

    /** The step that got no answer: sent again with the same id it cannot count twice. */
    private var unanswered: VisitStep? = null

    /** Made off the main thread. Why something was left out takes longer to find, so that comes second. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val plan: StateFlow<Shown?> = combine(visit, friends) { v, people -> v to (person(state.value, v, people)?.name ?: UNKNOWN) }
        .distinctUntilChanged { (a, x), (b, y) -> x == y && planKey(a) == planKey(b) }
        .transformLatest { (v, friend) ->
            val planned = v?.let { c.visitSync.planned(it, friend) }
            val plan = v?.let { PlanView.of(c, it, friend) }
            if (v == null || plan == null) return@transformLatest emit(null)
            val title = SessionNames.ofVisit(planned!!)
            emit(Shown(title, plan))
            val leftOut = planned.lane?.leftOut.orEmpty()
            if (leftOut.isNotEmpty()) emit(Shown(title, PlanView.of(c, v, friend, reading(emptyMap()) { VisitSides.closed(c, planned, leftOut) }) ?: plan))
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val ui: StateFlow<VisitUi> = combine(state, visit, friends, c.visitSync.status, plan, ::show).stateIn(viewModelScope, SharingStarted.Eagerly, VisitUi())
    val kept: Flow<VisitKept> = state.mapNotNull { s -> if (s.about == null || s.draft == null) null else VisitKept(s.about, s.friendId, s.draft, s.timeChosen, s.editing) }.distinctUntilChanged()

    init {
        viewModelScope.launch {
            // The terms or the user's own week have changed, or the phone has read them for the first time.
            combine(
                c.visits.observe().map { all -> all.firstOrNull { it.id == id } }.distinctUntilChanged { a, b -> terms(a) == terms(b) },
                c.calendar.snapshot.map { it.refreshedAt to it.visits }.distinctUntilChanged(),
            ) { v, _ -> v }.collectLatest(::load)
        }
        viewModelScope.launch {
            combine(visit.map { it?.own?.session }.distinctUntilChanged(), c.sessionRepository.observeActive().map { it?.id }.distinctUntilChanged()) { _, active -> active }.collectLatest { active ->
                val mine = visit.value?.let { c.ownSession(it, active) } ?: OwnSession.NONE
                state.update { it.copy(mine = mine, running = active) }
            }
        }
    }

    /** All that the joint plan in words depends on. */
    private fun planKey(v: Visit?): List<Any?> = listOf(v?.checked?.from, v?.checked?.version, v?.time, v?.challenge)

    private fun terms(v: Visit?): String = if (v == null) "" else listOf(v.terms, v.state, v.agreedTerms, v.asked, v.askedBy, v.startedMs, v.closedBy).toString()

    private fun show(s: State, v: Visit?, people: List<FriendEntity>?, sync: VisitSync.Status, plan: Shown?): VisitUi {
        val person = person(s, v, people)
        // Until the phone's own copy is read, or the server's when it has none, nobody knows whether there is a friend or a visit.
        if (people == null || s.about == null || (existing && v == null && !s.gone)) return VisitUi()
        val name = person?.name ?: if (v != null) UNKNOWN else null
        val f = facts(s, v, name, sync, plan.takeIf { v != null })
        return VisitUi(
            UiVisit.page(f), name.orEmpty(), s.open?.let { p -> UiVisit.choices(f, p, people.map { it.friend_id to it.name }, person?.friend_id, s.otherTime) }, s.busy, s.message, s.running,
        )
    }

    /** The friend of the visit; for a new invite the one of the last visit, else the first. */
    private fun person(s: State, v: Visit?, people: List<FriendEntity>?): FriendEntity? {
        fun by(friendId: String?) = people?.firstOrNull { it.friend_id == friendId }
        return if (v != null) by(v.friendId) else by(s.friendId) ?: by(c.settings.lastVisitFriend) ?: people?.firstOrNull()
    }

    private fun facts(s: State, v: Visit?, friend: String?, sync: VisitSync.Status, plan: Shown?) = VisitFacts(
        s.now, ZONE, friend, v, s.gone, s.draft, s.editing, s.days, s.needs, s.move, sync.working, sync.offline, plan?.title.orEmpty(), plan?.plan, s.mine, s.canKeep, s.kept, s.unread,
    )

    // ------------------------------------------------------------------------------------------ what the page is about

    private suspend fun load(v: Visit?) {
        val now = c.clock.now()
        // An invite that is gone, or a visit in the past, needs no days.
        val over = v != null && (v.stateAt(now.toEpochMilli()) == VisitState.CLOSED || v.state == VisitState.DONE)
        val ahead = if (over) null else withContext(Dispatchers.Default) { VisitDays.ahead(c, id) }
        val days = ahead?.days
        val needs = ahead?.needs.orEmpty()
        val length = c.profiles.get()?.default_session_min ?: DEFAULT_MIN
        val keep = v != null && over && canKeep(v, now)
        state.update { s ->
            val next = s.copy(now = now, about = terms(v), gone = s.gone && v == null, days = days, needs = needs, unread = ahead?.unread == true, canKeep = keep)
            if ((s.about ?: restored?.about) == next.about && s.draft != null) {
                // Still the same terms: what the user chose stays, fitted to the week as it is now.
                next.copy(draft = UiVisit.fit(s.draft, days?.firstOrNull { it.date == s.draft.day }, needs))
            } else {
                val draft = if (days == null) null else if (v != null) UiVisit.of(v, days, needs, now, ZONE) else UiVisit.fresh(days, firstDay, length, needs, now, ZONE)
                next.copy(draft = draft, timeChosen = false, editing = false, open = null, otherTime = false)
            }
        }
        move()
    }

    /** Reads the visits from the server when the page shows, and again and again while this one can still change. */
    suspend fun watch() {
        var first = true
        while (true) {
            val v = visit.value
            if (first || (existing && v == null) || v?.state == VisitState.OPEN || v?.state == VisitState.AGREED) try {
                if (first) c.visitSync.refresh() else c.visitSync.poll()
                val gone = existing && c.visits.all().none { it.id == id }
                state.update { it.copy(gone = it.gone || gone) }
            } catch (e: TogetherException) {
                // The phone's own copy is good enough; the page says so only while it waits for something.
            }
            first = false
            delay(c.platformConfig.togetherVisitPollS * 1000L)
            state.update { it.copy(now = c.clock.now()) }
        }
    }

    // ------------------------------------------------------------------------------------------ the sentence

    /** The user taps a word: its choices open or close. The words about the challenge session have only two, so they switch. */
    fun tap(part: VisitPart) {
        if (state.value.busy) return
        if (part == VisitPart.CHALLENGE) change { it.copy(other = !it.other) }
        state.update { it.copy(open = part.takeIf { p -> p != it.open && p != VisitPart.CHALLENGE }, otherTime = false, message = null) }
    }

    /** The user picks the chip [key] of [part]; "Add a friend" is not a choice and belongs to the page. */
    fun pick(part: VisitPart, key: String) {
        val s = state.value
        when (part) {
            VisitPart.FRIEND -> state.update { it.copy(friendId = key, open = null, message = null) }
            VisitPart.DAY -> {
                val day = s.days?.firstOrNull { it.date.toString() == key } ?: return
                change(close = true) { UiVisit.onDay(it, day, s.timeChosen, s.needs, c.clock.now(), ZONE) }
            }
            VisitPart.TIME -> if (key == UiVisit.OTHER) state.update { it.copy(otherTime = !it.otherTime) } else {
                state.update { it.copy(timeChosen = true, otherTime = false) }
                change(close = true) { it.copy(start = LocalTime.parse(key)) }
            }
            VisitPart.LENGTH -> change(close = true) { it.copy(wanted = key.toInt()) }
            VisitPart.WISH -> change { it.copy(wish = if (key in it.wish) it.wish - key else it.wish + key) }
            VisitPart.CHALLENGE -> {}
        }
    }

    /** The stepper of "Other time": a quarter of an hour, within the day. */
    fun stepTime(quarters: Int) {
        state.update { it.copy(timeChosen = true) }
        change { d ->
            val minute = d.start.hour * 60 + d.start.minute + quarters * QUARTER
            if (minute in 0 until 24 * 60) d.copy(start = LocalTime.of(minute / 60, minute % 60)) else d
        }
    }

    private fun change(close: Boolean = false, block: (VisitDraft) -> VisitDraft) {
        state.update { s ->
            val draft = s.draft?.let(block)
            s.copy(draft = draft?.let { d -> UiVisit.fit(d, s.days?.firstOrNull { it.date == d.day }, s.needs) }, open = s.open.takeIf { !close }, message = null)
        }
        move()
    }

    /** Finds out where the challenge session goes that makes room for another one. */
    private fun move() {
        moving?.cancel()
        val s = state.value
        val v = visit.value
        val (time, slot) = when {
            s.draft != null && (v == null || s.editing || v.asking(s.now.toEpochMilli()) != null) -> s.draft.takeIf { it.other }?.let { d -> UiVisit.time(d, ZONE) to s.days?.firstOrNull { it.date == d.day }?.slot }
            // Also while it stays, so that the page knows it when the user chooses otherwise.
            v != null && v.stands -> v.challenge?.let { v.time to it.slot }
            else -> null
        } ?: return
        if (slot == null) return
        state.update { it.copy(move = SessionMove.Unknown) }
        moving = viewModelScope.launch {
            val to = reading(SessionMove.Unknown) { VisitDays.movesTo(c, id, time, slot)?.let { SessionMove.To(it.date) } ?: SessionMove.LeftOut }
            state.update { it.copy(move = to) }
        }
    }

    /** What [block] finds in the user's own week, or [otherwise] when it cannot be read, which is no reason to stop planning a visit. */
    private suspend fun <T> reading(otherwise: T, block: suspend () -> T): T = withContext(Dispatchers.Default) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Visit", "the own week was not read", e)
            otherwise
        }
    }

    // ------------------------------------------------------------------------------------------ the buttons

    /** What a button does; [onClose] leaves the page. */
    fun act(act: VisitAct, onClose: () -> Unit) {
        val s = state.value
        val v = visit.value
        val draft = s.draft
        if (s.busy) return
        when (act) {
            VisitAct.ADD_FRIEND, VisitAct.START, VisitAct.RESUME -> {} // the page's
            // Without a question on the table a change starts from what was agreed, also when a proposal ran out while the page was open.
            VisitAct.EDIT -> state.update { it.copy(draft = if (v?.asking(it.now.toEpochMilli()) == null) table(it, v) else it.draft, editing = true, open = null, message = null) }
            VisitAct.PICK_DAY -> state.update { it.copy(open = VisitPart.DAY, message = null) }
            VisitAct.CLOSE -> onClose()
            VisitAct.ASK -> {
                val friend = person(s, null, friends.value) ?: return
                if (draft == null) return
                c.settings.lastVisitFriend = friend.friend_id
                step(VisitStep("", id, StepKind.INVITE, time = UiVisit.time(draft, ZONE), friendId = friend.friend_id)) { own(it, s, draft) }
            }
            VisitAct.SUGGEST -> if (v != null && draft != null) step(VisitStep("", id, StepKind.PROPOSE, v.terms + 1, UiVisit.time(draft, ZONE))) { own(it, s, draft) }
            VisitAct.YES -> if (v != null && draft != null) step(VisitStep("", id, StepKind.ACCEPT, v.terms)) { own(it, s, draft) }
            VisitAct.SAVE -> if (v != null && draft != null) busy {
                c.visitSync.choose(id) { own(it, s, draft) }
                state.update { it.copy(editing = false, open = null) }
            }
            VisitAct.KEEP -> if (v != null) step(VisitStep("", id, StepKind.KEEP, v.terms))
            VisitAct.DECLINE, VisitAct.CANCEL -> step(VisitStep("", id, StepKind.CLOSE))
            VisitAct.KEEP_TIME -> if (v != null) busy {
                val error = reading(NOT_ADDED) { keepTime(v) }
                state.update { it.copy(kept = error == null, message = error) }
            }
        }
    }

    /** The switch of an agreed visit (UX 28.6). It is the user's own choice, so nobody is asked; the plan is made again. */
    fun choose(other: Boolean) {
        val v = visit.value ?: return
        if (state.value.busy || v.challenge == null) return
        viewModelScope.launch { c.visitSync.choose(id) { UiVisit.own(it, v.time.date(ZONE), other) } }
    }

    /** Back inside the page: out of the choices, then out of a change. False when the page closes. */
    fun back(): Boolean {
        val s = state.value
        if (s.open == null && !s.editing) return false
        if (s.open != null) state.update { it.copy(open = null, otherTime = false, message = null) } else {
            // Leaving a change forgets it: the page is about the terms as they are.
            state.update { it.copy(draft = table(it, visit.value), timeChosen = false, editing = false, message = null) }
            move()
        }
        return true
    }

    /** The terms of [v] as they are, without what the user changed on the page. */
    private fun table(s: State, v: Visit?): VisitDraft? = if (v != null && s.days != null) UiVisit.of(v, s.days, s.needs, s.now, ZONE) else s.draft

    /** The user has seen how the visit ended, so Today says nothing about it any more. */
    fun seen() {
        val v = visit.value ?: return
        if (!v.own.seen && v.state == VisitState.CLOSED) viewModelScope.launch { c.visitSync.choose(id) { it.copy(seen = true) } }
    }

    private fun own(before: OwnPart, s: State, draft: VisitDraft) = UiVisit.own(before, draft, s.days?.firstOrNull { it.date == draft.day })

    private fun step(step: VisitStep, own: ((OwnPart) -> OwnPart)? = null) = busy {
        val again = unanswered?.takeIf { it.copy(id = "") == step }
        val sent = again ?: step.copy(id = c.ids.next())
        unanswered = sent
        try {
            c.visitSync.step(sent, own)
            unanswered = null
        } catch (e: TogetherException) {
            if (e.failure is TogetherFailure.Refused) unanswered = null
            throw e
        }
    }

    private fun busy(block: suspend () -> Unit) {
        state.update { it.copy(busy = true, open = null, message = null) }
        viewModelScope.launch {
            val message = try {
                block()
                null
            } catch (e: TogetherException) {
                VisitTexts.failure(e.failure, ui.value.friend)
            }
            state.update { it.copy(busy = false, message = message ?: it.message) }
        }
    }

    // ------------------------------------------------------------------------------------------ the time of a visit that is off

    /** The friend cannot come, and the user's own day and calendar have room for a session of their own. */
    private suspend fun canKeep(v: Visit, now: Instant): Boolean {
        val snap = c.calendar.snapshot.value
        if (v.closedBy != Who.FRIEND || v.own.event != null || !v.time.start.isAfter(now) || snap.writeOff != null || snap.target == null) return false
        return reading(false) { VisitDays.one(c, id, v.time.date(ZONE)).let { it.block == null && it.gymAt == null } }
    }

    /** Plans a session of the user's own at the time of [v]; gives what stopped it. */
    private suspend fun keepTime(v: Visit): String? {
        val week = WeekPlans.thisWeek(c)
        val date = v.time.date(ZONE)
        val run = if (Week.isoWeek(date) == week.plan.isoWeek) week else WeekPlans.nextWeek(c, week)
        val budget = v.time.minutes - PlanItContent.changeover(c)
        val type = PlanItContent.rank(c, run.plan, v.time.start, budget).firstOrNull { UiTrim.usable(it.second) }?.first ?: return "Nothing to plan for that day."
        val (marker, _) = PlanItContent.create(c, run.plan, type, v.time.start, budget)
        return if (marker == null) NOT_ADDED else null
    }

    private companion object {
        val ZONE = PlanningFacts.ZONE
        const val DEFAULT_MIN = 75
        const val QUARTER = 15
        const val UNKNOWN = "your friend"
        const val NOT_ADDED = "Could not add it to your calendar."
    }
}

/** What the server refused, in words (DATA_MODEL 9.10.2). */
object VisitTexts {
    fun failure(f: TogetherFailure, friend: String): String = when ((f as? TogetherFailure.Refused)?.code) {
        "visit_exists" -> "You two already have a visit or an invite on that day."
        "too_many_visits" -> "You have 20 visits and invites already, and that is the limit."
        "outside_two_weeks" -> "You can plan visits until the end of next week."
        "terms_changed" -> "$friend changed it in the meantime. Look again."
        "visit_closed", "no_visit" -> "This visit was cancelled in the meantime."
        "visit_started" -> "The visit has started, so it cannot change any more."
        "visit_passed" -> "That time has passed."
        "not_friends" -> "You and $friend are not friends in the app any more."
        else -> dev.fitnessapp.app.ui.friends.FriendTexts.failure(f)
    }
}
