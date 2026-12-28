package dev.fitnessapp.algo.planning.weekplan

import dev.fitnessapp.algo.challenge.plan.Interval
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.selection.elig.Elig
import dev.fitnessapp.algo.selection.elig.EligContext
import dev.fitnessapp.algo.targets.GoalPresets
import dev.fitnessapp.algo.targets.Targets
import dev.fitnessapp.algo.targets.TargetsInput
import dev.fitnessapp.algo.testing.TestCatalog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.TreeMap

/** Planner inputs for the speed and equality tests of the week planner. */
object PlannerWeeks {
    val zone: ZoneId = ZoneId.of("Europe/Amsterdam")
    val presets: GoalPresets by lazy { GoalPresets.parse(TestCatalog.resource("presets/goal-presets-1.0.0.json")) }

    /** The stations of the one-tap Basic-Fit gym (D154). */
    val basicFit: Set<String> by lazy {
        Json.parseToJsonElement(TestCatalog.resource("presets/gym-basic-fit-1.0.0.json")).jsonObject.getValue("equipment").jsonArray
            .map { it.jsonObject.getValue("equipment_type").jsonPrimitive.content }.toSet()
    }

    /** The default training times (D75): weekdays 19:45-21:15, weekend days 09:00-16:00. */
    fun defaultWindows(monday: LocalDate): Map<LocalDate, List<Interval>> = (0L..6L).associate { i ->
        val d = monday.plusDays(i)
        val weekend = d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY
        val (a, b) = if (weekend) LocalTime.of(9, 0) to LocalTime.of(16, 0) else LocalTime.of(19, 45) to LocalTime.of(21, 15)
        d to listOf(Interval(Week.atLocal(d, a, zone), Week.atLocal(d, b, zone)))
    }

    fun availability(params: ParamView): GroupAvailability {
        val memo = TreeMap<String, Map<String, Boolean>>()
        return GroupAvailability { _, _, _ -> memo.getOrPut("") { Elig.groupAvailability(TestCatalog.catalog, EligContext(availableStations = basicFit), params) } }
    }

    /**
     * The planner's worst case on the phone: no challenge, the "balanced" goals, the Basic-Fit gym, the default training
     * times and a Monday morning, so all seven days are free and four visits give 162,681 plans.
     */
    fun worstCase(params: ParamView, maxVisits: Int = 4): WeekPlanInput {
        val monday = LocalDate.of(2026, 12, 28)
        return WeekPlanInput(
            isoWeek = Week.isoWeek(monday), monday = monday, zone = zone, now = Instant.parse("2026-12-28T08:00:00Z"),
            windows = defaultWindows(monday), busy = emptyList(), fixed = emptyList(),
            targets = Targets.compute(
                TargetsInput(
                    isoWeek = Week.isoWeek(monday), goals = presets.goals("balanced"), trainingAge = null, age = null, ownedGroups = emptyList(),
                    contractActive = false, challengeDeloadWeek = false, committed = emptyMap(), done = emptyMap(), trainedDates = emptyMap(), today = monday,
                ),
                params,
            ),
            done = emptyMap(), committed = emptyMap(), sessionsTraining = emptyMap(), doses = emptyList(), maxVisits = maxVisits,
            defaultSessionMin = 75.0, changeoverMin = 5.0, availability = availability(params),
        )
    }
}
