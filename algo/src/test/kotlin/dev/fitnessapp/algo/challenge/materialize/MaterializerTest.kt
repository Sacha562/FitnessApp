package dev.fitnessapp.algo.challenge.materialize

import dev.fitnessapp.algo.challenge.ChallengeTestSupport
import dev.fitnessapp.algo.challenge.OapFixture
import dev.fitnessapp.algo.challenge.enrollment.EnrollmentState
import dev.fitnessapp.algo.challenge.fitexpr.EngineFacts
import dev.fitnessapp.algo.selection.catalog.CatalogDoc
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

/** GF-CE-21, 22, 23, 34, 35, 38 and the basic shape of the phase-1 sessions. */
class MaterializerTest {
    private val def = OapFixture.def
    private val params = OapFixture.params()
    private val catalog: CatalogDoc by lazy { CatalogDoc.parse(ChallengeTestSupport.resource("catalog/catalog-1.0.10.json")) }
    private val facts: EngineFacts = OapFixture.facts.copy(
        has = OapFixture.facts.has + listOf("adjustable_bench", "barbell", "seated_cable_row", "chest_supported_row"),
    )

    private fun plan(
        state: EnrollmentState,
        slot: String,
        f: EngineFacts = facts,
        prefs: Map<String, String> = emptyMap(),
        booked: Int? = null,
        est: String? = null,
        last: Map<String, BigDecimal> = emptyMap(),
        reasons: Map<String, String> = emptyMap(),
    ): SessionPlan = Materializer.materialize(
        def, params,
        MaterializeInput(slot, LocalDate.parse("2026-10-14"), state, f, catalog, prefs, reasons, booked, est?.let(::BigDecimal), 5, null, last),
    )

    private fun normal(approve: Boolean = true, except: Map<String, Boolean> = emptyMap()) =
        OapFixture.start(OapFixture.import(mode = "normal", blockWeek = 2, plannedTest = null, needsCleanSession = false), approve, except)

    private fun SessionPlan.item(key: String) = items.first { it.key == key }
    private fun PlannedItem.pairs() = rows.mapNotNull { it.pairIndex }.distinct().size

    @Test
    fun `a rep range prescribes its lower end as the target`() {
        // B1 dips: "repsRange": [8, 10] (seen on the phone as "Dip 3x" with no target).
        val dip = plan(normal(), "B").item("dip")
        dip.rows.map { it.targetReps to it.targetRepsMax }.distinct() shouldBe listOf(8 to 10)
    }

    @Test
    fun `phase-1 session A in a normal week`() {
        val p = plan(normal(), "A")
        p.templateId shouldBe "A1"
        p.items.map { it.key } shouldBe listOf("wu_face", "wu_scap", "wu_pull", "oaa", "cal", "wpu", "top", "h90", "sth", "pallof", "pre_rwc", "pre_ps", "pre_fp")
        val oaa = p.item("oaa")
        // D117: 4 pairs (was 5); the rest stays 150 s.
        oaa.pairs() shouldBe 4
        oaa.rows.first().pin shouldBe BigDecimal(40)
        oaa.rows.first().assistKg shouldBe BigDecimal("24.64")
        oaa.rows.first().oneArmLoadKg shouldBe BigDecimal("46.06")
        oaa.rows.first().logMode shouldBe LogMode.RIR_CHIPS
        oaa.inSessionRuleIds shouldBe listOf("ins.A.oaa.calibrate", "ins.A.oaa.fail", "ins.rotationStop.oaa")
        p.item("wpu").rows.map { it.addedKg } shouldBe List(4) { BigDecimal("22.5") }
        p.item("wpu").rows.first().systemLoadKg shouldBe BigDecimal("93.20")
        p.item("cal").rows.map { it.logMode } shouldBe listOf(LogMode.ECC_SECONDS, LogMode.ECC_SECONDS)
        // D117: 2 rounds per arm, 2 sets of each hold, 2 Pallof sets, prehab at 30 s rest.
        p.item("top").rows.size shouldBe 4
        p.item("h90").pairs() shouldBe 2
        p.item("sth").pairs() shouldBe 2
        p.item("pallof").pairs() shouldBe 2
        p.item("pre_rwc").rows.size shouldBe 2
        p.item("h90").rows.first().targetHoldS shouldBe BigDecimal(6)
        p.item("h90").rows.first().targetHoldMaxS shouldBe BigDecimal(8)
        p.item("sth").rows.first().targetHoldS shouldBe BigDecimal(6)
        p.item("wu_pull").noteCodes shouldContain "ramp"
    }

