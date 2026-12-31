package dev.fitnessapp.app.together

import android.util.Log
import dev.fitnessapp.algo.challenge.calendar.CalendarLink
import dev.fitnessapp.algo.challenge.calendar.WritePlanner
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.planning.together.Together
import dev.fitnessapp.algo.planning.together.TogetherLane
import dev.fitnessapp.algo.planning.together.TogetherPlan
import dev.fitnessapp.algo.planning.together.TogetherSide
import dev.fitnessapp.algo.planning.together.TogetherUse
import dev.fitnessapp.algo.planning.together.VisitInput
import dev.fitnessapp.algo.planning.weekplan.PlanIt
import dev.fitnessapp.algo.planning.weekplan.PlanItem
import dev.fitnessapp.algo.planning.weekplan.WeeklyPlanner
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.calendar.CalendarSync
import dev.fitnessapp.app.planning.PlanItContent
import dev.fitnessapp.app.planning.PlanningFacts
import dev.fitnessapp.app.uidet.OwnSession
import dev.fitnessapp.app.uidet.UiPlan
import dev.fitnessapp.data.together.GymState
import dev.fitnessapp.data.together.JointPlan
import dev.fitnessapp.data.together.LiveVisit
import dev.fitnessapp.data.together.OtherChoice
import dev.fitnessapp.data.together.OwnPart
import dev.fitnessapp.data.together.Progress
import dev.fitnessapp.data.together.TogetherException
import dev.fitnessapp.data.together.TogetherFailure
import dev.fitnessapp.data.together.Visit
import dev.fitnessapp.data.together.VisitStep
import dev.fitnessapp.data.together.VisitTime
import dev.fitnessapp.data.together.VisitsRepository
import dev.fitnessapp.data.together.Who
import dev.fitnessapp.data.together.read
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * What the app does with its user's visits with friends (D171, D172). A run reads them from the server, sends what a plan needs
 * of this user (only for terms the user asked for or said yes to), makes or checks the joint plan, and gives the week and the
 * calendar what was agreed. Without a connection a run does the last part from the phone's own copy.
 */
class VisitSync(private val c: AppContainer, private val visits: VisitsRepository = c.visits) {
    private val mutex = Mutex()
    private val showing = Mutex()
    private var waiting: Job? = null
    private val _status = MutableStateFlow(Status())

    /** [working] while a plan is made or checked, [offline] when the server could not be reached the last time. */
    data class Status(val working: Boolean = false, val offline: Boolean = false)

    val status: StateFlow<Status> = _status

    /** Counts what the user changed on this phone, so that the next look does not take the visits for unchanged. */
    private val changes = AtomicInteger()

    /** Visits with a step of the user's that the friend's phone has not been told of (D173). */
    private val untold = ConcurrentHashMap.newKeySet<String>()

    /** What the last run in which everything worked was about: the server's [rows] and this phone's [changes]. */
    private data class Known(val rows: List<Any>, val changes: Int)

    /** Null after a run in which something did not work. */
    private var known: Known? = null

    /** Asks for a run soon. Requests that come close together become one; a run that has started is not cut off. */
    @Synchronized
    fun request(delayMs: Long = c.platformConfig.togetherRefreshDelayMs) {
        if (!c.syncActive()) return
        waiting?.cancel()
        waiting = c.appScope.launch {
            delay(delayMs)
            c.appScope.launch { quietly { refresh() } }
        }
    }

    /** One run. Throws [TogetherException] when the server could not be asked or refused something, after doing the rest. */
    suspend fun refresh() = run(always = true)

    /**
     * For a screen that asks again and again: reads the visits, and does the rest only when the server or the user has something
     * new, or when the last run did not work.
     */
    suspend fun poll() = run(always = false)

