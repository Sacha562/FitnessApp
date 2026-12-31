package dev.fitnessapp.data.together

import androidx.room.withTransaction
import dev.fitnessapp.algo.EngineVersion
import dev.fitnessapp.algo.planning.together.TogetherJson
import dev.fitnessapp.algo.planning.together.TogetherPlan
import dev.fitnessapp.algo.planning.together.VisitInput
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.db.local.VisitEntity
import dev.fitnessapp.data.remote.FitnessJson
import dev.fitnessapp.data.repo.WriteContext
import dev.fitnessapp.data.sync.SyncScheduler
import dev.fitnessapp.data.telemetry.EventDraft
import dev.fitnessapp.data.telemetry.TelemetryWriter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.temporal.ChronoUnit

/**
 * Gym visits with friends (D171): the steps to agree on one, and the phone's copy of the account's visits. Every function that
 * asks the server throws [TogetherException] when that does not work. What a visit does to the week and the calendar is not
 * here but in the app.
 */
class VisitsRepository(
    private val db: FitnessDatabase,
    private val remote: VisitsRemote,
    private val telemetry: TelemetryWriter,
    private val ctx: WriteContext,
    private val scheduler: SyncScheduler,
) {
    private val sending = Mutex()

    /** The visits of the last days and those ahead, by start time. */
    fun observe(): Flow<List<Visit>> = db.visits().observe().map { rows -> rows.mapNotNull(::read) }.distinctUntilChanged()

    suspend fun all(): List<Visit> = db.visits().all().mapNotNull(::read)

    /** Reads the account's visits from the server and keeps them; gives them with what their plans are made from. */
    suspend fun refresh(): List<LiveVisit> = refresh(null, null)

    /**
     * Takes one step and reads what is true afterwards. [own] is what the user chose with it. A step the server refuses is
     * followed by a read as well, so that the phone shows why; the refusal is thrown.
     */
    suspend fun step(step: VisitStep, own: OwnPart? = null): List<LiveVisit> {
        val refused = try {
            remote.step(step)
            null
        } catch (e: TogetherException) {
            if (e.failure !is TogetherFailure.Refused) throw e
            e
        }
        val read = runCatching { refresh(step.visitId, own.takeIf { refused == null }) }
        event(step, own, (refused?.failure as? TogetherFailure.Refused)?.code ?: "ok")
        if (refused != null) throw refused
        return read.getOrThrow()
    }

    /** Changes what the user chose for a visit; null when the phone does not have it. */
    suspend fun setOwn(visitId: String, change: (OwnPart) -> OwnPart): Visit? = db.withTransaction {
        val visit = db.visits().byId(visitId)?.let(::read) ?: return@withTransaction null
        visit.copy(own = change(visit.own)).also { if (it != visit) db.visits().upsert(listOf(entity(it))) }
    }

    /** Sends what the plan for [terms] needs of this user; [live] with it. */
    suspend fun sendInput(live: LiveVisit, terms: Int, input: VisitInput): LiveVisit {
        val data = TogetherJson.encode(input)
        val rev = remote.sendInput(live.visit.id, terms, EngineVersion.ENGINE_VERSION, data)
        return live.copy(inputs = live.inputs.withMine(terms, rev, data))
    }

    /** Sends [plan], made here from the inputs [inviterRev] and [inviteeRev], as the next version and keeps it. */
    suspend fun sendPlan(visit: Visit, terms: Int, inviterRev: Int, inviteeRev: Int, plan: TogetherPlan): Visit {
        val made = JointPlan((visit.plan?.version ?: 0) + 1, terms, inviterRev, inviteeRev, madeHere = true, plan = TogetherJson.encode(plan))
        val owner = ctx.requireUser()
        remote.sendPlan(visit.id, EngineVersion.ENGINE_VERSION, VisitPlanRow(made.version, owner, terms, inviterRev, inviteeRev, made.plan))
        return db.withTransaction {
            val now = db.visits().byId(visit.id)?.let(::read)
            if (now != null && ctx.userId() == owner) now.copy(plan = made).also { db.visits().upsert(listOf(entity(it))) } else visit.copy(plan = made)
        }
    }

    /** Where the friend is in the gym now. A visit that is gone is over. */
    suspend fun friendNow(visitId: String): FriendNow {
        val me = ctx.requireUser()
        val row = remote.gym(visitId) ?: return FriendNow(null, null, emptyList(), emptySet(), emptySet(), over = true)
        val theirs = row.visit_progress.firstOrNull { it.user_id != me }
        val state = theirs?.let { GymState.of(it.state) }
        val (mine, changed) = row.visit_changes.partition { it.user_id == me }
        return FriendNow(
            progress = state?.let { Progress(it, theirs.exercise, theirs.set_no, theirs.set_count) }, sinceMs = theirs?.updated_at,
            changes = changed.sortedWith(compareBy({ it.created_at }, { it.id }))
                .mapNotNull { r -> ChangeKind.entries.firstOrNull { it.code == r.kind }?.let { GymChange(r.id, it, r.from_exercise, r.to_exercise) } },
            open = changed.filter { it.answer == null }.map { it.id }.toSet(), arrived = mine.map { it.id }.toSet(),
            over = STATES[row.state] != VisitState.AGREED,
        )
    }

    /** One at a time, so that a state that took long to send never arrives after the one that followed it. */
    suspend fun sendProgress(visitId: String, progress: Progress) = sending.withLock { remote.sendProgress(visitId, progress) }

    /** Tells the friend about [changes] that do not follow from each other; they arrive together. */
    suspend fun sendChanges(visitId: String, changes: List<GymChange>) = remote.sendChanges(visitId, changes)

    /**
     * Answers [change] of the friend's. [offered] is what this user could do instead: the `same` as the friend, something
     * `beside` them, or `none`, which answers without a question.
     */
    suspend fun answer(change: GymChange, same: Boolean, offered: String) {
        try {
            remote.answer(change.id, same)
        } catch (e: TogetherException) {
            // Answered before, and only the server's answer got lost.
            if ((e.failure as? TogetherFailure.Refused)?.code != "already_answered") throw e
        }
        write("visit_change_answered", mapOf("kind" to JsonPrimitive(change.kind.code), "offered" to JsonPrimitive(offered), "answer" to JsonPrimitive(if (same) "same" else "keep")), GYM_SCREEN)
    }

    /** Logs that the week now counts with the plan [version] of a visit (`visit_planned`). */
    suspend fun planned(visit: Visit, version: Int, plan: TogetherPlan) {
        val time = plan.seconds.values.sum()
        val mine = visit.lanes(plan).first
        write(
            "visit_planned",
            mapOf(
                "version" to JsonPrimitive(version), "made_here" to JsonPrimitive(visit.plan?.madeHere == true), "minutes" to JsonPrimitive(plan.minutes), "value" to JsonPrimitive(mine.value),
                "left_out" to JsonArray(mine.leftOut.map(::JsonPrimitive)),
            ) + if (time <= 0.0) emptyMap() else plan.seconds.entries.associate { (c, s) -> c.code to JsonPrimitive(Math.round(100.0 * s / time)) },
        )
    }

    private suspend fun refresh(ownId: String?, own: OwnPart?): List<LiveVisit> {
        val owner = ctx.userId()
        val rows = remote.visits(ctx.nowMs() - KEEP_MS)
        return db.withTransaction {
            // The answer for an account that left this phone in the meantime is not the next one's.
            if (owner == null || ctx.userId() != owner || remote.userId() != owner) return@withTransaction emptyList()
            val old = db.visits().all().mapNotNull(::read).associateBy { it.id }
            val live = rows.sortedWith(compareBy({ it.starts_at }, { it.id })).map { r ->
                val inputs = VisitInputs(owner, r.visit_inputs)
                LiveVisit(visit(r, inputs, owner, own.takeIf { r.id == ownId } ?: old[r.id]?.own), inputs)
            }
            db.visits().replaceAll(live.map { entity(it.visit) })
            live
        }
    }

    private fun visit(r: VisitRow, inputs: VisitInputs, me: String, own: OwnPart?): Visit {
        fun who(id: String) = if (id == me) Who.ME else Who.FRIEND
        fun terms(no: Int?) = r.visit_actions.firstOrNull { it.terms == no && it.kind in PROPOSALS }?.let { a -> VisitTime(a.day ?: r.day, a.starts_at ?: r.starts_at, a.minutes ?: r.minutes) }
        val time = VisitTime(r.day, r.starts_at, r.minutes)
        val asked = if (r.ask_open) terms(r.terms) ?: time else null
        val theirs = inputs.theirs(r.terms) ?: inputs.theirs(r.agreed_terms)
        val plan = r.visit_plans.maxByOrNull { it.version }?.let { JointPlan(it.version, it.terms, it.inviter_rev, it.invitee_rev, it.user_id == me, it.plan) }
        return Visit(
            id = r.id, friendId = if (r.inviter_id == me) r.invitee_id else r.inviter_id, invited = r.inviter_id == me,
            state = STATES[r.state] ?: VisitState.CLOSED, terms = r.terms, time = time, agreedTerms = r.agreed_terms, asked = asked, askedBy = who(r.asked_by),
            before = when {
                asked == null -> null
                r.agreed_terms != null -> time
                else -> terms(r.terms - 1)
            },
            startedMs = r.started_at, closedBy = r.closed_by?.let(::who),
            last = r.visit_actions.maxWithOrNull(ORDER)?.let { a -> StepKind.entries.firstOrNull { it.code == a.kind }?.let { LastStep(a.id, it, who(a.user_id)) } },
            friendWish = theirs?.read()?.side?.wish.orEmpty(), plan = plan,
            needsUpdate = (theirs != null && theirs.read() == null) || (plan != null && plan.read() == null),
            // After a new install the user's wish comes back with what their other install sent.
            own = own ?: OwnPart(wish = (inputs.mine(r.terms) ?: inputs.mine(r.agreed_terms))?.read()?.side?.wish.orEmpty()),
        )
    }

    private fun read(row: VisitEntity): Visit? = runCatching { FitnessJson.decodeFromString(Visit.serializer(), row.doc) }.getOrNull()

    private fun entity(v: Visit) = VisitEntity(v.id, v.friendId, v.time.startsMs, FitnessJson.encodeToString(Visit.serializer(), v))

    private suspend fun event(step: VisitStep, own: OwnPart?, result: String) {
        val zone = ctx.zone()
        val time = step.time ?: db.visits().byId(step.visitId)?.let(::read)?.let { it.asked ?: it.time }
        val mine = own ?: db.visits().byId(step.visitId)?.let(::read)?.own
        write(
            "visit_step",
            buildMap<String, JsonElement> {
                put("step", JsonPrimitive(step.kind.code))
                put("result", JsonPrimitive(result))
                if (time != null) {
                    put("days_ahead", JsonPrimitive(ChronoUnit.DAYS.between(java.time.Instant.ofEpochMilli(ctx.nowMs()).atZone(zone).toLocalDate(), time.date(zone))))
                    put("minutes", JsonPrimitive(time.minutes))
                }
                if (mine != null) {
                    val day = time?.let { mine.days[it.date(zone).toString()] }
                    put("wish", JsonArray(mine.wish.sorted().map(::JsonPrimitive)))
                    put("challenge", JsonPrimitive(if (day?.slot == null) "none" else if (day.other) "other" else "stays"))
                }
            },
        )
    }

    private suspend fun write(type: String, payload: Map<String, JsonElement>, screen: String = SCREEN) {
        db.withTransaction { telemetry.write(EventDraft(type = type, entityType = "none", screen = screen, payload = payload)) }
        scheduler.request()
    }

    private companion object {
        const val SCREEN = "together.invite"
        const val GYM_SCREEN = "session.live"

        /** How long a visit stays on the phone after its start time. */
        const val KEEP_MS = 2 * 24 * 3_600_000L
        val PROPOSALS = setOf(StepKind.INVITE.code, StepKind.PROPOSE.code)

        /** The order in which the server took the steps of a visit: nothing follows a close, and an answer follows the terms it is about. */
        val ORDER = compareBy<VisitActionRow>({ it.kind == StepKind.CLOSE.code }, { it.terms }, { it.kind !in PROPOSALS })
        val STATES = mapOf("open" to VisitState.OPEN, "agreed" to VisitState.AGREED, "closed" to VisitState.CLOSED, "done" to VisitState.DONE)
    }
}
