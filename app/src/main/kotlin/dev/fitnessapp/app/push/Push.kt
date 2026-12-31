package dev.fitnessapp.app.push

import android.util.Log
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.notify.Channels
import dev.fitnessapp.app.planning.PlanningFacts
import dev.fitnessapp.app.together.LiveFriend
import dev.fitnessapp.app.together.OwnNow
import dev.fitnessapp.app.together.VisitSync
import dev.fitnessapp.app.uidet.SessionNames
import dev.fitnessapp.app.uidet.UiGym
import dev.fitnessapp.app.uidet.UiVisit
import dev.fitnessapp.data.together.PushRemote
import dev.fitnessapp.data.together.TogetherException
import dev.fitnessapp.data.together.TogetherFailure
import dev.fitnessapp.data.together.Visit
import dev.fitnessapp.data.together.Who
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** This phone as the server knows it: Google's [id] for it, the account whose messages it gets, and when it was last saved. */
data class PushPhone(val id: String, val userId: String, val savedAtMs: Long)

/**
 * Push messages about visits with friends (D173).
 *
 * This phone gets them while its user has a friend, or a code that somebody can use; otherwise neither Google nor the server
 * knows it. A message only says that there is something to read: the app reads the visits with its own sign-in and shows what is
 * new about them. So one that comes late, twice or for somebody else shows nothing.
 */
