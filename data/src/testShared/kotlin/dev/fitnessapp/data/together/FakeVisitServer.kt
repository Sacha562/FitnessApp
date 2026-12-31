package dev.fitnessapp.data.together

import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

/**
 * The server's side of visits in memory: the rules of migration 104 as far as an app can see them, for tests without a server.
 * [VisitScenarios] run against this and against the real one, so that the two stay the same.
 */
class FakeVisitServer(private val now: () -> Long) {
    private data class Input(var rev: Int, var data: JsonObject)

    private class V(val id: String, val inviter: String, val invitee: String, var time: VisitTime) {
        /** Until when the two talk about it: its start, or the later one of a change that waits. */
        var lastStart = time.startsMs
        var state = "open"
        var terms = 1
        var askedBy = inviter
        var askOpen = true
        var agreed: Int? = null
        var startedAt: Long? = null
        var closedBy: String? = null
        val asked = sortedMapOf(1 to time)
        val actions = mutableListOf<VisitActionRow>()
        val inputs = mutableMapOf<Pair<Int, String>, Input>()
        var plan: VisitPlanRow? = null
        val progress = sortedMapOf<String, ProgressRow>()
        val changes = linkedMapOf<String, ChangeRow>()

        fun isOf(user: String) = user == inviter || user == invitee
        fun pair() = setOf(inviter, invitee)
    }

    private val friends = mutableSetOf<Pair<String, String>>()
    private val visits = linkedMapOf<String, V>()
    private val steps = mutableSetOf<Pair<String, String>>()

    @Synchronized
    fun befriend(x: String, y: String) {
        friends += x to y
        friends += y to x
    }

    /** What removing a friend does to the visits of the two. */
    @Synchronized
    fun part(x: String, y: String) {
        friends -= setOf(x to y, y to x)
        visits.values.removeAll { it.pair() == setOf(x, y) }
    }

    /** The first progress of either person: the visit starts and what the plan was made from is gone. */
    @Synchronized
    fun start(visitId: String) = visits.getValue(visitId).let { it.startedAt = now(); it.inputs.clear() }

    /** Changes what [user]'s phone sent, as another version of the app would. */
    @Synchronized
    fun tamper(visitId: String, user: String, change: (JsonObject) -> JsonObject) =
        visits.getValue(visitId).inputs.filterKeys { it.second == user }.values.forEach { it.data = change(it.data); it.rev++ }

    fun phone(user: String): Phone = Phone(user)

    private fun refuse(word: String): Nothing = throw TogetherException(TogetherFailure.Refused(word))

    private fun visit(id: String, user: String): V = visits[id]?.takeIf { it.isOf(user) } ?: refuse("no_visit")

    private fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atOffset(ZoneOffset.UTC).toLocalDate()