    private suspend fun run(always: Boolean) = mutex.withLock {
        withContext(Dispatchers.Default) {
            var failed: TogetherException? = null
            val changes = changes.get()
            val steps = untold.toSet()
            val live = try {
                read()
            } catch (e: TogetherException) {
                failed = e
                null
            }
            val about = live?.let { Known(server(it), changes) }
            if (!always && (about == null || about == known)) return@withContext failed?.let { throw it } ?: Unit
            known = null
            val now = c.clock.now()
            val settled = (live?.map { it.visit } ?: visits.all()).associate { v -> v.id to (attempt("the day of a visit") { settle(v, now) } ?: v) }
            show()
            val open = ArrayList<Comparison>()
            for (l in live.orEmpty()) {
                try {
                    attempt("a joint plan") {
                        done(l.visit, now)
                        val v = settled.getValue(l.visit.id)
                        if (v.startedMs != null) look(v, now) else plan(LiveVisit(v, l.inputs))?.let { open += it }
                    }
                } catch (e: TogetherException) {
                    failed = failed ?: e
                }
            }
            show()
            attempt("the calendar of a visit") { events() }
            // By now the server has what the friend's phone needs to say what came of the step.
            if (live != null && failed?.failure != TogetherFailure.Offline) {
                untold -= steps
                live.map { it.visit }.filter { it.id in steps && it.last?.by == Who.ME }.forEach { c.push.tell(it.id) }
            }
            // Last, because nothing waits for it.
            open.forEach { attempt("the other choice of a visit") { compare(it) } }
            failed?.let { throw it }
            known = about
        }
    }

    /** Keeps the visits up to date while a screen shows one: a run at once, and after that a look every [everyMs]. */
    suspend fun watch(everyMs: Long) {
        if (!c.syncActive()) return
        quietly { refresh() }
        while (true) {
            delay(everyMs)
            quietly { poll() }
        }
    }

    /** The rows of [live] without what only this phone keeps. */
    private fun server(live: List<LiveVisit>): List<Any> = live.map { it.copy(visit = it.visit.copy(own = OwnPart())) }

    /** Reads the visits from the server, and notes whether it could be reached. */
    private suspend fun read(): List<LiveVisit> = try {
        visits.refresh().also { live ->
            _status.update { it.copy(offline = false) }
            names(live)
        }
    } catch (e: TogetherException) {
        _status.update { it.copy(offline = e.failure == TogetherFailure.Offline) }
        throw e
    }

    /**
     * Takes a step the user chose; the week shows it at once, and the plan and the calendar follow. Throws what the server refused.
     * This, [choose] and [unfriend] go on to their end when the user leaves the page: the server may have counted the step already.
     */
    suspend fun step(step: VisitStep, own: ((OwnPart) -> OwnPart)?) = withContext(NonCancellable) {
        try {
            visits.step(step, own)
        } finally {
            untold += step.visitId
            changed()
        }
    }

    /** Changes the user's own choices for a visit, and what follows from it. */
    suspend fun choose(visitId: String, change: (OwnPart) -> OwnPart) = withContext(NonCancellable) {
        visits.setOwn(visitId, change)
        changed()
    }

    /** Ends a friendship. The visits of the two go with it, on the server and here, and so do their events in the user's calendar. */
    suspend fun unfriend(friendId: String) = withContext(NonCancellable) {
        // The event of a visit that the friend had cancelled is a session of the user's own by now.
        val ours = visits.all().filter { it.friendId == friendId && it.closedBy != Who.FRIEND }
        c.friends.remove(friendId)
        changed()
        // After a run that may be writing one of them just now.
        mutex.withLock { ours.forEach { v -> attempt("the event of a visit") { removeEvent(v) } } }
    }

    private suspend fun changed() {
        changes.incrementAndGet()
        request(0)
        show()
    }

    /** The agreed visits from today on that the user has not trained yet, as the week reads them. */
    suspend fun agreed(): List<PlannedVisit> {
        if (c.writeContext.userId() == null) return emptyList()
        val today = Week.localDate(c.clock.now(), ZONE)
        val names = c.db.friends().all().associate { it.friend_id to it.name }
        return visits.all().filter { it.stands && !it.time.date(ZONE).isBefore(today) && c.ownSession(it) != OwnSession.FINISHED }.map { planned(it, names[it.friendId] ?: UNKNOWN) }
    }

    /** Gives the week what was agreed. One at a time, so that nobody shows what they read before a change after it. */
    suspend fun show(): List<PlannedVisit> = showing.withLock { agreed().also(c.calendar::setVisits) }