class Push(
    private val c: AppContainer,
    private val gateway: PushGateway,
    private val remote: PushRemote,
    private val signedIn: () -> Boolean = c::syncActive,
    private val later: () -> Unit = { PushWorker.enqueue(c.appContext) },
) {
    // ---- Where messages go ----

    private val registering = Mutex()

    /** The account of the last [settle] that came to a decision. */
    @Volatile private var settled: String? = null

    /** False in a build that cannot get messages (ANDROID 5.3). */
    val available: Boolean get() = gateway.available

    /** Registers this phone, or takes that back, by whether somebody could have news for its user. */
    suspend fun settle() {
        if (!available || !signedIn()) return
        val user = c.writeContext.userId()
        when (reachable()) {
            true -> quietly("register") { gateway.register() }
            false -> takeBack()
            null -> return
        }
        settled = user
    }

    /** [settle], when that has not been done for this account since the app started: the account may have just signed in. */
    suspend fun settleOnce() {
        if (c.writeContext.userId() != settled) settle()
    }

    /** The user has a code that somebody can use until [untilMs]. This phone may be put away by then, so it registers now. */
    fun codeMade(untilMs: Long) {
        c.settings.friendCodeUntilMs = untilMs
        c.appScope.launch { runCatching { settle() } }
    }

    /** Whether the user has a friend, or a code that somebody can still use; null when that cannot be found out now. */
    private suspend fun reachable(): Boolean? {
        if (c.settings.friendCodeUntilMs > c.writeContext.nowMs() || c.db.friends().all().isNotEmpty()) return true
        // The list may never have been read on this phone, and somebody may have used the code since it was.
        return try {
            c.friends.refresh().isNotEmpty()
        } catch (e: TogetherException) {
            null
        }
    }

    /** Google knows this phone as [id] now. The server hears of it when that is new, and once in a while so that it does not forget. */
    suspend fun registered(id: String) = registering.withLock {
        val user = c.writeContext.userId()
        if (!signedIn() || user == null) return
        val now = c.writeContext.nowMs()
        val known = c.settings.pushPhone
        if (known != null && known.id == id && known.userId == user && now - known.savedAtMs < c.platformConfig.togetherPushSaveDays * DAY_MS) return
        quietly("save the registration") {
            remote.register(id)
            c.settings.pushPhone = PushPhone(id, user, now)
        }
    }

    private suspend fun takeBack() = registering.withLock {
        val phone = c.settings.pushPhone ?: return
        quietly("take the registration back") {
            remote.unregister(phone.id)
            gateway.unregister()
            c.settings.pushPhone = null
        }
    }

    /**
     * The account leaves this phone (D155): its news is for nobody here. The server and Google get a moment to hear of it. When they
     * do not, messages still come, and show nothing.
     */
    suspend fun leave() {
        c.notifications.cancelFriends()
        settled = null
        if (c.settings.pushPhone == null) return
        withTimeoutOrNull(c.platformConfig.togetherSignOutWaitMs) {
            registering.withLock {
                val phone = c.settings.pushPhone ?: return@withLock
                quietly("take the registration back") { remote.unregister(phone.id) }
                quietly("unregister") { gateway.unregister() }
            }
        }
        c.settings.pushPhone = null
    }

    // ---- News for the friend ----

    /** Tells the friend's phones that there is something to read about a visit. It is not repeated: the friend's app looks by itself too. */
    fun tell(visitId: String) {
        c.appScope.launch { quietly("tell") { remote.tell(visitId) } }
    }

    // ---- News for the user ----

    private val showing = Mutex()

    /** The visit on the screen. */
    @Volatile private var open: String? = null

    /** The friend in the live session that is open, or behind the screen that is off. */
    @Volatile var live: LiveFriend? = null

    /** The question that was last a notification: its id and what it says. */
    @Volatile private var asked: Pair<String, String>? = null

    /** A message has come, of the kind and about the visit it names. Returns when what it is about shows, or could not be read in time. */
    suspend fun received(kind: String?, visitId: String?) {
        if (!signedIn()) return
        if (kind == GYM) {
            // Taken care of when the live session is open, so there is nothing to make up for later.
            withTimeoutOrNull(c.platformConfig.togetherPushWaitMs) { visitId?.let { ask(it) } }
            return
        }
        // Reading goes on after the time is over, for as long as the app is allowed to.
        val look = c.appScope.async { runCatching { look() }.getOrDefault(false) }
        if (withTimeoutOrNull(c.platformConfig.togetherPushWaitMs) { look.await() } != true) {
            news()
            later()
        }
    }

    /** Reads the visits and shows what is new about them. False when there was no connection. */
    suspend fun look(): Boolean {
        if (!signedIn()) return true
        val online = try {
            c.visitSync.refresh()
            true
        } catch (e: TogetherException) {
            e.failure != TogetherFailure.Offline
        }
        news()
        return online
    }

    /** A look that no message asked for (D173 (4)), for a phone that does not get them, or missed one. */
    suspend fun lookUnasked() {
        if (c.db.friends().all().isNotEmpty()) look()
    }

    /** Shows what this phone has of the friends' news, each once, and takes away what is no news any more. */
    private suspend fun news() = showing.withLock {
        val names = c.db.friends().all().associate { it.friend_id to it.name }
        val visits = c.visits.all()
        c.notifications.keepVisits(visits.map { it.id }.toSet())
        for (v in visits) {
            val friend = names[v.friendId] ?: VisitSync.UNKNOWN
            val news = UiVisit.news(v, friend, session(v), c.clock.now(), PlanningFacts.ZONE)
            when {
                news == null -> c.notifications.cancelVisit(v.id)
                news.step == v.own.told -> {}
                v.id == open -> know(v.id, news.step)
                c.notifications.postVisit(v.id, news) -> {
                    know(v.id, news.step)
                    posted(news.id)
                }
            }
        }
    }

    /** The user's own session of a visit, once there is a plan for it or it is a challenge session. */
    private fun session(v: Visit): String? = c.visitSync.planned(v).let { p -> if (p.lane == null && p.slot == null) null else SessionNames.ofVisit(p) }

    private suspend fun know(visitId: String, step: String) = c.visits.setOwn(visitId) { it.copy(told = step) }

    /** The user looks at this visit for as long as this runs: its news needs no notification. */
    suspend fun reading(visitId: String) {
        open = visitId
        try {
            c.visits.observe().map { all -> all.firstOrNull { it.id == visitId }?.last?.takeIf { it.by == Who.FRIEND }?.id }.distinctUntilChanged().collect { step ->
                showing.withLock { step?.let { know(visitId, it) } }
                c.notifications.cancelVisit(visitId)
            }
        } finally {
            if (open == visitId) open = null
        }
    }

    // ---- In the gym ----

    /** The friend changed something in the gym (D174). While the live session is not on the screen, its question is a notification. */
    private suspend fun ask(visitId: String) {
        val session = c.visits.all().firstOrNull { it.id == visitId && it.stands }?.own?.session ?: return
        if (c.sessionRepository.observeActiveOnce()?.id != session) return
        val there = live?.takeIf { it.sessionId == session }
        if (there?.watching == true) return
        val friend = there ?: LiveFriend(c, session).also { it.mine(OwnNow.read(c, session)) }
        try {
            friend.look()
            friend.round()
            val now = friend.ui.value
            val ask = now?.ask
            if (ask == null) {
                c.notifications.cancelGym()
                return
            }
            val question = ask.id to ask.title
            if (friend.watching || question == asked) return
            val (title, text) = UiGym.notice(now.name, ask)
            if (c.notifications.postGym(title, text, c.platformConfig.togetherAskNoticeMin * 60_000L)) {
                asked = question
                posted("N-SWAP")
            }
        } finally {
            if (friend !== there) friend.close()
        }
    }

    private suspend fun posted(id: String) = c.fgsEvent("notification_posted", mapOf("notification_id" to id, "channel" to Channels.FRIENDS))

    /** What is not worth more than a line in the log when it fails; never an id or a name. */
    private suspend fun quietly(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.i(TAG, "$what: ${(e as? TogetherException)?.failure ?: e::class.simpleName}")
        }
    }

    private companion object {
        const val TAG = "Push"

        /** The kind of a message about a swap or skip during the visit; every other one is about the visit itself. */
        const val GYM = "gym"
        const val DAY_MS = 24 * 3_600_000L
    }
}
