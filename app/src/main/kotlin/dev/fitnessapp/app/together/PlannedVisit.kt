package dev.fitnessapp.app.together

import dev.fitnessapp.algo.core.calendar.Anchor
import dev.fitnessapp.algo.core.calendar.AnchorKind
import dev.fitnessapp.algo.core.calendar.Marker
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.planning.SessionTagRule
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.planning.together.Places
import dev.fitnessapp.algo.planning.together.TogetherLane
import dev.fitnessapp.algo.planning.together.TogetherPlan
import dev.fitnessapp.algo.planning.weekplan.FixedItem
import dev.fitnessapp.algo.planning.weekplan.PlanIt
import dev.fitnessapp.algo.planning.weekplan.PlanItem
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.planning.PlanningFacts
import dev.fitnessapp.app.uidet.OwnSession
import dev.fitnessapp.data.together.DayChoice
import dev.fitnessapp.data.together.Visit
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * An agreed gym visit with a friend as the user's own week reads it (D172). With [slot] a challenge session stays in it and
 * [lane] is what comes after that session; without one the visit is a general session. [lane] is the user's half of the joint
 * plan, null while there is none that this phone has checked.
 */
data class PlannedVisit(
    val id: String,
    /** The friend's name as the user knows it. */
    val friend: String,
    val start: Instant,
    val minutes: Int,
    val enrollmentId: String? = null,
    val slot: String? = null,
    val lane: TogetherLane? = null,
    /** What the app's own calendar event of the visit carries; only a general session has one. */
    val marker: Marker? = null,
) {
    /** Its key in the week plan, and the instance key of its anchor. */
    val key: String get() = KEY + id
    val end: Instant get() = start.plusSeconds(minutes * 60L)
    fun date(zone: ZoneId): LocalDate = Week.localDate(start, zone)

    /** The session type of the user's own exercises: the whole session, or the add-on after the challenge session. */
    val type: SessionType? get() = lane?.let { it.type ?: it.addOn }

    /** Whether [item] of the week plan is this visit or the challenge session that stays in it. */
    fun has(item: PlanItem): Boolean = item.key == key || (slot != null && item.slot == slot && item.kind == FixedItem.KIND_CHALLENGE)

    companion object {
        private const val KEY = "visit:"

        /** The visit behind the week plan item or anchor [key], null when it is something else. */
        fun idOf(key: String): String? = if (key.startsWith(KEY)) key.removePrefix(KEY) else null

        /**
         * The marker of the visit's event in [userId]'s calendar. It is made from the two ids, so that every phone of the account
         * finds the same event, also after a new install.
         */
        fun marker(visitId: String, userId: String, date: LocalDate): Marker =
            Marker(UUID.nameUUIDFromBytes("$KEY$visitId:$userId".toByteArray(Charsets.UTF_8)).toString(), PlanIt.slotKey(date))
    }
}

/** What the user chose about the challenge session of the day of this visit; null on a day without one. */
val Visit.challenge: DayChoice? get() = choice(time.date(PlanningFacts.ZONE))?.takeIf { it.slot != null }

/**
 * The joint plan that counts: this phone has checked it, and it is for what the user chose about their challenge session. A plan
 * with that session in it has no type of its own.
 */
fun Visit.jointPlan(): TogetherPlan? = checked?.read()?.takeIf { (lanes(it).first.type == null) == (challenge?.stays == true) }

/** What became of the user's own session of [v], while the session [active] is running. */
suspend fun AppContainer.ownSession(v: Visit, active: String? = null): OwnSession =
    when (v.own.session?.let { sessionRepository.session(it) }?.takeIf { it.deleted_at == null }?.status) {
        "finished" -> OwnSession.FINISHED
        "in_progress" -> OwnSession.RUNNING
        else -> if (active != null) OwnSession.OTHER else OwnSession.NONE
    }

/** The equipment that stands in one place, by which the engine tells how close two people are. */
fun AppContainer.stationTypes(): Set<String> = equipment.types.filter { it.category == "station" }.map { it.key }.toSortedSet()

fun AppContainer.places(): Places = Places(stationTypes(), catalogModel, defaultParams.fork())

/**
 * The week with one visit changed: with [visit] as it would be, or without it when [visit] is null. It is how a visit is planned
 * that nobody has agreed to yet, or whose plan is made again: a plan must not count its own sets as done already.
 */
class VisitView(val id: String, val visit: PlannedVisit? = null)

/** The user's half of a joint plan as an item of the week plan (ALGORITHMS_PLANNING 8.2, D172). */
object VisitItems {
    /** Null when a challenge session stays and nothing comes after it. [fs] are the fractional sets per group of the user's own exercises. */
    fun fixed(v: PlannedVisit, fs: Map<String, Double>, tagRules: List<SessionTagRule>, zone: ZoneId): FixedItem? {
        val lane = v.lane ?: return null
        val first = lane.steps.firstOrNull { it.key == null } ?: return null
        return FixedItem(
            key = v.key, kind = FixedItem.KIND_VISIT, date = v.date(zone), start = if (v.slot == null) v.start else v.start.plusSeconds(first.startS.toLong()), end = v.end,
            label = lane.label, slot = v.slot, heavyLowerFs = HEAVY_LOWER.sumOf { fs[it] ?: 0.0 }, tags = tagRules.filter { it.reached(fs) }.map { it.tag }, plannedType = v.type,
        )
    }

    /** The groups H6 counts for a heavy leg day. */
    private val HEAVY_LOWER = listOf("quads", "hamstrings", "glutes")
}

/** Puts visits among the calendar's anchors (D172), so that every planner sees them, also on a phone without a calendar. */
object VisitAnchors {
    private val GYM = setOf(AnchorKind.CHALLENGE_SESSION, AnchorKind.PLANNED_GYM)

    /**
     * [events], without those of the visits themselves, with [visits] in their place. A visit is the gym visit of its day, so the
     * other gym events of that day are left out, and so is the event of a challenge session that stays in it, wherever that is in
     * the calendar.
     */
    fun merge(events: List<Anchor>, visits: List<PlannedVisit>, zone: ZoneId): List<Anchor> {
        if (visits.isEmpty()) return events
        val dates = visits.map { it.date(zone) }.toSet()
        val sessions = visits.filter { it.slot != null }.map { Triple(it.enrollmentId, it.slot, Week.isoWeek(it.date(zone))) }.toSet()
        val kept = events.filterNot { a ->
            a.kind in GYM && (a.localDate in dates || Triple(a.enrollmentId, a.slot, Week.isoWeek(a.localDate)) in sessions)
        }
        return (kept + visits.map { anchor(it, zone) }).sortedWith(compareBy({ it.beginUtc }, { it.instanceKey }))
    }

    /** No marker: the time of a visit is changed with the friend and not by dragging it. */
    private fun anchor(v: PlannedVisit, zone: ZoneId) = Anchor(
        instanceKey = v.key, seriesKey = v.key, eventId = -1, calendarId = -1, beginUtc = v.start, endUtc = v.end, localDate = v.date(zone),
        startLocal = Week.localTime(v.start, zone), endLocal = Week.localTime(v.end, zone),
        kind = if (v.slot != null) AnchorKind.CHALLENGE_SESSION else AnchorKind.PLANNED_GYM, enrollmentId = v.enrollmentId, slot = v.slot,
        gymType = if (v.slot == null) v.type?.code else null, classifierVersion = "",
    )
}
