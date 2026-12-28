package dev.fitnessapp.algo.planning.weekplan

import dev.fitnessapp.algo.accounting.readiness.Dose
import dev.fitnessapp.algo.accounting.readiness.Readiness
import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.testing.TestParams
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * D168: the planner shares work between plans that begin the same, and still scores every plan on its own sessions. Two
 * plans can begin with the same choices and starts while the sets of those sessions differ, because the sets depend on
 * the sessions still to come (`opp_g`).
 */
class PlannerOwnStateTest {
    private class Week(val name: String, val input: WeekPlanInput, val params: ParamView)

    private val defaults = TestParams.defaults()

    /** Generated weeks of every kind, and the week without a challenge at two and three visits. */
    private val weeks: List<Week> by lazy {
        (0 until 40).map { n -> GeneratedWeeks.params(n).let { Week("generated $n", GeneratedWeeks.week(n, it, 1500), it) } } +
            listOf(2, 3).map { Week("no challenge, $it visits", PlannerWeeks.worstCase(defaults, it), defaults) }
    }

    @Test
    fun `every plan has the J of the same plan on its own`() {
        var plans = 0
        for (w in weeks) {
            val alone = WeeklyPlanner.Context(w.input, w.params)
            val wrong = ArrayList<String>()
            WeeklyPlanner.Context(w.input, w.params).enumerate { e ->
                plans++
                val j = alone.simulate(e.choice)?.j
                if (j != e.j) wrong += "${e.choice.toList()}: ${e.j}, alone $j"
            }
            withClue(w.name) { wrong.take(3).shouldBeEmpty() }
        }
        plans shouldBeGreaterThan 20_000
    }

    @Test
    fun `the best plan follows from its own earlier sessions`() {
        for (w in weeks) {
            val ctx = WeeklyPlanner.Context(w.input, w.params)
            var best: Eval? = null
            ctx.enumerate { e -> if (best.let { it == null || e.j > it.j }) best = e }
            best?.let { withClue(w.name) { check(ctx, it, w) } }
        }
    }

    /** Works the plan out again, session by session, with [Readiness] and the allocator themselves. */
    private fun check(ctx: WeeklyPlanner.Context, e: Eval, w: Week) {
        val v = Groups.CANONICAL.associateWith { (w.input.done[it] ?: 0.0) + (w.input.committed[it] ?: 0.0) }.toMutableMap()
        val doses = ArrayList<Dose>()
        for (s in e.sessions) {
            val r = Readiness.evaluate(ctx.baseDoses + doses, s.start, null, null, w.params)
            s.readiness.r shouldBe r.r
            s.readiness.g shouldBe r.g
            val left = e.sessions.filter { it.point.standalone && !it.point.start.isBefore(s.point.start) }
            val opp = Groups.CANONICAL.associateWith { g -> maxOf(1, left.count { Groups.familyOf(g) in families(it.type) }) }
            val a = ctx.allocate(s.point, s.type, v, opp, r.r, s.start, s.budgetMin)
            s.alloc.direct shouldBe a.direct
            s.alloc.vhyp shouldBe a.vhyp
            a.vhyp.forEach { (g, x) -> v[g] = v.getValue(g) + x }
            doses += a.dose!!.copy(id = "plan:${s.point.index}:${e.choice[s.point.index]}")
        }
    }

    /** Every type but `CORE` trains the core too (`opp_g` of 8.6). */
    private fun families(t: SessionType): List<String> = if (t == SessionType.CORE) t.families else t.families + "CORE"
}