    @Test
    fun `D158 session A's top hold is on the machine with a rest between the arms, then on the bar`() {
        val top = plan(normal(), "A").item("top")
        top.exerciseKey shouldBe "oa_top_hold_machine"
        top.progressionMode shouldBe "rule"
        top.rows.map { it.side to it.pairIndex } shouldBe listOf("L" to 1, "R" to 1, "L" to 2, "R" to 2)
        top.rows.map { it.attempts }.distinct() shouldBe listOf(2)
        top.rows.map { it.pin }.distinct() shouldBe listOf(BigDecimal(20))
        top.rows.first().targetHoldS shouldBe BigDecimal(5)
        top.rows.first().targetHoldMaxS shouldBe BigDecimal(8)
        top.rows.map { it.restBetweenSidesS } shouldBe listOf(60, null, 60, null)
        top.rows.map { it.restS }.distinct() shouldBe listOf(90)
        top.rows.first().logMode shouldBe LogMode.HOLD_CHIPS
        // Past pin 0 the hold goes to the bar: no pin on a bar exercise.
        val bar = plan(OapFixture.start(OapFixture.import(mode = "normal", blockWeek = 2, plannedTest = null, needsCleanSession = false,
            extraVars = mapOf("topBar" to dev.fitnessapp.algo.challenge.fitexpr.BoolV.TRUE))), "A").item("top")
        bar.exerciseKey shouldBe "oa_top_hold"
        bar.rows.map { it.pin }.distinct() shouldBe listOf(null)
        bar.rows.map { it.assistKg }.distinct() shouldBe listOf(null)
        // The test day keeps the unassisted hold with 60 s between the arms.
        val test = plan(OapFixture.start(), "TEST").item("top")
        test.exerciseKey shouldBe "oa_top_hold"
        test.rows.map { it.side to it.restBetweenSidesS } shouldBe listOf("L" to 60, "R" to null)
        test.rows.map { it.pin }.distinct() shouldBe listOf(null)
    }

    @Test
    fun `no warm-up holds a cardio exercise (D44)`() {
        val families = catalog.exercises.associate { it.slug to it.family }
        for (slot in listOf("A", "B", "C", "TEST")) {
            val warmup = plan(normal(), slot).items.filter { it.role == "warmup" }
            warmup.map { it.key } shouldBe listOf("wu_face", "wu_scap", "wu_pull")
            warmup.filter { families[it.catalogSlug] == "cardio" } shouldBe emptyList()
        }
    }

    @Test
    fun `GF-CE-21 test-pending week in deload form`() {
        val s = OapFixture.start()
        val p = plan(s, "A")
        p.item("oaa").pairs() shouldBe 2
        p.item("wpu").rows.size shouldBe 2
        p.item("wpu").rows.first().addedKg shouldBe BigDecimal("22.5")
        p.item("top").rows.mapNotNull { it.pairIndex }.distinct().size shouldBe 1
        p.item("h90").pairs() shouldBe 1
        p.item("sth").pairs() shouldBe 1
        p.item("wu_pull").rows.size shouldBe 2
        p.item("oaa").rows.first().pin shouldBe BigDecimal(40)
        // P19 declined: the waiting week keeps the full sessions.
        val full = plan(OapFixture.start(except = mapOf("P19" to false)), "A")
        full.item("oaa").pairs() shouldBe 4
    }

    @Test
    fun `D47 deload weeks keep the prehab sets`() {
        for (mode in listOf("deload", "test_pending", "extra_deload")) {
            val p = plan(normal().copy(mode = mode), "A")
            p.item("wpu").rows.size shouldBe 2
            p.item("pre_rwc").rows.size shouldBe 2
            p.item("pre_ps").pairs() shouldBe 2
            p.item("pre_fp").rows.size shouldBe 2
        }
    }

    @Test
    fun `D90 prehab is delegated to RX-1 with a rep range and target RIR`() {
        val p = plan(normal(), "A")
        for ((key, range, rir) in listOf(Triple("pre_rwc", 12 to 20, 3), Triple("pre_ps", 10 to 15, 3), Triple("pre_fp", 12 to 20, 2))) {
            val item = p.item(key)
            item.progressionMode shouldBe "delegate:rx"
            item.rirTarget shouldBe rir
            item.rows.map { it.targetReps to it.targetRepsMax }.distinct() shouldBe listOf(range)
        }
    }

