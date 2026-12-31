package dev.fitnessapp.app.together

import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.planning.PlanningFacts
import dev.fitnessapp.app.uidet.OwnSession
import dev.fitnessapp.app.uidet.PlanUi
import dev.fitnessapp.app.uidet.SessionNames
import dev.fitnessapp.app.uidet.TodayVisit
import dev.fitnessapp.app.uidet.UiVisit
import dev.fitnessapp.data.together.Visit
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.LocalDate

/** A visit of today, for the card of the day (UX 28.5). [block] is what has come in its way since it was agreed. */
class DayVisit(val visit: Visit, val friend: String, private val title: String, private val plan: PlanUi?, val block: DayBlock?) {
    /** The challenge session that stays in it. */
    val slot: String? get() = visit.challenge?.takeIf { it.stays }?.slot
    val closed: Boolean get() = VisitDay(visit.time.date(PlanningFacts.ZONE), block).closed

    val planned: Boolean get() = visit.jointPlan() != null

    /** It is more than [minutes] too early to start, and the friend has not begun either. */
    fun early(now: Instant, minutes: Int): Boolean = !UiVisit.begun(visit) && now.isBefore(visit.time.start.minusSeconds(minutes * 60L))

    /** The same as the server has it now. */
    fun with(visit: Visit) = DayVisit(visit, friend, title, plan, block)

    /** What the card reads, at [now]; [status] tells why there is no plan. */
    fun facts(now: Instant, status: VisitSync.Status): TodayVisit = TodayVisit(
        friend, visit.time.start, visit.time.minutes, plan, title,
        note = if (plan == null) UiVisit.noPlan(visit, friend, now, running = false, status.working, status.offline) else null,
        stays = slot != null, started = UiVisit.begun(visit), closed = closed,
    )

    companion object {
        /** The agreed visits of [today] that the user has not trained yet, the earliest first. [names] are the friends' by id. */
        suspend fun all(c: AppContainer, visits: List<Visit>, names: Map<String, String>, today: LocalDate): List<DayVisit> =
            visits.filter { it.stands && it.time.date(PlanningFacts.ZONE) == today }.sortedWith(compareBy({ it.time.startsMs }, { it.id }))
                .filter { c.ownSession(it) != OwnSession.FINISHED }.map { v ->
                    val friend = names[v.friendId] ?: VisitSync.UNKNOWN
                    val block = try {
                        VisitDays.one(c, v.id, today).block
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null // the challenge could not be read, and Today says so
                    }
                    DayVisit(v, friend, SessionNames.ofVisit(c.visitSync.planned(v, friend)), PlanView.of(c, v, friend), block)
                }
    }
}
