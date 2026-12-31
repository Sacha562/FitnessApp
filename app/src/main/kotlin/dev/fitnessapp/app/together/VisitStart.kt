package dev.fitnessapp.app.together

import dev.fitnessapp.algo.planning.together.TogetherLane
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.ui.today.PreSession
import dev.fitnessapp.data.repo.BuiltItem
import dev.fitnessapp.data.together.JointPlan
import dev.fitnessapp.data.together.Visit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Starting the user's session of a visit with a friend (D172, D174). What starts is the plan the user sees: nothing is planned
 * again then. But the friend may have changed something a moment ago, and what the user may train may have changed since the plan
 * was made, so both are looked at before anything starts. A start goes on to its end when the user leaves the page, and the
 * session belongs to the visit before anything else is written for it.
 */
object VisitStart {
    /** The visit as the server has it now, or null when that is something else than [shown], which the user has in front of them. */
    suspend fun look(c: AppContainer, shown: DayVisit): DayVisit? {
        val now = c.visitSync.latest(shown.visit.id, c.platformConfig.togetherStartWaitMs)
        if (now != null && key(now) == key(shown.visit)) return shown.with(now)
        c.visitSync.request(0)
        return null
    }

    /** What the user starts: when, which plan, and what they chose about their challenge session. */
    private fun key(v: Visit): List<Any?> = listOf(v.stands, v.time, v.current?.from, v.current?.version, v.checked?.version, v.challenge)

    const val CHANGED = "The visit has just changed. Look at it before you start."

    /**
     * Why the user may not do their half of the plan of [d] any more, by the facts of this moment; null when they may, or when
     * there is no plan to keep to. Such a plan does not count for them from now on.
     */
    suspend fun refusal(c: AppContainer, d: DayVisit): String? {
        val v = d.visit
        if (v.jointPlan() == null || c.visitSync.allowed(v)) return null
        c.visitSync.refuse(v)
        return "The plan with ${d.friend} does not suit you any more. " + if (v.startedMs == null) "A new one is on its way." else "You can start a session of your own."
    }

    /** The user's half of the plan as a session of its own; for a visit in which no challenge session stays. */
    suspend fun session(c: AppContainer, v: Visit): String = withContext(NonCancellable) {
        val (plan, lane) = half(v)
        val (sessionId, blockId) = c.sessionRepository.startBuilt(c.params, items(c, lane), lane.type!!.families, v.time.minutes, "calendar")
        c.visitSync.started(v.id, sessionId)
        c.sessionPlans.recordVisit(sessionId, blockId, v.id, plan, lane, v.time.minutes, c.defaultParams.fork())
        sessionId
    }

    /**
     * Makes the challenge session [sessionId] the user's session of [v]. What both planned to do after it becomes its add-on; false
     * when there is no plan, so that the add-on of a session alone still has to be found.
     */
    suspend fun challenge(c: AppContainer, v: Visit, sessionId: String): Boolean = withContext(NonCancellable) {
        c.visitSync.started(v.id, sessionId)
        val planned = v.jointPlan() != null
        if (planned) {
            val (plan, lane) = half(v)
            val items = items(c, lane)
            if (items.isNotEmpty()) {
                val minutes = v.time.minutes - ((lane.steps.first { it.key == null }.startS) / 60.0).toInt()
                val blockId = c.sessionRepository.addAddOnBlock(sessionId, items, minutes)
                c.sessionPlans.recordVisit(sessionId, blockId, v.id, plan, lane, minutes, c.defaultParams.fork())
            }
        }
        planned
    }

    private fun half(v: Visit): Pair<JointPlan, TogetherLane> = v.checked!! to v.lanes(v.jointPlan()!!).first

    private fun items(c: AppContainer, lane: TogetherLane): List<BuiltItem> =
        lane.steps.filter { it.key == null }.mapNotNull { s -> s.slug?.let { c.catalog.bySlug(it) }?.let { BuiltItem(it, s.sets) } }

    /** The direct sets per group the user is about to do, which decide what the sheet before the start asks (UX 16.3). */
    suspend fun plannedFs(c: AppContainer, v: Visit): Map<String, Double> = withContext(Dispatchers.Default) {
        val lane = v.jointPlan()?.let { v.lanes(it).first } ?: return@withContext emptyMap()
        PreSession.plannedFsOf(c, lane.steps.filter { it.key == null }.mapNotNull { s -> s.slug?.let { it to s.sets } })
    }
}