    @Test
    fun `GF-CE-22 typewriters need a wide bar`() {
        val s = normal().copy(phase = 2)
        val p = plan(s, "C")
        p.templateId shouldBe "C2"
        p.item("tw").status shouldBe "excluded"
        plan(s, "C", f = facts.copy(has = facts.has + "wide_bar")).item("tw").status shouldBe "planned"
    }

    @Test
    fun `GF-CE-23 the row follows the preferences`() {
        val withWide = facts.copy(has = facts.has + "wide_bar")
        val prefs = mapOf("barbell_row_pronated" to "never", "seated_cable_row_wide_pronated" to "like", "chest_supported_row_pronated" to "neutral")
        plan(normal(), "B", f = withWide, prefs = prefs).item("row").exerciseKey shouldBe "seated_cable_row_wide_pronated"
        // D122: the `where` filter adds every catalog row, so "all never" covers them too.
        val allNever = catalog.exercises.filter { it.pattern == "horiz_pull" }.associate { it.slug to "never" }
        val p = plan(normal(), "B", f = withWide, prefs = allNever)
        p.item("row").exerciseKey shouldBe "barbell_row_pronated"
        p.item("row").warnings.map { it.code } shouldContain "challenge_never_conflict"
        p.item("row").rows.first().addedKg shouldBe null
        p.item("row").progressionMode shouldBe "delegate:rx"
    }

    @Test
    fun `D122 the row's where filter adds every catalog row after the listed options`() {
        // Neutral ratings keep the first listed option the gym has.
        plan(normal(), "B").item("row").exerciseKey shouldBe "barbell_row_pronated"
        // A liked T-bar row (neutral grip, not listed) wins once the gym has a landmine; its key is its catalog slug.
        val withLandmine = facts.copy(has = facts.has + "landmine")
        val t = plan(normal(), "B", f = withLandmine, prefs = mapOf("tbar_row" to "like")).item("row")
        t.exerciseKey shouldBe "tbar_row"
        t.catalogSlug shouldBe "tbar_row"
        t.progressionMode shouldBe "delegate:rx"
        // Without the landmine the T-bar row is not available, so the liked rating does not count.
        plan(normal(), "B", prefs = mapOf("tbar_row" to "like")).item("row").exerciseKey shouldBe "barbell_row_pronated"
        // Listed options never repeat: a listed row rated `like` is picked under its definition key.
        plan(normal(), "B", prefs = mapOf("chest_supported_row_pronated" to "like")).item("row").exerciseKey shouldBe "chest_supported_row_pronated"
    }

    @Test
    fun `GF-CE-34 a rule load above the generic cap warns and is not clamped`() {
        val s = normal().let { it.copy(vars = java.util.TreeMap(it.vars).also { v -> v["pinC"] = OapFixture.pin("45") }) }
        val p = plan(s, "C", last = mapOf("oaa" to BigDecimal("41.52")))
        p.item("oaa").rows.first().pin shouldBe BigDecimal(45)
        p.item("oaa").warnings.map { it.code to it.severity } shouldContain ("WE-S2" to "WARN")
    }

    @Test
    fun `GF-CE-35 add-on capacity uses one changeover`() {
        val c = plan(normal(), "C", booked = 90, est = "60.8")
        c.budgetMin shouldBe 85
        c.addOnCapacityMin shouldBe 24
        c.addOnOffered shouldBe true
        val a = plan(normal(), "A", booked = 90, est = "79.7")
        a.addOnCapacityMin shouldBe 5
        a.addOnOffered shouldBe false
        plan(normal(), "B", booked = 90, est = "60").addOnCapacityMin shouldBe null
    }

