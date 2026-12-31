package dev.fitnessapp.data.together

import dev.fitnessapp.algo.planning.together.TogetherJson
import dev.fitnessapp.algo.planning.together.TogetherLane
import dev.fitnessapp.algo.planning.together.TogetherPlan
import dev.fitnessapp.algo.planning.together.VisitInput
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** When two people train together and for how long. [day] is the date where the one who asked was. */
@Serializable
data class VisitTime(val day: String, val startsMs: Long, val minutes: Int) {
    val start: Instant get() = Instant.ofEpochMilli(startsMs)
    val end: Instant get() = Instant.ofEpochMilli(startsMs + minutes * 60_000L)

    fun date(zone: ZoneId): LocalDate = start.atZone(zone).toLocalDate()
}

@Serializable
enum class VisitState {
    /** Nothing is agreed yet. */
    @SerialName("open") OPEN,
    @SerialName("agreed") AGREED,

    /** Declined, cancelled, or not answered in time. */
    @SerialName("closed") CLOSED,

    /** Both have finished. */
    @SerialName("done") DONE,
}

/** Who did something: this user or the friend. */
@Serializable
enum class Who { @SerialName("me") ME, @SerialName("friend") FRIEND }

/** The step after which a visit stands as it does. */
@Serializable
data class LastStep(val id: String, val kind: StepKind, val by: Who)

/** The latest joint plan, for the terms it was made for and from which version of each person's input. */
@Serializable
data class JointPlan(val version: Int, val terms: Int, val inviterRev: Int, val inviteeRev: Int, val madeHere: Boolean, val plan: JsonObject) {
    /** What it was made from: the terms and each person's input. */
    val from: String get() = from(terms, inviterRev, inviteeRev)

    /** The plan, or null when a newer version of the app made it in a form this one does not know. */
    fun read(): TogetherPlan? = runCatching { TogetherJson.plan(plan) }.getOrNull()

    companion object {
        fun from(terms: Int, inviterRev: Int, inviteeRev: Int): String = "$terms/$inviterRev/$inviteeRev"
    }
}

/**
 * What a visit does with the user's challenge on one day (D171): [slot] is the challenge session of that day, null when there is
 * none. It stays in the visit, or with [other] another session takes its place.
 */
@Serializable
data class DayChoice(val enrollmentId: String? = null, val slot: String? = null, val other: Boolean = false) {
    val stays: Boolean get() = slot != null && !other
}

/**
 * How much the two would do together if the user chose otherwise about their challenge session (D172): whole minutes in which they
 * are [together] and [near], of the [total] in which both train; all 0 when nothing would suit both. It belongs to the plan made
 * from the same facts, [from].
 */
@Serializable
data class OtherChoice(val from: String, val together: Int = 0, val near: Int = 0, val total: Int = 0)

/** What only this phone keeps of a visit: the user's own choices, and what the app did with it here. */
@Serializable
data class OwnPart(
    /** The parts the user would like: "LEGS", "PUSH", "PULL", "CORE". */
    val wish: Set<String> = emptySet(),

    /** The choice per date (`2026-12-31`): a change that waits for an answer can be on another day than the agreed visit. */
    val days: Map<String, DayChoice> = emptyMap(),

    /** The version of the joint plan that passed this phone's check for its own user. Only that one is used. */
    val used: Int? = null,

    /** The version that did not pass it any more: it is not looked at again. */
    val refused: Int? = null,

    /** What this phone last made a plan from, so that it does not make the same one again when the friend's phone replaced it. */
    val madeFrom: String? = null,

    /** That try gave nothing that suits both. */
    val noPlan: Boolean = false,

    val otherChoice: OtherChoice? = null,

    /** What the calendar was last written for: the agreed terms and the kind of session. */
    val event: String? = null,

    /** The user has seen how it ended. */
    val seen: Boolean = false,

    /** The user's own workout session of this visit, once they started one. */
    val session: String? = null,

    /** The friend has been told that the user is done. */
    val doneSent: Boolean = false,

    /** The friend's step that the user knows of, from a notification or because they looked at the visit after it (D173). */
    val told: String? = null,
)

/**
 * A gym visit with a friend as this phone knows it (D171): the server's rows seen from this user's side, with [own] choices.
 * The phone keeps this copy, so that an agreed visit and its plan are there without a connection.
 */
@Serializable
data class Visit(
    val id: String,
    val friendId: String,

    /** This user sent the invite, and is person `a` in the joint plan. */
    val invited: Boolean,
    val state: VisitState,

    /** The number of the latest terms. */
    val terms: Int,

    /** The agreed terms, or the latest ones while nothing is agreed. */
    val time: VisitTime,
    val agreedTerms: Int? = null,

    /** The terms that wait for an answer; null when nothing does. */
    val asked: VisitTime? = null,
    val askedBy: Who = Who.ME,

    /** What [asked] would replace: the agreed terms, or what the other person proposed last; null when it answers nothing. */
    val before: VisitTime? = null,
    val startedMs: Long? = null,
    val closedBy: Who? = null,
    val last: LastStep? = null,
    val friendWish: Set<String> = emptySet(),
    val plan: JointPlan? = null,

    /** The friend's app sent something this version cannot read. */
    val needsUpdate: Boolean = false,
    val own: OwnPart = OwnPart(),
) {
    /** Agreed and not over: it takes its place in the week. */
    val stands: Boolean get() = state == VisitState.AGREED

    /** The plan of the agreed terms. */
    val current: JointPlan? get() = plan?.takeIf { stands && it.terms == agreedTerms }

    /** [current] once this phone has checked it. */
    val checked: JointPlan? get() = current?.takeIf { it.version == own.used }

    fun choice(date: LocalDate): DayChoice? = own.days[date.toString()]

    /** The user's own session of [p] and the friend's. */
    fun lanes(p: TogetherPlan): Pair<TogetherLane, TogetherLane> = if (invited) p.a to p.b else p.b to p.a

    /** The state at [nowMs]: an invite nobody answered until half an hour after its start is over, also before the server says so. */
    fun stateAt(nowMs: Long): VisitState = if (state == VisitState.OPEN && nowMs > time.startsMs + ANSWER_UNTIL_MS) VisitState.CLOSED else state

    /** [asked] while somebody can still say yes to it: until half an hour after the start it asks for. */
    fun asking(nowMs: Long): VisitTime? = asked?.takeIf { startedMs == null && nowMs <= it.startsMs + ANSWER_UNTIL_MS && stateAt(nowMs) != VisitState.CLOSED }

    companion object {
        /** `visit_passed` of the server (DATA_MODEL 9.10.2). */
        const val ANSWER_UNTIL_MS = 30 * 60_000L
    }
}

/**
 * What both phones sent for the plan of a visit, per terms. It holds the friend's needs and likes: it is used to make the plan
 * and is never kept on this phone.
 */
data class VisitInputs(private val me: String, private val rows: List<VisitInputRow>) {
    fun mine(terms: Int?): VisitInputRow? = rows.firstOrNull { it.terms == terms && it.user_id == me }
    fun theirs(terms: Int?): VisitInputRow? = rows.firstOrNull { it.terms == terms && it.user_id != me }

    fun withMine(terms: Int, rev: Int, data: JsonObject): VisitInputs =
        copy(rows = rows.filterNot { it.terms == terms && it.user_id == me } + VisitInputRow(terms, me, rev, data))
}

data class LiveVisit(val visit: Visit, val inputs: VisitInputs)

/** The document, or null when it is of a version this app does not know. */
fun VisitInputRow.read(): VisitInput? = runCatching { TogetherJson.input(data) }.getOrNull()
