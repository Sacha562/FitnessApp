package dev.fitnessapp.algo.accounting.readiness

import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.det.Grid
import dev.fitnessapp.algo.testing.TestParams
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/** [ReadinessModel] gives the very numbers of [Readiness.evaluate], bit for bit: a last-bit difference can flip a tie of two plans. */
class ReadinessModelTest {
    private val params = TestParams.defaults()
    private val monday = Instant.parse("2026-10-05T06:00:00Z")
    private var state = 20_261_005L

    private fun int(n: Int): Int {
        state = state * 6364136223846793005L + 1442695040888963407L
        return ((state ushr 33) % n).toInt()
    }

    private fun amount(top: Int): Double = if (int(4) == 0) 0.0 else Grid.ratio(int(top * 1000) / 1000.0)

    /** Times on a coarse grid, so that base and planned doses meet at one instant. */
    private fun time(fromH: Int, hours: Int): Instant = monday.plus(Duration.ofHours(fromH + 6L * int(hours / 6)))

    @Test
    fun `same results as the full evaluation`() {
        repeat(300) { round ->
            val base = (0 until int(12)).map { i ->
                Dose("b$i", time(-300, 400), Groups.CANONICAL.associateWith { amount(5) }.filterValues { it > 0.0 }, Groups.TISSUES.associateWith { amount(1) }.filterValues { it > 0.0 }, amount(1))
            }
            val planned = (0 until int(6)).map { i ->
                PlanDose((if (int(2) == 0) "a" else "plan:") + i, time(0, 160), DoubleArray(Groups.CANONICAL.size) { amount(5) }, DoubleArray(Groups.TISSUES.size) { amount(1) }, amount(1))
            }
            val asDoses = planned.map { p ->
                Dose(p.id, p.t, Groups.CANONICAL.withIndex().associate { (i, g) -> g to p.fat[i] }, Groups.TISSUES.withIndex().associate { (i, k) -> k to p.tissue[i] }, p.sys)
            }
            val model = ReadinessModel(base, monday, params)
            repeat(4) {
                val t = time(0, 200)
                val full = Readiness.evaluate(base + asDoses, t, null, null, params)
                val fast = model.evaluate(model.At(t), planned.toTypedArray(), planned.size, withTissues = true)
                Triple(round, fast.r.toList(), fast.g) shouldBe Triple(round, Groups.CANONICAL.map { full.r.getValue(it) }, full.g)
                fast.tissueR!!.toList() shouldBe Groups.TISSUES.map { full.tissueR.getValue(it) }
            }
        }
    }
}
