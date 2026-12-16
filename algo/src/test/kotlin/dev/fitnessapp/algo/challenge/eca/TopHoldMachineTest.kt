package dev.fitnessapp.algo.challenge.eca

import dev.fitnessapp.algo.challenge.OapFixture
import dev.fitnessapp.algo.challenge.OapFixture.item
import dev.fitnessapp.algo.challenge.OapFixture.row
import dev.fitnessapp.algo.challenge.OapFixture.session
import dev.fitnessapp.algo.challenge.enrollment.EnrollmentFold
import dev.fitnessapp.algo.challenge.enrollment.EnrollmentState
import dev.fitnessapp.algo.challenge.enrollment.ItemLog
import dev.fitnessapp.algo.challenge.fitexpr.BoolV
import dev.fitnessapp.algo.challenge.fitexpr.QV
import dev.fitnessapp.algo.challenge.fitexpr.Value
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/**
 * D158: session A's top hold runs on the assisted machine at `s.pinTop` (20 lb to start), 2 rounds of 2 holds per arm.
 * `prog.A.top`: every planned hold at 8 s or more in a normal week -> 5 lb less (from pin 0: the bar, `s.topBar`);
 * the weaker arm's best hold under 3 s -> 5 lb more (from the bar: the machine at pin 0); otherwise nothing.
 */
class TopHoldMachineTest {
    private val params = OapFixture.params()

    private fun state(mode: String = "normal", extra: Map<String, Value> = emptyMap()): EnrollmentState =
        OapFixture.start(OapFixture.import(mode = mode, blockWeek = 2, plannedTest = if (mode == "test_pending") "2026-12-20" else null, needsCleanSession = false, extraVars = extra))

    private fun pinTop(s: EnrollmentState): BigDecimal = (s.vars.getValue("pinTop") as QV).v
    private fun onBar(s: EnrollmentState): Boolean = (s.vars.getValue("topBar") as BoolV).b

    /** 2 rounds x 2 holds per arm: [holdsL] and [holdsR] in round order, all at [pin] (null = on the bar). */
    private fun top(holdsL: List<String>, holdsR: List<String>, pin: String?, plannedRows: Int = 4): ItemLog {
        val rows = (0 until maxOf(holdsL.size, holdsR.size)).flatMap { i ->
            listOfNotNull(
                holdsL.getOrNull(i)?.let { row("L", i / 2 + 1, pin = pin, hold = it, reserve = "1") },
                holdsR.getOrNull(i)?.let { row("R", i / 2 + 1, pin = pin, hold = it, reserve = "1") },
            )
        }
        return item(rows, plannedRows = plannedRows)
    }

    private fun apply(s: EnrollmentState, item: ItemLog): EnrollmentFold.Step =
        EnrollmentFold.apply(OapFixture.def, params, s, session("A", "2026-12-18", mapOf("top" to item), time = "19:45"))

    private fun check(step: EnrollmentFold.Step) {
        step.audits.filter { it.ruleId == "prog.A.top" }.forEach { it.evalError shouldBe null }
    }

    @Test
    fun `a running enrollment starts on the machine at 20 lb`() {
        val s = state()
        pinTop(s).compareTo(BigDecimal("20")) shouldBe 0
        onBar(s) shouldBe false
    }

    @Test
    fun `every hold at 8 s drops 5 lb from the pin used`() {
        val step = apply(state(), top(listOf("8", "9", "8", "8.5"), listOf("8", "8", "10", "8"), pin = "20"))
        check(step)
        pinTop(step.state).compareTo(BigDecimal("15")) shouldBe 0
        onBar(step.state) shouldBe false
    }

    @Test
    fun `the pin used counts, not the planned one`() {
        val step = apply(state(), top(listOf("8", "8", "8", "8"), listOf("8", "8", "8", "8"), pin = "25"))
        check(step)
        pinTop(step.state).compareTo(BigDecimal("20")) shouldBe 0
    }

    @Test
    fun `one hold under 8 s keeps the pin`() {
        val step = apply(state(), top(listOf("8", "6", "8", "8"), listOf("8", "8", "8", "8"), pin = "20"))
        check(step)
        pinTop(step.state).compareTo(BigDecimal("20")) shouldBe 0
    }

    @Test
    fun `fewer holds than planned keep the pin`() {
        val step = apply(state(), top(listOf("8", "8"), listOf("8", "8"), pin = "20"))
        check(step)
        pinTop(step.state).compareTo(BigDecimal("20")) shouldBe 0
    }

    @Test
    fun `the weaker arm's best hold under 3 s adds 5 lb`() {
        // 11 December on the machine: L 3, 2, 0, 0 s; R 2, 0, 0, 3 s -> both best 3 s, no step; R best 2.5 s -> +5 lb.
        apply(state(), top(listOf("3", "2", "0", "0"), listOf("2", "0", "0", "3"), pin = "20")).let { check(it); pinTop(it.state).compareTo(BigDecimal("20")) shouldBe 0 }
        val step = apply(state(), top(listOf("3", "2", "0", "0"), listOf("2.5", "0", "0", "1"), pin = "20"))
        check(step)
        pinTop(step.state).compareTo(BigDecimal("25")) shouldBe 0
    }

    @Test
    fun `more help also in a deload week, less help not`() {
        val weak = apply(state(mode = "deload"), top(listOf("2", "1"), listOf("2", "1"), pin = "20", plannedRows = 2))
        check(weak)
        pinTop(weak.state).compareTo(BigDecimal("25")) shouldBe 0
        val strong = apply(state(mode = "deload"), top(listOf("9", "9"), listOf("9", "9"), pin = "20", plannedRows = 2))
        check(strong)
        pinTop(strong.state).compareTo(BigDecimal("20")) shouldBe 0
    }

    @Test
    fun `earned at pin 0 the hold goes to the bar`() {
        val step = apply(state(extra = mapOf("pinTop" to OapFixture.pin("0"))), top(listOf("8", "8", "8", "8"), listOf("8", "8", "8", "8"), pin = "0"))
        check(step)
        onBar(step.state) shouldBe true
        pinTop(step.state).compareTo(BigDecimal("0")) shouldBe 0
    }

    @Test
    fun `on the bar a weak hold goes back to the machine at pin 0`() {
        val s = state(extra = mapOf("pinTop" to OapFixture.pin("0"), "topBar" to BoolV.TRUE))
        val step = apply(s, top(listOf("2", "1", "1", "0.5"), listOf("2", "2", "1", "1"), pin = null))
        check(step)
        onBar(step.state) shouldBe false
        pinTop(step.state).compareTo(BigDecimal("0")) shouldBe 0
        // A good bar session changes nothing (the gate is measured on test day).
        val good = apply(s, top(listOf("8", "8", "8", "8"), listOf("8", "8", "8", "8"), pin = null))
        check(good)
        onBar(good.state) shouldBe true
    }

    @Test
    fun `a re-entry week takes the logged pin minus the offset`() {
        val s = state(extra = mapOf("reentry" to BoolV.TRUE))
        val step = apply(s, top(listOf("2", "1", "1", "1"), listOf("2", "1", "1", "1"), pin = "30"))
        check(step)
        pinTop(step.state).compareTo(BigDecimal("25")) shouldBe 0
    }
}