    @Synchronized
    private fun step(user: String, s: VisitStep) {
        if (s.friendId != null && user to s.friendId !in friends) refuse("not_friends")
        val pair = s.friendId?.let { setOf(user, it) } ?: visit(s.visitId, user).pair()
        if (user to s.id in steps) return
        s.time?.let { if (it.startsMs < now() - HOUR || it.startsMs > now() + 15 * 24 * HOUR) refuse("outside_two_weeks") }
        // An invite that nobody answered in time makes room for another visit of the two on its day.
        if (s.kind in listOf(StepKind.INVITE, StepKind.PROPOSE, StepKind.ACCEPT)) {
            visits.values.filter { it.id != s.visitId && it.pair() == pair && it.state == "open" && it.time.startsMs < now() - HOUR / 2 }.forEach { it.state = "closed"; it.askOpen = false }
        }
        when (s.kind) {
            StepKind.INVITE -> {
                if (visits.values.any { it.pair() == pair && it.state in LIVE && it.time.day == s.time!!.day }) refuse("visit_exists")
                visits[s.visitId] = V(s.visitId, user, s.friendId!!, s.time!!)
            }
            else -> {
                val v = visit(s.visitId, user)
                if (v.state !in LIVE) refuse("visit_closed")
                if (s.kind != StepKind.CLOSE && s.kind != StepKind.KEEP && v.startedAt != null) refuse("visit_started")
                when (s.kind) {
                    StepKind.PROPOSE -> {
                        if (s.terms != v.terms + 1) refuse("terms_changed")
                        if (visits.values.any { it !== v && v.state == "open" && it.state in LIVE && it.pair() == v.pair() && it.time.day == s.time!!.day }) refuse("visit_exists")
                        v.terms = s.terms!!
                        v.askedBy = user
                        v.askOpen = true
                        v.asked[v.terms] = s.time!!
                        if (v.state == "open") v.time = s.time!!
                        v.lastStart = maxOf(v.time.startsMs, s.time!!.startsMs)
                        v.inputs.keys.removeAll { it.first != v.terms && it.first != v.agreed }
                    }
                    StepKind.ACCEPT -> {
                        if (!v.askOpen || s.terms != v.terms || v.askedBy == user) refuse("terms_changed")
                        val t = v.asked.getValue(v.terms)
                        if (t.startsMs < now() - HOUR / 2) refuse("visit_passed")
                        if (visits.values.any { it !== v && it.state in LIVE && it.pair() == v.pair() && it.time.day == t.day }) refuse("visit_exists")
                        v.state = "agreed"
                        v.agreed = v.terms
                        v.askOpen = false
                        v.time = t
                        v.lastStart = t.startsMs
                        v.inputs.keys.removeAll { it.first != v.terms }
                    }
                    StepKind.KEEP -> {
                        if (v.state != "agreed" || !v.askOpen || s.terms != v.terms) refuse("terms_changed")
                        v.askOpen = false
                        v.lastStart = v.time.startsMs
                        v.inputs.keys.removeAll { it.first != v.agreed }
                    }
                    else -> {
                        v.state = "closed"
                        v.closedBy = user
                        v.askOpen = false
                        v.inputs.clear()
                    }
                }
            }
        }
        steps += user to s.id
        val terms = if (s.kind == StepKind.INVITE) 1 else s.terms.takeIf { s.kind != StepKind.CLOSE }
        visits.getValue(s.visitId).actions += VisitActionRow(s.id, user, s.kind.code, terms, s.time?.day, s.time?.startsMs, s.time?.minutes)
    }

    @Synchronized
    private fun input(user: String, visitId: String, terms: Int, data: JsonObject): Int {
        val v = visits[visitId]?.takeIf { it.isOf(user) && it.state in LIVE && it.startedAt == null && it.lastStart > now() - 24 * HOUR && terms in listOf(it.terms, it.agreed) } ?: refuse("visit_fixed")
        val old = v.inputs[terms to user]
        when {
            old == null -> v.inputs[terms to user] = Input(1, data)
            old.data != data -> { old.data = data; old.rev++ }
        }
        return v.inputs.getValue(terms to user).rev
    }

    @Synchronized
    private fun plan(user: String, visitId: String, p: VisitPlanRow) {
        val v = visit(visitId, user)
        if (v.state != "agreed" || v.startedAt != null) refuse("visit_fixed")
        if (p.version != (v.plan?.version ?: 0) + 1) refuse("plan_changed")
        if (p.terms != v.agreed || v.inputs[p.terms to v.inviter]?.rev != p.inviter_rev || v.inputs[p.terms to v.invitee]?.rev != p.invitee_rev) refuse("inputs_changed")
        v.plan = p.copy(user_id = user)
    }

    /** The visit while the two train. */
    private fun training(visitId: String, user: String, word: String): V {
        val v = visits[visitId]?.takeIf { it.isOf(user) } ?: refuse(word)
        if (v.state != "agreed" || v.time.startsMs < now() - 24 * HOUR) refuse("visit_closed")
        return v
    }

    @Synchronized
    private fun progress(user: String, visitId: String, p: Progress) {
        val v = training(visitId, user, "no_visit")
        if (v.startedAt == null) {
            v.startedAt = now()
            v.askOpen = false
            v.lastStart = v.time.startsMs
            v.inputs.clear()
        }
        if (p.state == GymState.DONE && v.progress.values.any { it.user_id != user && it.state == GymState.DONE.code }) {
            v.state = "done"
            v.progress.clear()
            v.changes.clear()
        } else {
            v.progress[user] = ProgressRow(user, p.state.code, p.exercise, p.set, p.sets, now())
        }
    }

