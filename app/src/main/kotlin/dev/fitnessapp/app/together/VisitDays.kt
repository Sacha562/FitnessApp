package dev.fitnessapp.app.together

import android.util.Log
import dev.fitnessapp.algo.challenge.enrollment.EnrollmentState
import dev.fitnessapp.algo.challenge.plan.ChallengeWeekPlan
import dev.fitnessapp.algo.challenge.plan.PlacedSession
import dev.fitnessapp.algo.core.calendar.AnchorKind
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.planning.PlanningFacts
import dev.fitnessapp.app.planning.TrainingWindows
import dev.fitnessapp.app.ui.challenges.ChallengeWeek
import dev.fitnessapp.data.challenge.FoldedEnrollment
import dev.fitnessapp.data.together.DayChoice
import dev.fitnessapp.data.together.Visit
import dev.fitnessapp.data.together.VisitTime
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.ceil

/** Why a day cannot be chosen for a visit (D171). */
sealed interface DayBlock {
    /** The challenge tests that day. */
    data object Test : DayBlock

    /** The rest day before the test. */
    data object RestBeforeTest : DayBlock

    /** The user already trains with [friend] that day. */
    data class Taken(val friend: String) : DayBlock
}

/** One day as it is for the user without the visit that is being planned (UX 28.3). */
data class VisitDay(
    val date: LocalDate,
    val block: DayBlock? = null,
    /** The challenge session of that day that is still to do, also when it is in that visit already; null when there is none. */
    val enrollmentId: String? = null,
    val slot: String? = null,
    /** When the user's own gym visit of that day starts, by the calendar or the challenge's plan. */
    val gymAt: LocalTime? = null,
    /** The start of the user's usual training time on that weekday; null for a day they do not train on. */
    val usual: LocalTime? = null,
) {
    /** The challenge session stays unless the user says otherwise. */
    fun choice(): DayChoice = DayChoice(enrollmentId, slot)

    /** The user should not train with anybody that day, also when it was agreed before the test moved there. */
    val closed: Boolean get() = block == DayBlock.Test || block == DayBlock.RestBeforeTest
}

/** What the user has on the days a visit can be on (D171). */
object VisitDays {
    private val ZONE = PlanningFacts.ZONE

    /** The days a visit can be on, and how long their challenge sessions take. [unread]: without the challenge, which could not be read. */
    class Ahead(val days: List<VisitDay>, val needs: Map<LocalDate, Int> = emptyMap(), val unread: Boolean = false)

    /** Today until the end of next week, without the visit [visitId] (null for a new one). */
    suspend fun ahead(c: AppContainer, visitId: String?): Ahead {
        val today = Week.localDate(c.clock.now(), ZONE)
        val last = Week.isoWeekStart(today).plusDays(13)
        val dates = generateSequence(today) { d -> d.plusDays(1).takeIf { !it.isAfter(last) } }.toList()
        return try {
            val days = days(c, visitId, dates)
            Ahead(days, days.mapNotNull { d -> minutes(c, d)?.let { d.date to it } }.toMap())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("VisitDays", "challenge not read", e)
            Ahead(days(c, visitId, dates, challenge = false), unread = true)
        }
    }

    suspend fun one(c: AppContainer, visitId: String?, date: LocalDate): VisitDay = days(c, visitId, listOf(date)).single()

    private suspend fun days(c: AppContainer, visitId: String?, dates: List<LocalDate>, challenge: Boolean = true): List<VisitDay> {
        val view = VisitView(visitId.orEmpty())
        val visit = if (challenge && visitId != null) c.visits.all().firstOrNull { it.id == visitId } else null
        val taken = c.calendar.visits(view).associateBy { it.date(ZONE) }
        val gym = c.calendar.anchors(view).filter { it.kind == AnchorKind.PLANNED_GYM || it.kind == AnchorKind.CHALLENGE_SESSION }.associateBy { it.localDate }
        val usual = TrainingWindows.effective(c.profiles.get()?.availability)
        val plans = dates.map { offset(c, it) }.distinct().associateWith { w -> if (challenge) plan(c, w, view) else null }
        return dates.map { d ->
            val (f, plan) = plans.getValue(offset(c, d)) ?: (null to null)
            val test = f?.def?.doc?.structure?.block?.testSlot
            val placed = plan?.sessions?.firstOrNull { it.date == d && it.source != "done" }
            val rest = plan?.blockedDays?.any { it.date == d && it.scope == "all_gym" } == true
            val session = placed?.takeIf { it.slot != test }
            val block = when {
                placed != null && placed.slot == test -> DayBlock.Test
                rest -> DayBlock.RestBeforeTest
                else -> taken[d]?.let { DayBlock.Taken(it.friend) }
            }
            // The planner suggests nothing that has to begin within the hour. What was agreed is still there then.
            val agreed = if (placed == null && block == null) visit?.let { agreed(c, it, d) } else null
            VisitDay(
                date = d, block = block,
                enrollmentId = if (session != null) f?.enrollment?.id else agreed?.enrollmentId, slot = if (session != null) session.slot else agreed?.slot,
                gymAt = gym[d]?.startLocal ?: session?.let { Week.localTime(it.interval.start, ZONE) }, usual = usual[TrainingWindows.DAYS[d.dayOfWeek.value - 1]]?.first,
            )
        }
    }

