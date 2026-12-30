package dev.fitnessapp.app.ui.today

import dev.fitnessapp.app.ui.together.PlanCases
import dev.fitnessapp.app.uidet.TodayVisit

/** Visits with Sanne on the days of [TodayCases]: Thursday 7 January at 18:00, and Friday with session A at 19:45. */
internal object VisitDays {
    val free = TodayVisit("Sanne", TodayCases.at(3, "18:00"), 75, PlanCases.free("2027-01-07T18:00"), "Legs + push")
    val stays = TodayVisit("Sanne", TodayCases.at(4, "19:45"), 90, PlanCases.stays("2027-01-08T19:45"), "Session A", stays = true)
    val noPlan = free.copy(plan = null, title = "Gym", note = "The plan follows as soon as the phone of Sanne is online.")
}
