package dev.fitnessapp.algo.challenge.eca

import dev.fitnessapp.algo.challenge.OapFixture
import dev.fitnessapp.algo.challenge.OapFixture.bWpu
import dev.fitnessapp.algo.challenge.OapFixture.item
import dev.fitnessapp.algo.challenge.OapFixture.oaa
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

/** D134: reps done beyond the target count as reps left in the "every set with N left" step rules. */
class RepsPastTargetTest {
    private val params = OapFixture.params()

    private fun normal(): EnrollmentState =
        OapFixture.start(OapFixture.import(mode = "normal", blockWeek = 2, plannedTest = null, needsCleanSession = false))

    private fun v(step: EnrollmentFold.Step, name: String): BigDecimal = (step.state.vars.getValue(name) as QV).v

    private fun outcomes(step: EnrollmentFold.Step, id: String) = step.audits.filter { it.ruleId == id }.map { it.outcome }

    /** Pallof press, 2 sets per side at 25 lb (11.34 kg), target 10 reps; one RIR per row in L, R, L, R order. */
    private fun pallof(reps: Int, rirs: List<String?>) = item(
        rirs.mapIndexed { i, r -> row(if (i % 2 == 0) "L" else "R", i / 2 + 1, reps = reps, rir = r, added = "11.34") },
        plannedRows = 4, targetReps = 10,
    )

    /** A 5 lb cable stack (0-100 lb) on top of the fixture's facts, so `prog.pallof` can round its step. */
    private val cableFacts = OapFixture.facts.copy(
        loadProfiles = java.util.TreeMap(OapFixture.facts.loadProfiles).also {
            it["cable"] = LoadProfile((0..20).map { n -> BigDecimal("2.26796").multiply(BigDecimal(n)).setScale(2, java.math.RoundingMode.HALF_EVEN) }, 1)
        },
    )

    private fun pallofSession(item: ItemLog) =
        session("C", "2026-11-20", mapOf("pallof" to item), time = "21:15").copy(engineFacts = cableFacts)

    @Test
    fun `12 Pallof reps at RIR 2 on a 10-rep target count as 4 left and step the stack`() {
        val s = normal()
        val before = (s.vars.getValue("pallofKg") as QV).v
        val step = EnrollmentFold.apply(OapFixture.def, params, s, pallofSession(pallof(12, listOf("2", "2", "2", "2"))))
        step.audits.single { it.ruleId == "prog.pallof" }.evalError shouldBe null
        outcomes(step, "prog.pallof") shouldBe listOf(Outcome.APPLIED)
        before.compareTo(BigDecimal("11.34")) shouldBe 0
        v(step, "pallofKg").compareTo(BigDecimal("13.61")) shouldBe 0
        step.audits.single { it.ruleId == "prog.pallof" }.explanation shouldBe
            "Every Pallof set done and your last set on both sides heavier than planned: that load next time. Every set with 4 or more reps left (reps past 10 count): one stack step on top."
    }

    @Test
    fun `10 Pallof reps at RIR 3 keep the load`() {
        val s = normal()
        val before = (s.vars.getValue("pallofKg") as QV).v
        val step = EnrollmentFold.apply(OapFixture.def, params, s, pallofSession(pallof(10, listOf("3", "3", "3", "3"))))
        (Outcome.APPLIED in outcomes(step, "prog.pallof")) shouldBe false
        v(step, "pallofKg").compareTo(before) shouldBe 0
    }

    @Test
    fun `one set at 3 counted reps left keeps the load (27 November)`() {
        val s = normal()
        val before = (s.vars.getValue("pallofKg") as QV).v
        val step = EnrollmentFold.apply(OapFixture.def, params, s, pallofSession(pallof(12, listOf("2", "2", "2", "1"))))
        (Outcome.APPLIED in outcomes(step, "prog.pallof")) shouldBe false
        v(step, "pallofKg").compareTo(before) shouldBe 0
    }

    @Test
    fun `a set without an RIR blocks the step without an error`() {
        val s = normal()
        val before = (s.vars.getValue("pallofKg") as QV).v
        val step = EnrollmentFold.apply(OapFixture.def, params, s, pallofSession(pallof(14, listOf("3", "3", null, "3"))))
        (Outcome.APPLIED in outcomes(step, "prog.pallof")) shouldBe false
        v(step, "pallofKg").compareTo(before) shouldBe 0
    }

    @Test
    fun `B weighted pull-ups at 3 reps and RIR 1 on a 2-rep target add 2_5 kg`() {
        val b = session("B", "2026-10-11", mapOf("wpu" to bWpu("27.5", listOf(1, 1, 1, 1, 1, 1), reps = 3)), time = "12:30")
        val step = EnrollmentFold.apply(OapFixture.def, params, normal(), b)
        outcomes(step, "prog.B.wpu") shouldBe listOf(Outcome.APPLIED)
        v(step, "wpuB").compareTo(BigDecimal("30")) shouldBe 0
    }

    @Test
    fun `B weighted pull-ups at 2 reps and RIR 1 keep the load`() {
        val b = session("B", "2026-10-11", mapOf("wpu" to bWpu("27.5", listOf(1, 1, 1, 1, 1, 1))), time = "12:30")
        val step = EnrollmentFold.apply(OapFixture.def, params, normal(), b)
        outcomes(step, "prog.B.wpu") shouldBe emptyList()
        v(step, "wpuB").compareTo(BigDecimal("27.5")) shouldBe 0
    }

    @Test
    fun `C assisted one-arm at 6 reps and RIR 1 on a 5-rep target is easy`() {
        val c = session("C", "2026-10-07", mapOf("oaa" to oaa("50", listOf(6 to 6, 6 to 6, 6 to 6), targetReps = 5, rir = "1")), time = "21:15")
        val step = EnrollmentFold.apply(OapFixture.def, params, normal(), c)
        v(step, "pinC").compareTo(BigDecimal(45)) shouldBe 0
    }

    @Test
    fun `C assisted one-arm at 5 reps and RIR 1 is not easy`() {
        val c = session("C", "2026-10-07", mapOf("oaa" to oaa("50", listOf(5 to 5, 5 to 5, 5 to 5), targetReps = 5, rir = "1")), time = "21:15")
        val step = EnrollmentFold.apply(OapFixture.def, params, normal(), c)
        v(step, "pinC").compareTo(BigDecimal(50)) shouldBe 0
    }
}