    /** What the user chose about the challenge session of [date] in [visit], while that session can still be done there; null without one. */
    private suspend fun agreed(c: AppContainer, visit: Visit, date: LocalDate): DayChoice? {
        val choice = visit.choice(date)?.takeIf { it.slot != null } ?: return null
        val time = listOfNotNull(visit.asked, visit.time).firstOrNull { it.date(ZONE) == date } ?: return null
        return choice.takeIf { still(c, visit.id, time, it) }
    }

    /** Whether the challenge session of [choice] can still be done in the visit at [time]. */
    private suspend fun still(c: AppContainer, visitId: String, time: VisitTime, choice: DayChoice): Boolean {
        val date = time.date(ZONE)
        val stays = VisitView(visitId, PlannedVisit(visitId, "", time.start, time.minutes, choice.enrollmentId, choice.slot))
        return enrollment(c)?.enrollment?.id == choice.enrollmentId &&
            plan(c, offset(c, date), stays)?.second?.sessions?.any { it.slot == choice.slot && it.date == date && it.source != "done" } == true
    }

    /** Where the challenge session [slot] goes when another session takes its place in the visit at [time]; null: it is left out that week. */
    suspend fun movesTo(c: AppContainer, visitId: String?, time: VisitTime, slot: String): PlacedSession? =
        plan(c, offset(c, time.date(ZONE)), VisitView(visitId.orEmpty(), PlannedVisit(visitId.orEmpty(), "", time.start, time.minutes)))
            ?.second?.sessions?.firstOrNull { it.slot == slot && it.source != "done" }

    /** How long the challenge session of [day] takes; a visit it stays in cannot be shorter. */
    suspend fun minutes(c: AppContainer, day: VisitDay): Int? {
        val slot = day.slot ?: return null
        val f = enrollment(c)?.takeIf { it.enrollment.id == day.enrollmentId } ?: return null
        val at = ChallengeWeek.project(c, f, c.clock.now(), offset(c, day.date))
        return runCatching { c.challengeSessions.materialize(at, slot, day.date) }.getOrNull()?.estMin?.let { ceil(it.toDouble()).toInt() }
    }

    /**
     * What the visit at [time] does with the challenge of its day, now that the week may look different from when the user chose
     * ([kept], null when this phone has never asked). The session that stays is kept while it is still to do; a session that the
     * calendar has on that day since then stays as well. The planner itself never puts one there, because the visit is that
     * day's gym visit.
     */
    suspend fun settle(c: AppContainer, visitId: String, time: VisitTime, kept: DayChoice?): DayChoice {
        val date = time.date(ZONE)
        if (kept == null) return one(c, visitId, date).choice()
        if (kept.other) return kept
        if (kept.slot == null) {
            val event = c.calendar.snapshot.value.otherEvents.firstOrNull { it.kind == AnchorKind.CHALLENGE_SESSION && it.localDate == date && it.slot != null }
            val day = if (event == null) null else one(c, visitId, date)
            return day?.takeIf { it.slot != null }?.choice() ?: kept
        }
        return if (still(c, visitId, time, kept)) kept else one(c, visitId, date).choice()
    }

    /** Weeks between today's and [date]'s. */
    private fun offset(c: AppContainer, date: LocalDate): Int =
        ChronoUnit.WEEKS.between(Week.isoWeekStart(Week.localDate(c.clock.now(), ZONE)), Week.isoWeekStart(date)).toInt()

    private suspend fun enrollment(c: AppContainer): FoldedEnrollment? =
        c.challenges.open().firstOrNull()?.let { c.challenges.folded(it.id) }?.takeIf { it.state.status == EnrollmentState.ACTIVE }

    /** The active challenge as it will stand in the week [offset] ahead, and its plan for that week. */
    private suspend fun plan(c: AppContainer, offset: Int, view: VisitView): Pair<FoldedEnrollment, ChallengeWeekPlan>? {
        val f = enrollment(c) ?: return null
        val now = c.clock.now()
        val at = ChallengeWeek.project(c, f, now, offset)
        return at to ChallengeWeek.plan(c, at, c.challengeFacts.facts(at.def, at.state), now, offset, view).second
    }
}
