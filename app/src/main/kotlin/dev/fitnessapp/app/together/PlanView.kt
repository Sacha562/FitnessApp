package dev.fitnessapp.app.together

import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.planning.PlanningFacts
import dev.fitnessapp.app.uidet.PlanFacts
import dev.fitnessapp.app.uidet.PlanUi
import dev.fitnessapp.app.uidet.UiPlan
import dev.fitnessapp.data.together.Visit

/** The joint plan of a visit in the words of the screens (UX 28.5, 28.6), with the names that this phone knows. */
object PlanView {
    /** Null while there is no plan that counts. [closed] says why a part of the user's wish is not in it (`VisitSides.closed`). */
    fun of(c: AppContainer, v: Visit, friend: String, closed: Map<String, String> = emptyMap()): PlanUi? {
        val plan = v.jointPlan() ?: return null
        val (mine, theirs) = v.lanes(plan)
        return UiPlan.of(PlanFacts(friend, mine, theirs, plan.seconds, v.time.start, PlanningFacts.ZONE, c.places(), { c.catalog.bySlug(it)?.nameEn }, c::stationName, closed))
    }
}

fun AppContainer.stationName(key: String): String? = equipment.types.firstOrNull { it.key == key }?.labelEn
