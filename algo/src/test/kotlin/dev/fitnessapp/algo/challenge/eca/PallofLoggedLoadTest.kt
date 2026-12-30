package dev.fitnessapp.algo.challenge.eca

import dev.fitnessapp.algo.challenge.OapFixture
import dev.fitnessapp.algo.challenge.OapFixture.item
import dev.fitnessapp.algo.challenge.OapFixture.row
import dev.fitnessapp.algo.challenge.OapFixture.session
import dev.fitnessapp.algo.challenge.enrollment.EnrollmentFold
import dev.fitnessapp.algo.challenge.enrollment.EnrollmentState
import dev.fitnessapp.algo.challenge.enrollment.ItemLog
import dev.fitnessapp.algo.challenge.fitexpr.LoadProfile
import dev.fitnessapp.algo.challenge.fitexpr.QV
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/**
 * D146, D177: with every planned Pallof set at its target reps, `prog.pallof` takes the load of the last set of each
 * side as the base (the lighter side, rounded down to the stack), adds the P28 step when every set had 4 or more reps left, and writes it only when it
 * is heavier than the stored load. The stored load starts at 25 lb (11.34 kg); the stack steps by 5 lb (2.27 kg).
 */
class PallofLoggedLoadTest {
    private val params = OapFixture.params()

    private fun normal(except: Map<String, Boolean> = emptyMap()): EnrollmentState =
        OapFixture.start(OapFixture.import(mode = "normal", blockWeek = 2, plannedTest = null, needsCleanSession = false), except = except)

    private fun kg(s: EnrollmentState): BigDecimal = (s.vars.getValue("pallofKg") as QV).v

    /** 2 sets per side; one (reps, RIR, kg) per row in L, R, L, R order. */
    private fun pallof(vararg rows: Triple<Int, String?, String>, plannedRows: Int = 4) = item(
        rows.mapIndexed { i, (reps, rir, added) -> row(if (i % 2 == 0) "L" else "R", i / 2 + 1, reps = reps, rir = rir, added = added) },
        plannedRows = plannedRows, targetReps = 10,
    )

    private val cableFacts = OapFixture.facts.copy(
        loadProfiles = java.util.TreeMap(OapFixture.facts.loadProfiles).also {
            it["cable"] = LoadProfile((0..20).map { n -> BigDecimal("2.26796").multiply(BigDecimal(n)).setScale(2, java.math.RoundingMode.HALF_EVEN) }, 1)
        },
    )

    private fun apply(s: EnrollmentState, item: ItemLog): EnrollmentFold.Step =
        EnrollmentFold.apply(OapFixture.def, params, s, session("C", "2026-12-09", mapOf("pallof" to item), time = "18:00").copy(engineFacts = cableFacts))

    private fun check(step: EnrollmentFold.Step) {
        step.audits.filter { it.ruleId == "prog.pallof" }.forEach { it.evalError shouldBe null }
    }

    @Test
    fun `30 lb on every set at RIR 1 to 2 becomes the next load (9 December)`() {
        val s = normal()
        kg(s).compareTo(BigDecimal("11.34")) shouldBe 0
        val step = apply(s, pallof(Triple(10, "2", "13.61"), Triple(10, "2", "13.61"), Triple(10, "2", "13.61"), Triple(10, "1", "13.61")))
        check(step)
        kg(step.state).compareTo(BigDecimal("13.61")) shouldBe 0
        step.audits.single { it.ruleId == "prog.pallof" }.outcome shouldBe Outcome.APPLIED
    }

    @Test
    fun `30 lb with 4 or more reps left steps on top of the lifted load`() {
        val step = apply(normal(), pallof(Triple(12, "2", "13.61"), Triple(12, "2", "13.61"), Triple(12, "2", "13.61"), Triple(12, "2", "13.61")))
        check(step)
        kg(step.state).compareTo(BigDecimal("15.88")) shouldBe 0
    }

    @Test
    fun `going up to 30 lb on the last set of each side makes 30 lb the next load (30 December)`() {
        val step = apply(normal(), pallof(Triple(12, "4", "11.34"), Triple(12, "2", "11.34"), Triple(10, "2", "13.61"), Triple(10, "2", "13.61")))
        check(step)
        kg(step.state).compareTo(BigDecimal("13.61")) shouldBe 0
        step.audits.single { it.ruleId == "prog.pallof" }.outcome shouldBe Outcome.APPLIED
    }

