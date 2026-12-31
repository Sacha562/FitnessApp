package dev.fitnessapp.app.together

import android.util.Log
import dev.fitnessapp.algo.planning.together.Places
import dev.fitnessapp.algo.planning.together.TogetherLane
import dev.fitnessapp.algo.selection.catalog.CatalogExercise
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.planning.PlanningFacts
import dev.fitnessapp.app.ui.common.UNDO_STOP_BASE_MS
import dev.fitnessapp.app.ui.common.undoTimeoutMs
import dev.fitnessapp.app.ui.live.SwapCandidates
import dev.fitnessapp.app.uidet.Changed
import dev.fitnessapp.app.uidet.FriendLine
import dev.fitnessapp.app.uidet.GymAsk
import dev.fitnessapp.app.uidet.GymNow
import dev.fitnessapp.app.uidet.News
import dev.fitnessapp.app.uidet.NextUp
import dev.fitnessapp.app.uidet.UiGym
import dev.fitnessapp.app.uidet.Words
import dev.fitnessapp.data.together.ChangeKind
import dev.fitnessapp.data.together.FriendNow
import dev.fitnessapp.data.together.GymChange
import dev.fitnessapp.data.together.GymState
import dev.fitnessapp.data.together.Progress
import dev.fitnessapp.data.together.TogetherException
import dev.fitnessapp.data.together.TogetherFailure
import dev.fitnessapp.data.together.Visit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

/** The friend as the live session shows them: the line above the set card, the next exercise, and a question when there is one. */
data class FriendUi(val name: String, val line: FriendLine, val next: NextUp?, val ask: GymAsk?)

/**
 * The friend during the live session [sessionId] (UX 28.7, D174). It tells the friend where this user is and what they changed,
 * reads the same of the friend, and finds out whether the user could follow a change of theirs. A session that does not belong to
 * a visit has no friend: nothing is sent or read then.
 *
 * What it sends goes on after the screen is gone, because a phone is put away right after a set. What is still to be sent is
 * always worked out from the session and from what the server has, so a break loses nothing.
 */
class LiveFriend(private val c: AppContainer, val sessionId: String) : AutoCloseable {
    private class With(val visit: Visit, val friend: String, val lanes: Pair<TogetherLane, TogetherLane>?, val places: Places)

    private data class Answer(val change: GymChange, val same: Boolean, val offered: String, val sent: Boolean = false)

    private data class State(
        val own: OwnNow? = null,
        val now: FriendNow? = null,
        /** When what the friend does was new, by this phone's clock. */
        val since: Long = 0,
        /** When the server last gave an answer, and since when it does not. */
        val readAt: Long? = null,
        val failing: Long? = null,
        /** By change of the friend's. */
        val answers: Map<String, Answer> = emptyMap(),
        /** The user's own changes that followed the friend: those are no news to them. */
        val followed: Set<String> = emptySet(),
        val ask: GymAsk? = null,
    )

    private val state = MutableStateFlow(State())
    private val _ui = MutableStateFlow<FriendUi?>(null)

    /** Null for a session without a friend, and once the visit is over. */
    val ui: StateFlow<FriendUi?> = _ui

    /** The live screen is on, so a question shows there. */
    @Volatile var watching = false
        private set

    private val deciding = Mutex()
    private val sending = Mutex()

    /** What has been sent, and how often in a row it did not work. Only [send] uses them. */
    private var sent: Progress? = null
    private val told = HashSet<String>()
    private var failures = 0

    /** What was looked up last for a swap of the friend's. Only [decide] uses it. */
    private var offered: Pair<List<Any?>, CatalogExercise?>? = null

    /** Closed when the live screen's model is gone. */
    private val ticks = Channel<Unit>(Channel.CONFLATED)

    private val with = c.appScope.async {
        val v = c.visits.all().firstOrNull { it.own.session == sessionId && it.stands } ?: return@async null
        val friend = c.db.friends().all().firstOrNull { it.friend_id == v.friendId }?.name ?: VisitSync.UNKNOWN
        With(v, friend, v.jointPlan()?.let(v::lanes), c.places())
    }