    /** [v] as the user's own week reads it, with their half of the joint plan when that counts; at another [time] there is none. */
    fun planned(v: Visit, friend: String = UNKNOWN, time: VisitTime = v.time): PlannedVisit {
        val date = time.date(ZONE)
        val stays = v.choice(date)?.takeIf { it.stays }
        val lane = if (time == v.time) v.jointPlan()?.let { v.lanes(it).first } else null
        val marker = if (stays == null) c.writeContext.userId()?.let { PlannedVisit.marker(v.id, it, date) } else null
        return PlannedVisit(v.id, friend, time.start, time.minutes, stays?.enrollmentId, stays?.slot, lane, marker)
    }

    // ---- The day itself ----

    /**
     * The visit as it is now, for somebody who is about to start. It waits at most [waitMs] for the server: without an answer it is
     * the phone's own copy.
     */
    suspend fun latest(visitId: String, waitMs: Long): Visit? = withContext(Dispatchers.Default) {
        val reading = c.appScope.launch {
            mutex.withLock {
                quietly {
                    read()
                    show()
                }
            }
        }
        withTimeoutOrNull(waitMs) { reading.join() }
        visits.all().firstOrNull { it.id == visitId }
    }

    /**
     * Whether the user may still do their half of the joint plan, by the facts as they are now (D172). It is asked just before the
     * start, also without a connection.
     */
    suspend fun allowed(v: Visit): Boolean = withContext(Dispatchers.Default) { v.jointPlan()?.let { allowed(v, v.lanes(it).first) } == true }

    private suspend fun allowed(v: Visit, lane: TogetherLane): Boolean {
        // The gym is the one of the person who invited. What the plan uses of it was there when it was made.
        val gym = if (v.invited) null else c.selection.stations()?.let { own -> own + lane.steps.flatMap { s -> s.slug?.let { c.catalog.bySlug(it) }?.requiresStation.orEmpty() } }
        return allowed(v, lane, VisitSides.input(c, planned(v), v.own.wish, gym, host = v.invited).side)
    }

    private fun allowed(v: Visit, lane: TogetherLane, side: TogetherSide) =
        TogetherUse.fits(lane, side, v.time.minutes.toDouble(), c.stationTypes(), c.catalogModel, c.defaultParams.fork())

    /** The user's half does not suit them any more: it does not count from now on, and while nobody has begun a new plan is made. */
    suspend fun refuse(v: Visit) = choose(v.id) { it.copy(used = null, refused = v.plan?.version) }

    /** The user has started [sessionId] from the visit. It stays an ordinary session of their own (D174). */
    suspend fun started(visitId: String, sessionId: String) = choose(visitId) { it.copy(session = sessionId, doneSent = false) }

    /**
     * Once somebody has begun the plan stands as it is, and nothing is sent for it any more. A phone that has not looked at it
     * before still decides whether its user's half counts.
     */
    private suspend fun look(v: Visit, now: Instant) {
        val plan = v.current?.takeIf { it.version != v.own.used && it.version != v.own.refused } ?: return
        if (v.own.session != null || v.time.date(ZONE).isBefore(Week.localDate(now, ZONE))) return
        val lane = plan.read()?.let { v.lanes(it).first } ?: return
        if (working { allowed(v, lane) }) use(v, plan) else visits.setOwn(v.id) { it.copy(used = null, refused = plan.version) }
    }

    /** Tells the friend once that the user is done, also when the live screen or the connection was gone by then. */
    private suspend fun done(v: Visit, now: Instant) {
        if (v.own.session == null || !v.stands || now.isAfter(v.time.start.plusSeconds(DONE_UNTIL_S))) return
        val running = c.ownSession(v) == OwnSession.RUNNING
        if (running == !v.own.doneSent) return
        // Running again after it was told: the user took the end back.
        if (!running) try {
            visits.sendProgress(v.id, Progress(GymState.DONE))
        } catch (e: TogetherException) {
            if (e.failure !is TogetherFailure.Refused) throw e
        }
        visits.setOwn(v.id) { it.copy(doneSent = !running) }
    }

    // ---- What the plan needs ----

    /** The terms this user has asked for or agreed to and that can still be planned. */
    private fun terms(v: Visit, now: Instant): Map<Int, VisitTime> = buildMap {
        if (v.startedMs != null || v.own.session != null) return@buildMap
        v.agreedTerms?.takeIf { v.stands }?.let { put(it, v.time) }
        v.asked?.takeIf { v.askedBy == Who.ME }?.let { put(v.terms, it) }
    }.filterValues { it.end.isAfter(now) }

