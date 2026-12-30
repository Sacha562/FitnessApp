package dev.fitnessapp.algo.planning.weekplan

import dev.fitnessapp.algo.accounting.readiness.Dose
import dev.fitnessapp.algo.challenge.contract.GapRule
import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.planning.SessionTagRule
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.testing.TestParams
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.LocalTime

/** D171: a visit with a joint plan is a fixed gym visit the week is planned around (ALGORITHMS_PLANNING 8.2, 27.9). */
class VisitItemTest {
    private val params = TestParams.defaults()
    private val strict = ParamView(JsonObject(params.values() + ("weekplan.heavy_lower_fs" to JsonPrimitive(2.0))))
    private val free = PlannerWeeks.worstCase(params)

    private fun visit(day: Int, legs: Double = 0.0, tags: List<String> = emptyList(), slot: String? = null): FixedItem {
        val date = free.monday.plusDays(day.toLong())
        val start = Week.atLocal(date, LocalTime.of(18, 0), free.zone)
        return FixedItem("visit:1", FixedItem.KIND_VISIT, date, start, start.plus(Duration.ofMinutes(75)), "Full body", slot = slot, heavyLowerFs = legs, tags = tags)
    }

    private fun WeekPlan.items() = days.flatMap { it.items }
    private fun WeekPlan.recommended() = items().filter { it.kind == WeeklyPlanner.KIND_RECOMMENDED }

    @Test
    fun `the day of the visit gets no second session and the visit counts as one`() {
        val w = WeeklyPlanner.plan(free.copy(fixed = listOf(visit(2))), params)
        val day = w.days[2]
        day.items.map { it.kind } shouldBe listOf(FixedItem.KIND_VISIT)
        day.items.single().let {
            it.key shouldBe "visit:1"
            it.label shouldBe "Full body"
            it.start shouldBe visit(2).start
            it.vhyp shouldBe emptyMap()
        }
        w.visits.fixed shouldBe 1
        w.recommended().shouldNotBeEmpty()
        w.recommended().map { it.start.atZone(free.zone).toLocalDate() } shouldNotContain free.monday.plusDays(2)
    }

    @Test
    fun `its volume lowers what the rest of the week still trains`() {
        val legs = Groups.FAMILIES.getValue("LEGS")
        fun sets(committed: Map<String, Double>) = WeeklyPlanner.plan(free.copy(fixed = listOf(visit(2)), committed = committed), params).recommended().sumOf { i -> legs.sumOf { i.vhyp[it] ?: 0.0 } }
        val without = sets(emptyMap())
        sets(legs.associateWith { 8.0 }) shouldBeLessThan without
    }

    @Test
    fun `its load is recovering when a later session is chosen`() {
        val v = visit(2)
        val hard = Dose("visit:1/0/1", v.start, Groups.FAMILIES.getValue("PUSH").associateWith { 30.0 })
        val w = WeeklyPlanner.plan(free.copy(fixed = listOf(v), doses = listOf(hard)), params)
        val next = w.days[3].items.filter { it.kind == WeeklyPlanner.KIND_RECOMMENDED }
        next.filter { SessionType.PUSH.code in it.type.orEmpty() }.shouldBeEmpty()
    }

    @Test
    fun `heavy legs in the visit keep heavy legs off the days beside it`() {
        fun heavyDays(v: FixedItem) = WeeklyPlanner.plan(free.copy(fixed = listOf(v)), strict).recommended()
            .filter { i -> Groups.FAMILIES.getValue("LEGS").sumOf { i.direct[it] ?: 0.0 } >= 2.0 }.map { it.start.atZone(free.zone).toLocalDate() }
        val beside = listOf(free.monday.plusDays(1), free.monday.plusDays(3))
        for (slot in listOf(null, "B")) heavyDays(visit(2, legs = 9.0, slot = slot)).filter { it in beside }.shouldBeEmpty()
    }

    @Test
    fun `a tag of the visit counts for the gap rule`() {
        val base = free.copy(gapRule = GapRule(1, listOf("pull_heavy")), tagRules = listOf(SessionTagRule("pull_heavy", listOf("lats", "upper_back"), 2.0)))
        // How many pull sessions stand on a day beside the visit, over a visit on every day from Tuesday to Saturday.
        fun beside(tags: List<String>) = (1..5).sumOf { day ->
            WeeklyPlanner.plan(base.copy(fixed = listOf(visit(day, tags = tags))), params).recommended()
                .filter { (it.direct["lats"] ?: 0.0) + (it.direct["upper_back"] ?: 0.0) >= 2.0 }
                .count { it.start.atZone(free.zone).toLocalDate() in listOf(free.monday.plusDays(day - 1L), free.monday.plusDays(day + 1L)) }
        }
        beside(emptyList()) shouldBeGreaterThan 0
        beside(listOf("pull_heavy")) shouldBe 0
    }
}
