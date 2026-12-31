package dev.fitnessapp.app.together

import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.pipeline.JointRules
import dev.fitnessapp.algo.pipeline.SideInput
import dev.fitnessapp.algo.pipeline.TogetherSides
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.planning.together.VisitInput
import dev.fitnessapp.algo.planning.weekplan.WeekPlan
import dev.fitnessapp.algo.planning.weekplan.WeeklyPlanner
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.planning.PlanningFacts
import dev.fitnessapp.app.planning.SessionBuild
import dev.fitnessapp.app.planning.WeekPlans
import dev.fitnessapp.app.ui.challenges.ChallengeWeek
import dev.fitnessapp.app.ui.live.ChallengeConstraints
import dev.fitnessapp.data.db.entity.WorkoutSessionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Instant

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
        val (week, ahead) = week(c, visit, now)
        val facts = facts(c, visit, week).let { f -> if (gym == null) f else f.inGym(gym) }
        val item = week.days.firstOrNull { it.date == date }?.items?.firstOrNull { if (visit.slot == null) it.key == visit.key else it.kind == WeeklyPlanner.KIND_ADDON && it.slot == visit.slot }

        val session = visit.slot?.let { slot ->
            val f = ChallengeWeek.project(c, c.challenges.folded(visit.enrollmentId!!), now, ahead)
            c.challengeSessions.materialize(f, slot, date, visit.minutes)
        }
        val after = session?.addOnCapacityMin?.takeIf { session.addOnOffered }
        val params = c.params.fork()
        val side = TogetherSides.side(
            SideInput(
                // Which stations are busy at this hour is left out: the plan of two people weighs where they are together instead.
                requests = SessionType.entries.associateWith { SessionBuild.request(facts, it, visit.minutes.toDouble()).copy(busyStations = emptySet()) },
                known = known(c), done = done(c), wish = wish, planned = item?.type?.let { SessionType.of(it).families.toSet() }.orEmpty(),
                block = session?.let { TogetherSides.block(it, c.catalogModel, params) }.orEmpty(),
                addOns = if (after == null) emptyMap() else SessionBuild.ADD_ON_TYPES.mapNotNull { t ->
                    SessionBuild.addOnRequest(c, facts, t, after.toDouble())?.let { t to it.copy(busyStations = emptySet()) }
                }.toMap(),
            ),
            c.catalogModel, params,
        )
        VisitInput(side, if (host) c.selection.stations() else null)
    }

    /**
     * What the user may do for the sake of a friend in [session], which began with [day] as its word of the challenge: what a
     * plan made at that moment could use, so the sets since then do not count against a muscle.
     */
    suspend fun rules(c: AppContainer, session: WorkoutSessionEntity, day: ChallengeConstraints.Day?): JointRules {
        val at = session.started_at?.let(Instant::ofEpochMilli) ?: c.clock.now()
        return JointRules(known(c), done(c), PlanningFacts.readiness(c, at), day?.keptGroups.orEmpty(), c.catalogModel, c.params.fork())
    }

    private fun known(c: AppContainer): Set<String> = c.catalog.doc.exercises.map { it.slug }.toSet()

    private suspend fun done(c: AppContainer): Set<String> = c.db.setLogs().observeUsageSince("").first().mapNotNull { c.catalog.byId(it.exercise_id)?.slug }.toSet()

    /**
     * Why the user's own half of a joint plan has none of [parts], as an engine reason code per part, for the parts whose muscles
     * are all closed to them at that time (UX 28.6). For any other part the two only found no room.
     */
    suspend fun closed(c: AppContainer, visit: PlannedVisit, parts: List<String>): Map<String, String> = withContext(Dispatchers.Default) {
        if (parts.isEmpty()) return@withContext emptyMap()
        val facts = facts(c, visit, week(c, visit, c.clock.now()).first)
        val goals = facts.week.targets.groups
        parts.mapNotNull { part ->
            val type = SessionType.of(part)
            val req = (if (visit.slot == null) SessionBuild.request(facts, type, visit.minutes.toDouble()) else SessionBuild.addOnRequest(c, facts, type, visit.minutes.toDouble())) ?: return@mapNotNull null
            val why = SessionBuild.allocate(c, req).dropped.associate { it.group to it.reason }
            val codes = Groups.FAMILIES.getValue(part).filter { g -> goals[g]?.let { it.status != "skip" } == true }.map { g ->
                // After a challenge session the allocation does not even look at the groups that the challenge keeps for itself,
                // or for which it allows no exercise.
                val kept = req.addOn?.let { g in req.forbiddenGroups || g !in it.allowedGroups } == true
                why[g] ?: if (!kept) null else if (goals.getValue(g).status == "covered") COVERED else "PROTECT_REST"
            }
            codes.firstOrNull()?.takeIf { codes.all { it in CLOSED } }?.let { part to it }
        }.toMap()
    }

    /** The plan of the week of [visit] without its own sets, and how many weeks ahead that is. */
    private suspend fun week(c: AppContainer, visit: PlannedVisit, now: Instant): Pair<WeekPlan, Int> {
        val first = WeekPlans.thisWeek(c, now, view(visit))
        return if (first.plan.isoWeek == Week.isoWeek(visit.date(PlanningFacts.ZONE))) first.plan to 0 else WeekPlans.nextWeek(c, first, now, view(visit)).plan to 1
    }

    private suspend fun facts(c: AppContainer, visit: PlannedVisit, week: WeekPlan) = SessionBuild.facts(c, visit.start, visit.slot, weekPlan = week, view = view(visit))

    private fun view(visit: PlannedVisit) = VisitView(visit.id, visit.copy(lane = null))

    private const val COVERED = "COVERED_BY_CHALLENGE"
    private val CLOSED = setOf("RECOVERING", "PROTECT_REST", COVERED, "NO_ELIGIBLE_EXERCISE")
}
