package dev.fitnessapp.app.together

import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.pipeline.SideInput
import dev.fitnessapp.algo.pipeline.TogetherSides
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.planning.together.VisitInput
import dev.fitnessapp.algo.planning.weekplan.WeeklyPlanner
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.planning.PlanningFacts
import dev.fitnessapp.app.planning.SessionBuild
import dev.fitnessapp.app.planning.WeekPlans
import dev.fitnessapp.app.ui.challenges.ChallengeWeek
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * What the plan of a visit needs of this phone's user (ALGORITHMS_PLANNING 27.2), from the same facts as a session alone: the
 * targets, the recovery and the week as they will be at the start of the visit.
 */
object VisitSides {
    /**
     * The user's side of [visit] with their [wish]. [gym] holds the stations of the gym the two train in, null for the user's own;
     * [host] is the one who invited, whose gym it is.
     */
    suspend fun input(c: AppContainer, visit: PlannedVisit, wish: Set<String>, gym: Set<String>?, host: Boolean): VisitInput = withContext(Dispatchers.Default) {
        val now = c.clock.now()
        val date = visit.date(PlanningFacts.ZONE)
        val view = VisitView(visit.id, visit.copy(lane = null))
        val first = WeekPlans.thisWeek(c, now, view)
        val week = if (first.plan.isoWeek == Week.isoWeek(date)) first else WeekPlans.nextWeek(c, first, now, view)
        val facts = SessionBuild.facts(c, visit.start, visit.slot, weekPlan = week.plan, view = view).let { f -> if (gym == null) f else f.inGym(gym) }
        val item = week.plan.days.firstOrNull { it.date == date }?.items?.firstOrNull { if (visit.slot == null) it.key == visit.key else it.kind == WeeklyPlanner.KIND_ADDON && it.slot == visit.slot }

        val session = visit.slot?.let { slot ->
            val f = ChallengeWeek.project(c, c.challenges.folded(visit.enrollmentId!!), now, if (week === first) 0 else 1)
            c.challengeSessions.materialize(f, slot, date, visit.minutes)
        }
        val after = session?.addOnCapacityMin?.takeIf { session.addOnOffered }
        val params = c.params.fork()
        val side = TogetherSides.side(
            SideInput(
                // Which stations are busy at this hour is left out: the plan of two people weighs where they are together instead.
                requests = SessionType.entries.associateWith { SessionBuild.request(facts, it, visit.minutes.toDouble()).copy(busyStations = emptySet()) },
                known = c.catalog.doc.exercises.map { it.slug }.toSet(),
                done = c.db.setLogs().observeUsageSince("").first().mapNotNull { c.catalog.byId(it.exercise_id)?.slug }.toSet(),
                wish = wish, planned = item?.type?.let { SessionType.of(it).families.toSet() }.orEmpty(),
                block = session?.let { TogetherSides.block(it, c.catalogModel, params) }.orEmpty(),
                addOns = if (after == null) emptyMap() else SessionBuild.ADD_ON_TYPES.mapNotNull { t ->
                    SessionBuild.addOnRequest(c, facts, t, after.toDouble())?.let { t to it.copy(busyStations = emptySet()) }
                }.toMap(),
            ),
            c.catalogModel, params,
        )
        VisitInput(side, if (host) c.selection.stations() else null)
    }
}
