package dev.fitnessapp.app.ui.equipment

import dev.fitnessapp.algo.core.calendar.OpeningHours
import dev.fitnessapp.app.calendar.CalendarSync
import dev.fitnessapp.app.planning.WeekPlans
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalTime

/**
 * D154: a gym without opening hours (`{}`: the Basic-Fit preset and every new gym) means no restriction, never closed,
 * for both readers of `gyms.opening_hours`: the week planner's windows and the calendar slot matcher's hours evidence.
 */
class EmptyGymHoursTest {
    private val ownerHours =
        """{"mon":[["07:00","22:30"]],"tue":[["07:00","22:30"]],"wed":[["07:00","22:30"]],"thu":[["07:00","22:30"]],"fri":[["07:00","22:30"]],"sat":[["09:00","16:00"]],"sun":[["09:00","16:00"]]}"""
    private val evening = LocalTime.of(19, 45) to LocalTime.of(21, 15)

    @Test
    fun `the week planner keeps every window when no hours are known`() {
        WeekPlans.days("{}") shouldBe emptyMap()
        WeekPlans.days(null) shouldBe emptyMap()
        WeekPlans.intersect(evening, WeekPlans.days("{}")["mon"]) shouldBe evening
        val sunday = LocalTime.of(8, 0) to LocalTime.of(18, 0)
        WeekPlans.intersect(sunday, WeekPlans.days(ownerHours)["sun"]) shouldBe (LocalTime.of(9, 0) to LocalTime.of(16, 0))
    }

    @Test
    fun `the calendar counts every start as within hours when no hours are known`() {
        val allDay = (1..7).map { OpeningHours(it, 0, 24 * 60) }
        CalendarSync.openingHours("{}") shouldBe allDay
        CalendarSync.openingHours(null) shouldBe allDay
        CalendarSync.openingHours("not json") shouldBe allDay
    }

    @Test
    fun `known hours still narrow, and a day without hours stays open`() {
        val owner = CalendarSync.openingHours(ownerHours)
        owner.first() shouldBe OpeningHours(1, 7 * 60, 22 * 60 + 30)
        owner.last() shouldBe OpeningHours(7, 9 * 60, 16 * 60)
        val weekdaysOnly = CalendarSync.openingHours("""{"mon":[["07:00","22:30"]]}""")
        weekdaysOnly.first() shouldBe OpeningHours(1, 7 * 60, 22 * 60 + 30)
        weekdaysOnly.drop(1).all { it.openMin == 0 && it.closeMin == 24 * 60 } shouldBe true
    }
}