    /** Checks the user's choice about their challenge for each day of [v] against the week as it is now. */
    private suspend fun settle(v: Visit, now: Instant): Visit {
        var visit = v
        for (time in terms(v, now).values) {
            val day = time.date(ZONE).toString()
            val before = visit.own.days[day]
            val after = VisitDays.settle(c, v.id, time, before)
            // The user may have chosen something else in the meantime: that stands.
            if (after != before) visit = visits.setOwn(v.id) { own -> if (own.days[day] == before) own.copy(days = own.days + (day to after)) else own } ?: visit
        }
        return visit
    }

    /** Makes or checks the joint plan of a visit; gives what is left to compare then. */
    private suspend fun plan(first: LiveVisit): Comparison? {
        var live = first
        repeat(TRIES) { n ->
            try {
                return once(live)
            } catch (e: TogetherException) {
                // The friend's phone was faster: what it sent counts, and this phone looks again.
                val code = (e.failure as? TogetherFailure.Refused)?.code
                if (code !in AGAIN || n == TRIES - 1) throw e
                live = visits.refresh().firstOrNull { it.visit.id == first.visit.id } ?: return null
            }
        }
        return null
    }

    private suspend fun once(given: LiveVisit): Comparison? {
        var live = given
        val v = live.visit
        for ((terms, time) in terms(v, c.clock.now())) {
            val input = working { VisitSides.input(c, planned(v, time = time), v.own.wish, gym(live, terms), host = v.invited) }
            if (live.inputs.mine(terms)?.read() != input) live = visits.sendInput(live, terms, input)
        }
        val terms = v.agreedTerms?.takeIf { v.stands && it in terms(v, c.clock.now()) } ?: return null
        val mine = live.inputs.mine(terms) ?: return null
        val theirs = live.inputs.theirs(terms) ?: return null
        val own = mine.read() ?: return null
        val friend = theirs.read() ?: return null // of a newer app: the screen asks for an update

        val (inviter, invitee) = if (v.invited) mine.rev to theirs.rev else theirs.rev to mine.rev
        val from = JointPlan.from(terms, inviter, invitee)
        val current = v.current?.takeIf { it.from == from }
        when {
            current != null && fits(v, current, own) -> use(v, current)
            // This phone made its plan from the same facts, and there is none, or the friend's phone put another in its place.
            v.own.madeFrom == from -> if (v.own.used != null) visits.setOwn(v.id) { it.copy(used = null) }
            else -> {
                val plan = working { joint(v, own.side, friend.side) }
                if (plan == null) visits.setOwn(v.id) { it.copy(used = null, madeFrom = from, noPlan = true) } else {
                    val sent = visits.sendPlan(v, terms, inviter, invitee, plan)
                    visits.setOwn(v.id) { it.copy(madeFrom = from) }
                    use(sent, sent.plan!!)
                }
            }
        }
        return Comparison(v, from, friend.side, gym(live, terms)).takeIf { v.challenge != null && v.own.otherChoice?.from != from }
    }

    /** The stations of the friend's gym when the visit is there; null for the user's own. */
    private fun gym(live: LiveVisit, terms: Int): Set<String>? = if (live.visit.invited) null else live.inputs.theirs(terms)?.read()?.stations

    private fun joint(v: Visit, mine: TogetherSide, friend: TogetherSide): TogetherPlan? {
        val (a, b) = if (v.invited) mine to friend else friend to mine
        return Together.plan(a, b, v.time.minutes.toDouble(), c.stationTypes(), c.catalogModel, c.defaultParams.fork())
    }

    /** Whether the user's half of [plan] is what this phone allows them, by the facts as they are now. */
    private suspend fun fits(v: Visit, plan: JointPlan, own: VisitInput): Boolean {
        val lane = plan.read()?.let { v.lanes(it).first } ?: return false
        return working { allowed(v, lane, own.side) }
    }

    /** What the other choice about the challenge session of [visit] would bring, still to be found out. */
    private class Comparison(val visit: Visit, val from: String, val friend: TogetherSide, val gym: Set<String>?)