    init {
        c.appScope.launch {
            if (with.await() == null) return@launch
            show()
            while (true) {
                val left = try {
                    round()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "the friend's changes could not be read", e)
                    null
                }
                val open = when {
                    left == null -> ticks.receiveCatching().isSuccess
                    else -> withTimeoutOrNull(left) { ticks.receiveCatching().isSuccess } ?: true
                }
                if (open) continue
                if (left == null) return@launch
                delay(left)
            }
        }
    }

    /** What the user does now, each time it changes. */
    fun mine(own: OwnNow) {
        state.update { s ->
            // While a set is being saved, and after the last one, the user is where they were.
            val same = s.own?.takeIf { own.running && own.progress == null }
            s.copy(own = if (same == null) own else own.copy(progress = same.progress, exercise = same.exercise, resting = same.resting, current = same.current))
        }
        c.appScope.launch { show() }
        ticks.trySend(Unit)
    }

    /** Follows the friend, for as long as the live screen is on. */
    suspend fun watch() {
        if (with.await() == null) return
        watching = true
        c.notifications.cancelGym()
        try {
            while (state.value.now?.over != true) {
                look()
                delay(c.platformConfig.togetherGymPollS * 1000L)
            }
        } finally {
            watching = false
        }
    }

    /** Reads where the friend is and what they changed. */
    suspend fun look() {
        val w = with.await() ?: return
        val now = c.writeContext.nowMs()
        try {
            val read = c.visits.friendNow(w.visit.id)
            state.update { s ->
                val since = when {
                    s.now == null -> minOf(now, read.sinceMs ?: now)
                    s.now.sinceMs != read.sinceMs -> now
                    else -> s.since
                }
                s.copy(now = read, since = since, readAt = now, failing = null)
            }
        } catch (e: TogetherException) {
            state.update { it.copy(failing = it.failing ?: now) }
        }
        show()
        ticks.trySend(Unit)
    }

    /**
     * The user's answer to [ask]. For a yes, [follow] changes their session and gives the ids of those changes, or null when that
     * was not possible any more.
     */
    suspend fun answer(ask: GymAsk, follow: suspend () -> Set<String>?) {
        deciding.withLock {
            val own = follow()
            state.update { s ->
                s.copy(ask = null, followed = s.followed + own.orEmpty(), answers = s.answers + ask.changes.associate { it.id to Answer(it, own != null, ask.offered) })
            }
        }
        show()
        ticks.trySend(Unit)
    }

    /** The live screen is gone. What is still to be sent is sent. */
    override fun close() {
        if (c.push.live === this) c.push.live = null
        ticks.close()
    }

    /** Settles what the friend changed, and tells them what they do not know yet. Gives how long until there is more to do, null for nothing. */
    suspend fun round(): Long? {
        val w = with.await() ?: return null
        deciding.withLock { decide(w) }
        show()
        return sending.withLock { send(w) }.also { show() }
    }

    // ---- What the friend changed ----

    private suspend fun decide(w: With) {
        val s = state.value
        val own = s.own?.takeIf { it.running } ?: return
        var ask: GymAsk? = null
        val keep = ArrayList<GymChange>()
        val skipped = ArrayList<Pair<Changed, OwnItem>>()
        for (n in UiGym.changes(s.now?.asks.orEmpty().filter { it.id !in s.answers })) {
            val item = own.items.firstOrNull { it.slug == n.from && it.free }
            val to = n.to
            when {
                // Only somebody who has that exercise before them has something to decide.
                item == null || to == n.from -> keep += n.changes
                to == null -> skipped += n to item
                ask == null -> {
                    val e = offer(item, to, own, w)
                    if (e == null) keep += n.changes else ask = UiGym.swap(w.friend, n, item.row, e.slug, ::name, w.places.shared(e.slug, to)?.let(c::stationName))
                }
            }
        }
        if (ask == null && skipped.isNotEmpty()) ask = UiGym.skip(w.friend, skipped.map { it.first }, skipped.map { it.second.row }, skipped.map { it.second.name })
        state.update { it.copy(ask = ask, answers = it.answers + keep.associate { ch -> ch.id to Answer(ch, same = false, offered = "none") }) }
    }

    private suspend fun offer(item: OwnItem, to: String, own: OwnNow, w: With): CatalogExercise? {
        val inSession = own.items.map { it.slug }
        val key = listOf(item.slug, to, inSession)
        offered?.takeIf { it.first == key }?.let { return it.second }
        val session = c.sessionRepository.session(sessionId) ?: return null
        val from = c.catalog.bySlug(item.slug) ?: return null
        return SwapCandidates.follow(c, session, from, to, inSession.toSet(), w.places).also { offered = key to it }
    }

    // ---- What the friend should know ----

    private suspend fun send(w: With): Long? {
        val s = state.value
        val own = s.own?.takeIf { it.running } ?: return null
        if (s.now?.over == true) return null
        if (own.progress != null && own.progress != sent) {
            if (!settled { c.visits.sendProgress(w.visit.id, own.progress) }) return again()
            sent = own.progress
        }
        for (a in s.answers.values.filter { !it.sent }) {
            if (!settled { c.visits.answer(a.change, a.same, a.offered) }) return again()
            state.update { it.copy(answers = it.answers + (a.change.id to a.copy(sent = true))) }
        }
        // Which of the user's changes the server has is known once it has been asked.
        val arrived = s.now?.arrived ?: return null
        val now = c.writeContext.nowMs()
        val hold = maxOf(c.platformConfig.togetherChangeHoldMs, undoTimeoutMs(c.appContext, UNDO_STOP_BASE_MS) + 1000)
        val (due, later) = own.changes.filter { it.change.id !in arrived && it.change.id !in told && it.change.id !in s.followed }.partition { it.at + hold <= now }
        for (batch in batches(due.map { it.change })) {
            if (!settled { c.visits.sendChanges(w.visit.id, batch) }) return again()
            told += batch.map { it.id }
            // Their phone may be in a pocket. A message that would show nothing there is better not sent (D173).
            val training = s.now.progress?.let { it.state != GymState.DONE } == true
            if (training && w.lanes != null && UiGym.concerns(batch, w.lanes.second, s.now.changes)) c.push.tell(w.visit.id)
        }
        failures = 0
        return later.minOfOrNull { it.at + hold - now }
    }

    /** One swap may follow from another and the server keeps the order in which they come. Skips have no order: they go together. */
    private fun batches(changes: List<GymChange>): List<List<GymChange>> = changes.fold(emptyList()) { out, x ->
        val last = out.lastOrNull()
        if (x.kind == ChangeKind.SKIP && last?.last()?.kind == ChangeKind.SKIP) out.dropLast(1) + listOf(last + x) else out + listOf(listOf(x))
    }

    /** Whether [request] is settled: done, or refused, which asking again would not change. */
    private suspend fun settled(request: suspend () -> Unit): Boolean = try {
        request()
        true
    } catch (e: TogetherException) {
        val refused = e.failure as? TogetherFailure.Refused
        if (refused?.code in OVER) state.update { it.copy(now = (it.now ?: FriendNow(null, null, emptyList(), emptySet(), emptySet(), over = true)).copy(over = true)) }
        refused != null
    }

    /** Tries again soon, but not for ever: after that the next change or the next look brings it up again. */
    private fun again(): Long? = if (++failures % TRIES == 0) null else c.platformConfig.togetherGymPollS * 1000L

    // ---- What the screen shows ----

    private suspend fun show() {
        val w = with.await() ?: return
        // The last one to come here has the latest state.
        synchronized(_ui) { _ui.value = view(w, state.value, c.writeContext.nowMs()) }
    }

    private fun view(w: With, s: State, now: Long): FriendUi? {
        if (s.now?.over == true) return null
        val p = c.platformConfig
        val news = when {
            s.failing != null && now - (s.readAt ?: s.failing) >= p.togetherCutOffS * 1000L -> News.CUT_OFF
            s.now == null -> News.NONE
            now - s.since >= p.togetherQuietMin * 60_000L -> News.OLD
            else -> News.FRESH
        }
        val at = s.now?.sinceMs?.let { Words.clock(Instant.ofEpochMilli(it).atZone(PlanningFacts.ZONE).toLocalTime()) }
        val line = UiGym.line(GymNow(w.friend, s.own?.exercise, s.own?.resting == true, s.now?.progress, news, at), ::name, w.places)
        val after = s.own?.items?.firstOrNull { it.open && it.row != s.own.current }
        val next = if (after == null || w.lanes == null) null else {
            UiGym.next(after.name, after.slug, after.planned, w.lanes.first, w.lanes.second, s.now?.changes.orEmpty(), w.places)
        }
        return FriendUi(w.friend, line, next, s.ask)
    }

    private fun name(slug: String): String? = c.catalog.bySlug(slug)?.nameEn

    private companion object {
        const val TAG = "LiveFriend"
        const val TRIES = 24

        /** Refusals that say that the visit is over. */
        val OVER = setOf("no_visit", "visit_closed")
    }
}