    @Test
    fun `going up on one side only is not adopted`() {
        val step = apply(normal(), pallof(Triple(10, "2", "11.34"), Triple(10, "2", "11.34"), Triple(10, "2", "13.61"), Triple(10, "2", "11.34")))
        check(step)
        kg(step.state).compareTo(BigDecimal("11.34")) shouldBe 0
    }

    @Test
    fun `a heavier last set with a missed rep is not adopted`() {
        val step = apply(normal(), pallof(Triple(12, "4", "11.34"), Triple(12, "2", "11.34"), Triple(10, "1", "13.61"), Triple(8, "0", "13.61")))
        check(step)
        kg(step.state).compareTo(BigDecimal("11.34")) shouldBe 0
    }

    @Test
    fun `sets logged without a side use the lightest set`() {
        val rows = listOf("11.34", "13.61").mapIndexed { i, kg -> row("both", i + 1, reps = 10, rir = "2", added = kg) }
        val step = apply(normal(), item(rows, plannedRows = 2, targetReps = 10))
        check(step)
        kg(step.state).compareTo(BigDecimal("11.34")) shouldBe 0
    }

    @Test
    fun `going down on the last sets takes the lighter load`() {
        val step = apply(normal(), pallof(Triple(10, "2", "15.88"), Triple(10, "2", "15.88"), Triple(10, "2", "13.61"), Triple(10, "2", "13.61")))
        check(step)
        kg(step.state).compareTo(BigDecimal("13.61")) shouldBe 0
    }

    @Test
    fun `a heavier load with a missed rep is not adopted`() {
        val s = normal()
        val step = apply(s, pallof(Triple(10, "1", "13.61"), Triple(10, "1", "13.61"), Triple(9, "0", "13.61"), Triple(10, "1", "13.61")))
        check(step)
        kg(step.state).compareTo(BigDecimal("11.34")) shouldBe 0
    }

    @Test
    fun `a heavier load on fewer sets than planned is not adopted`() {
        val step = apply(normal(), pallof(Triple(10, "2", "13.61"), Triple(10, "2", "13.61"), plannedRows = 4))
        check(step)
        kg(step.state).compareTo(BigDecimal("11.34")) shouldBe 0
    }

    @Test
    fun `a lighter load never lowers the stored load`() {
        val step = apply(normal(), pallof(Triple(10, "3", "9.07"), Triple(10, "3", "9.07"), Triple(10, "3", "9.07"), Triple(10, "3", "9.07")))
        check(step)
        kg(step.state).compareTo(BigDecimal("11.34")) shouldBe 0
        (Outcome.APPLIED in step.audits.filter { it.ruleId == "prog.pallof" }.map { it.outcome }) shouldBe false
    }

    @Test
    fun `an easy session at a lighter load steps from that load, not from the stored one`() {
        // 20 lb with 4 left on every set: 20 + 5 = 25 lb, which is the stored load, so nothing changes.
        val step = apply(normal(), pallof(Triple(12, "2", "9.07"), Triple(12, "2", "9.07"), Triple(12, "2", "9.07"), Triple(12, "2", "9.07")))
        check(step)
        kg(step.state).compareTo(BigDecimal("11.34")) shouldBe 0
    }

    @Test
    fun `an off-stack load is rounded down to the stack`() {
        val step = apply(normal(), pallof(Triple(10, "2", "14.5"), Triple(10, "2", "14.5"), Triple(10, "2", "14.5"), Triple(10, "2", "14.5")))
        check(step)
        kg(step.state).compareTo(BigDecimal("13.61")) shouldBe 0
    }

    @Test
    fun `with P28 declined a heavier load is still adopted, without the step`() {
        val s = normal(except = mapOf("P28" to false))
        val step = apply(s, pallof(Triple(12, "2", "13.61"), Triple(12, "2", "13.61"), Triple(12, "2", "13.61"), Triple(12, "2", "13.61")))
        check(step)
        kg(step.state).compareTo(BigDecimal("13.61")) shouldBe 0
    }
}