    /** Plans the visit as if the user had chosen otherwise about their challenge session, only to tell them how it compares (D172). */
    private suspend fun compare(q: Comparison) {
        val v = q.visit
        val choice = v.challenge ?: return
        val date = v.time.date(ZONE)
        // A session that takes longer than the visit cannot stay in it.
        val possible = choice.stays || VisitDays.minutes(c, VisitDay(date, enrollmentId = choice.enrollmentId, slot = choice.slot)).let { it != null && it <= v.time.minutes }
        val plan = if (!possible) null else {
            val other = v.copy(own = v.own.copy(days = v.own.days + (date.toString() to choice.copy(other = !choice.other))))
            joint(v, VisitSides.input(c, planned(other), v.own.wish, q.gym, host = v.invited).side, q.friend)
        }
        val s = UiPlan.shares(plan?.seconds.orEmpty())
        visits.setOwn(v.id) { it.copy(otherChoice = OtherChoice(q.from, s.together, s.near, s.total)) }
    }

    private suspend fun use(v: Visit, plan: JointPlan) {
        if (v.own.used == plan.version) return
        visits.setOwn(v.id) { it.copy(used = plan.version, noPlan = false) }
        plan.read()?.let { visits.planned(v, plan.version, it) }
    }

    private suspend fun <T> working(block: suspend () -> T): T {
        _status.update { it.copy(working = true) }
        try {
            return block()
        } finally {
            _status.update { it.copy(working = false) }
        }
    }

    /** A visit with somebody this phone does not know yet: they used the user's code just now. */
    private suspend fun names(live: List<LiveVisit>) {
        val known = c.db.friends().all().map { it.friend_id }.toSet()
        if (live.any { it.visit.friendId !in known }) quietly { c.friends.refresh() }
    }

    // ---- The calendar ----

    /**
     * Writes what was agreed into the calendar, once per agreement (D172). A general session gets an event of its own in place of
     * the app's planned session of that day. The event of a challenge session that stays is the challenge's: its writer moves it
     * to the visit, except when the user moved it before, which that writer never undoes. A visit the user cancelled takes its
     * event along; one the friend cancelled leaves it as an ordinary planned session.
     */
    private suspend fun events() {
        val now = c.clock.now()
        val agreed = agreed().associateBy { it.id }
        c.calendar.offerVisits(agreed.values.filter { it.marker != null && it.start.isAfter(now) }.associate { it.marker!!.render() to PlanIt.Desired(PlanIt.title(title(it)), lines(it).joinToString("\n")) })
        val snap = c.calendar.snapshot.value
        if (snap.refreshedAt == null || snap.writeOff != null) return
        for (v in visits.all()) {
            val p = agreed[v.id]
            if (p == null) {
                // One the friend cancelled leaves its event as a session of the user's own, and the page of the visit says so.
                if (v.stands || v.own.event == null || v.closedBy == Who.FRIEND) continue
                if (v.closedBy == Who.ME && !removeEvent(v)) continue
                visits.setOwn(v.id) { it.copy(event = null) }
            } else {
                val key = "${v.agreedTerms}/${p.slot ?: "general"}"
                if (v.own.event == key || !p.start.isAfter(now) || !writeEvent(v, p)) continue
                visits.setOwn(v.id) { it.copy(event = key) }
            }
        }
    }

    /** Writes or moves the event of an agreed [visit]; false when it has to be tried again. */
    private suspend fun writeEvent(visit: Visit, v: PlannedVisit): Boolean {
        val date = v.date(ZONE)
        val links = c.calendar.snapshot.value.links
        val own = links.firstOrNull { it.markerUuid == uuid(v.id) && it.state in LIVE }
        if (v.slot != null) {
            val gone = own == null || own.state == CalendarLink.USER_EDITED || remove(own)
            val moved = sessionEvent(v.enrollmentId!!, v.slot, date)?.takeIf { it.state == CalendarLink.USER_MOVED || it.state == CalendarLink.USER_EDITED }
            if (moved != null && !at(moved, v)) c.calendar.moveEvent(moved.marker, v.start, v.end)
            c.calendar.requestRefresh(CAUSE, 0)
            return gone
        }
        val err = when {
            own == null -> {
                val minutes = v.minutes - PlanItContent.changeover(c)
                val item = PlanItem(v.key, WeeklyPlanner.KIND_RECOMMENDED, null, v.type?.code, title(v), v.start, v.end, minutes, writePolicy = "on_plan_it", source = "user")
                c.calendar.planIt(v.marker!!.uuid, item, title(v), lines(v), CAUSE)
            }
            at(own, v) -> null
            else -> c.calendar.moveEvent(own.marker, v.start, v.end)
        }
        if (err != null && err !in SETTLED) return false
        // The app's own session of that day makes room, unless the user made it theirs by changing its text.
        val gone = c.calendar.snapshot.value.links.filter { it.kind == PlanIt.KIND && it.markerUuid != v.marker!!.uuid && it.state in PLANNED && PlanIt.dateOf(it.slotKey) == date }
            .map { remove(it) }.all { it }
        // So does the challenge session that the user chose to do another day, also when they once moved its event to this day.
        val other = visit.choice(date)?.takeIf { it.other && it.slot != null }
        val moved = other?.let { sessionEvent(it.enrollmentId!!, it.slot!!, date) }?.takeIf { it.state == CalendarLink.USER_MOVED && Week.localDate(it.lastStart, ZONE) == date }
        if (moved != null) VisitDays.movesTo(c, v.id, visit.time, other.slot!!)?.let { c.calendar.moveEvent(moved.marker, it.interval.start, it.interval.end) }
        return gone
    }

