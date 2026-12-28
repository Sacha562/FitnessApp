package dev.fitnessapp.algo.planning.weekplan

import dev.fitnessapp.algo.testing.TestParams
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * The planner's worst case on the phone ([PlannerWeeks.worstCase]) stays cheap. Time depends on the machine, so the
 * test bounds the work: the plans, and the allocations and readiness evaluations they share. A plan that is simulated
 * on its own costs up to four of each per candidate start (659,802 allocations in all).
 */
class PlannerWorkTest {
    private val params = TestParams.defaults()

    @Test
    fun `worst case shares the work of plans that begin the same`() {
        val ctx = WeeklyPlanner.Context(PlannerWeeks.worstCase(params), params)
        val plan = WeeklyPlanner.plan(ctx)
        plan.planId shouldBe "ba9a86a5052fedf8"
        plan.evaluated shouldBe 60_807
        ctx.search.work.plans shouldBe 162_681
        ctx.search.work.allocations shouldBeLessThanOrEqual 288_638
        ctx.search.work.readiness shouldBeLessThanOrEqual 189_344
    }
}