    @Test
    fun `D62 TIME-1 estimates the challenge block and the add-on capacity follows`() {
        val model = dev.fitnessapp.algo.selection.catalog.Catalog(
            catalog,
            dev.fitnessapp.algo.selection.catalog.Taxonomy.parse(
                ChallengeTestSupport.resource("reference/muscle_groups.json"), ChallengeTestSupport.resource("reference/muscle_regions.json"),
            ),
        )
        val c = ChallengeTime.estMin(plan(normal(), "C"), model, params)
        val a = ChallengeTime.estMin(plan(normal(), "A"), model, params)
        println("TIME-1 C1 normal $c min, A1 normal $a min")
        (c > BigDecimal(30) && c < BigDecimal(90)) shouldBe true
        (a > c) shouldBe true
        val withEst = plan(normal(), "C", booked = 90, est = c.toPlainString())
        withEst.addOnCapacityMin shouldBe BigDecimal(85).subtract(c).setScale(0, java.math.RoundingMode.FLOOR).toInt()
    }

    @Test
    fun `GF-CE-38 test-day order`() {
        val declined = plan(OapFixture.start(except = mapOf("P08" to false, "P20" to false)), "TEST")
        declined.items.map { it.key } shouldBe listOf("bw", "wu_face", "wu_scap", "wu_pull", "str", "max", "hang", "top", "assist", "neg")
        val approved = plan(OapFixture.start(), "TEST")
        approved.items.map { it.key } shouldBe listOf("bw", "wu_face", "wu_scap", "wu_pull", "str", "hang", "top", "assist", "neg", "max")
        approved.item("assist").notes.last()["en"]!!.startsWith("Start at the A pin + 10 lb") shouldBe true
        approved.item("hang").rows.map { it.side } shouldBe listOf("L", "R")
        approved.item("hang").rows.first().logMode shouldBe LogMode.TEST_RECORD
    }

    @Test
    fun `D36 the test protocol steps follow P21`() {
        val approved = plan(OapFixture.start(), "TEST")
        val str = approved.item("str").steps!!
        // Expected 3RM total = e1RM total / (1 + 2 / k): (70.70 + 39.38) / (32 / 30) = 103.20 kg, so +32.5 kg.
        str.start shouldBe BigDecimal("32.5")
        str.step shouldBe BigDecimal("2.5")
        str.maxAttempts shouldBe 3
        str.ramp.first().addedKg shouldBe BigDecimal.ZERO
        str.ramp.map { it.addedKg } shouldBe str.ramp.map { it.addedKg }.sorted()
        str.ramp.all { it.addedKg < str.start!! && it.repsMin == 1 && it.repsMax == 3 } shouldBe true
        val assist = approved.item("assist").steps!!
        assist.start shouldBe BigDecimal("50")
        assist.step shouldBe BigDecimal("-5")
        assist.maxAttempts shouldBe 5
        approved.item("hang").steps shouldBe null
        val declined = plan(OapFixture.start(except = mapOf("P21" to false)), "TEST")
        declined.item("str").steps shouldBe null
        declined.item("assist").steps shouldBe null
        PlanJson.decode(PlanJson.encode(approved)) shouldBe approved
    }

    @Test
    fun `injury mode drops unilateral and eccentric work and doubles prehab`() {
        val s = normal().copy(mode = "injury")
        val a = plan(s, "A")
        a.item("oaa").status shouldBe "excluded"
        a.item("cal").status shouldBe "excluded"
        a.item("wpu").rows.first().addedKg shouldBe BigDecimal.ZERO
        a.item("wpu").rows.size shouldBe 2
        a.item("wpu").rirTarget shouldBe 3
        a.item("pre_rwc").rows.size shouldBe 4
    }

    @Test
    fun `the busy machine becomes finger assistance without progression data`() {
        val p = plan(normal(), "A", reasons = mapOf("oaa" to "occupied"))
        val oaa = p.item("oaa")
        oaa.exerciseKey shouldBe "oap_finger_assisted"
        oaa.substitutedFrom shouldBe "oap_assisted_machine"
        oaa.progressionExcluded shouldBe true
        oaa.rows.first().fingers shouldBe 4
        oaa.rows.first().pin shouldBe null
    }

    @Test
    fun `B in the ladder variant`() {
        val s = normal().let { it.copy(vars = java.util.TreeMap(it.vars).also { v -> v["bVariant"] = dev.fitnessapp.algo.challenge.fitexpr.Values.str("ladder123") }) }
        val wpu = plan(s, "B").item("wpu")
        wpu.rows.map { it.targetReps } shouldBe listOf(1, 2, 3, 1, 2, 3, 1, 2, 3)
        wpu.rows.map { it.restS } shouldBe listOf(60, 60, 180, 60, 60, 180, 60, 60, 180)
    }
}