    /** The link of the event of the challenge session [slot] in the week of [date]. */
    private suspend fun sessionEvent(enrollmentId: String, slot: String, date: LocalDate): CalendarLink? {
        val key = WritePlanner.slotKey(c.challenges.folded(enrollmentId).def.slug, slot, Week.isoWeek(date))
        return c.calendar.snapshot.value.links.firstOrNull { it.markerUuid == enrollmentId && it.slotKey == key }
    }

    /** Takes the event of a visit that the user ended out of the calendar; false when it has to be tried again. */
    private suspend fun removeEvent(v: Visit): Boolean =
        c.calendar.snapshot.value.links.firstOrNull { it.markerUuid == uuid(v.id) && it.state in PLANNED }?.let { remove(it, "visit_closed") } ?: true

    private suspend fun remove(link: CalendarLink, cause: String = CAUSE): Boolean = c.calendar.removeGeneral(link.marker, cause).let { it == null || it in SETTLED }

    /** The marker uuid of the visit's own event in this user's calendar. */
    fun uuid(visitId: String): String? = c.writeContext.userId()?.let { PlannedVisit.marker(visitId, it, Week.localDate(c.clock.now(), ZONE)).uuid }

    private fun at(link: CalendarLink, v: PlannedVisit) = link.lastStart == v.start && link.lastEnd == v.end

    private fun title(v: PlannedVisit): String = PlanIt.typeName(v.type?.code) ?: CalendarSync.withFriend(v)

    private fun lines(v: PlannedVisit): List<String> = listOf(CalendarSync.withFriend(v)) + v.lane?.let(::exercises).orEmpty()

    private fun exercises(lane: TogetherLane): List<String> =
        lane.steps.filter { it.key == null }.mapNotNull { s -> s.slug?.let { c.catalog.bySlug(it) }?.let { PlanIt.line(it.nameEn, s.sets) } }

    /** For work that nobody waits for. */
    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            attempt("a look at the visits", block)
        } catch (e: TogetherException) {
            Log.i(TAG, "not now: ${e.failure}")
        }
    }

    /** [block], or null when it fails for a reason of this phone's own: that must stop neither the other visits nor the app. */
    private suspend fun <T> attempt(what: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: TogetherException) {
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "$what failed", e)
        null
    }

    companion object {
        /** Shown for a friend whose name has not arrived yet. */
        const val UNKNOWN = "your friend"
        private const val TAG = "VisitSync"
        private const val CAUSE = "visit"
        private const val TRIES = 3
        private val ZONE = PlanningFacts.ZONE

        /** The server takes progress until a day after the start (DATA_MODEL 9.10.4). */
        private const val DONE_UNTIL_S = 24 * 3600L

        /** Refusals that say the other phone was faster. */
        private val AGAIN = setOf("plan_changed", "inputs_changed", "terms_changed")
        private val PLANNED = setOf(CalendarLink.ACTIVE, CalendarLink.USER_MOVED)
        private val LIVE = PLANNED + CalendarLink.USER_EDITED

        /** Nothing left to do: the event is there already, was taken away, or its time has come. */
        private val SETTLED = setOf("already_planned", "gone", "past")
    }
}