    @Synchronized
    private fun change(user: String, visitId: String, changes: List<GymChange>) {
        val v = training(visitId, user, "visit_closed")
        changes.filter { v.changes[it.id]?.user_id != user }.forEach { v.changes[it.id] = ChangeRow(it.id, user, it.kind.code, it.from, it.to, null, now()) }
    }

    @Synchronized
    private fun answer(user: String, changeId: String, same: Boolean) {
        // Row level security shows a change to the two of the visit only; what is not there is not changed, and nobody is told.
        val v = visits.values.firstOrNull { it.isOf(user) && changeId in it.changes } ?: return
        val c = v.changes.getValue(changeId)
        if (c.user_id == user || c.answer != null) refuse("already_answered")
        v.changes[changeId] = c.copy(answer = if (same) "same" else "keep")
    }

    @Synchronized
    private fun gym(user: String, visitId: String): GymRow? =
        visits[visitId]?.takeIf { it.isOf(user) }?.let { v -> GymRow(v.state, v.progress.values.toList(), v.changes.values.toList()) }

    @Synchronized
    private fun read(user: String, sinceMs: Long): List<VisitRow> = visits.values.filter { it.isOf(user) && it.lastStart > sinceMs }.map { v ->
        VisitRow(
            v.id, v.inviter, v.invitee, v.state, v.terms, v.askedBy, v.askOpen, v.agreed, v.time.day, v.time.startsMs, v.time.minutes, v.startedAt, v.closedBy,
            v.actions.asReversed().toList(), // the server gives them in no order
            if (v.lastStart > now() - 24 * HOUR) v.inputs.map { (k, i) -> VisitInputRow(k.first, k.second, i.rev, i.data) } else emptyList(), listOfNotNull(v.plan),
        )
    }

    /**
     * The requests of one account's phone. Set [failure] to make them all fail, as without a connection, or [fails] for those of
     * one name, and [answersLost] for a connection that breaks after the server has done what was asked.
     */
    inner class Phone(val user: String) : VisitsRemote {
        var failure: TogetherFailure? = null
        val fails = mutableMapOf<String, TogetherFailure>()
        var answersLost = false
        var signedIn: String? = user

        /** When set, the next answer about the visits is on its way until this is completed. */
        var slow: CompletableDeferred<Unit>? = null

        /** The names of the requests, in order. */
        val calls = mutableListOf<String>()

        private fun <T> answer(name: String, value: () -> T): T {
            calls += name
            (fails[name] ?: failure)?.let { throw TogetherException(it) }
            return value().also { if (answersLost) throw TogetherException(TogetherFailure.Offline) }
        }

        override fun userId(): String? = signedIn
        override suspend fun visits(sinceMs: Long): List<VisitRow> = answer("visits") { read(user, sinceMs) }.also { slow?.also { slow = null }?.await() }
        override suspend fun step(step: VisitStep) = answer(step.kind.code) { this@FakeVisitServer.step(user, step) }
        override suspend fun sendInput(visitId: String, terms: Int, engineVersion: String, data: JsonObject): Int = answer("input") { input(user, visitId, terms, data) }
        override suspend fun sendPlan(visitId: String, engineVersion: String, plan: VisitPlanRow) = answer("plan") { plan(user, visitId, plan) }
        override suspend fun gym(visitId: String): GymRow? = answer("gym") { gym(user, visitId) }
        override suspend fun sendProgress(visitId: String, progress: Progress) = answer("progress") { progress(user, visitId, progress) }
        override suspend fun sendChanges(visitId: String, changes: List<GymChange>) = answer("change") { change(user, visitId, changes) }
        override suspend fun answer(changeId: String, same: Boolean) = answer("answer") { this@FakeVisitServer.answer(user, changeId, same) }
    }

    companion object {
        private const val HOUR = 3_600_000L
        private val LIVE = setOf("open", "agreed")

        /** [days] days after [nowMs] at that same time of day, on whole minutes. */
        fun time(nowMs: Long, days: Int, minutes: Int = 75): VisitTime = (nowMs / 60_000 * 60_000 + days * 24 * HOUR).let {
            VisitTime(Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate().toString(), it, minutes)
        }

        fun uuid(): String = UUID.randomUUID().toString()
    }
}
