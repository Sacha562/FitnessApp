package dev.fitnessapp.algo.pipeline

import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.planning.allocator.Allocator
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.planning.allocator.W41Support
import dev.fitnessapp.algo.selection.elig.Elig
import dev.fitnessapp.algo.selection.elig.EligContext
import dev.fitnessapp.algo.selection.elig.EligReason
import dev.fitnessapp.algo.selection.elig.HardWindow
import dev.fitnessapp.algo.selection.elig.LightPullRule
import dev.fitnessapp.algo.selection.time.WarmupKind
import dev.fitnessapp.algo.testing.TestCatalog
import dev.fitnessapp.algo.testing.TestParams
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.doubles.shouldBeLessThanOrEqual
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** A user's own mix of families (D166, ALGORITHMS_PLANNING 7.10): always trained, within the time, never past safety. */
class PickTest {
    private val params = TestParams.defaults()
    private val catalog = TestCatalog.catalog
    private val targets = W41Support.targets(params)
    private val safetyTags = setOf("grip_heavy", "elbow_flexor_heavy")

    private val mixes: List<Set<String>> = (1..15).map { m -> listOf("LEGS", "PUSH", "PULL", "CORE").filterIndexed { i, _ -> m and (1 shl i) != 0 }.toSet() }

    /** A general day right before a challenge session: every challenge limit is on. */
    private fun protectedDay(budget: Double, injury: Boolean = false, vBefore: Map<String, Double> = W41Support.vBefore) = BuildRequest(
        type = SessionType.LEGS, start = W41Support.friStart, budgetMin = budget, warmup = WarmupKind.GENERAL, targets = targets, vBefore = vBefore,
        opp = Groups.CANONICAL.associateWith { 1 }, readiness = W41Support.friReadiness,
        elig = EligContext(
            gapDay = true, forbiddenSessionTags = W41Support.gapDayTags.sorted(), lightPull = LightPullRule(1, 0.5),
            hardWindows = listOf(HardWindow("before", W41Support.owned, listOf("brachialis"))),
            jointFlags = if (injury) mapOf("elbow_medial" to 3) else emptyMap(),
            forbidExerciseTags = if (injury) listOf("unilateral_pull", "eccentric") else emptyList(),
        ),
        forbiddenGroups = W41Support.owned.toSet(), forbiddenSessionTags = W41Support.gapDayTags, tagRules = W41Support.tagRules,
    )

    private fun BuildResult.families(): Set<String> = exercises.mapNotNull { Elig.primaryGroup(TestCatalog.ex(it.slug), catalog) }.map { Groups.familyOf(it) }.toSet()

    private fun check(vBefore: Map<String, Double>, injury: Boolean) {
        for (mix in mixes) for (budget in listOf(45.0, 60.0, 75.0, 90.0, 180.0)) {
            val safety = if (injury) safetyTags else emptySet()
            val r = Building.build(Building.pick(protectedDay(budget, injury, vBefore), mix, safety, params), catalog, params)
            withClue("$mix in $budget min: ${r.exercises.map { it.slug }}") {
                r.empty.shouldBeNull()
                (mix - r.families()).shouldBeEmpty()
                r.estMin shouldBeLessThanOrEqual budget
            }
            if (injury) for (x in r.exercises) withClue("$mix in $budget min: ${x.slug}") {
                val e = TestCatalog.ex(x.slug)
                e.js("elbow_medial") shouldBe 0
                catalog.effectiveTags(e).filter { it in safetyTags || it == "unilateral_pull" || it == "eccentric" }.shouldBeEmpty()
                if (Elig.primaryGroup(e, catalog)?.let { Groups.familyOf(it) } == "PULL") e.laterality shouldBe "bilateral"
            }
        }
    }

    @Test
    fun `every mix trains every picked family within its time on a protected day`() = check(W41Support.vBefore, injury = false)

    @Test
    fun `every mix trains every picked family when the week's targets are met`() = check(targets.groups.mapValues { it.value.t + 5.0 }, injury = false)

    @Test
    fun `during an injury protocol every mix stays free of its forbidden work`() = check(W41Support.vBefore, injury = true)

    @Test
    fun `a mix without pull keeps the day's limits on pull work`() {
        val req = Building.pick(protectedDay(75.0), setOf("LEGS", "PUSH"), emptySet(), params)
        req.type shouldBe SessionType.PUSH_LEGS
        req.forbiddenGroups shouldBe W41Support.owned.toSet()
        req.forbiddenSessionTags shouldBe W41Support.gapDayTags
        req.elig.gapDay shouldBe true
        req.elig.hardWindows.size shouldBe 1
        Building.build(req, catalog, params).families().contains("PULL") shouldBe false
    }

    @Test
    fun `a recommended session is not touched by the pick rules`() {
        val req = protectedDay(75.0).copy(type = SessionType.PULL)
        Building.allocate(req, catalog, params).dropped.map { it.reason } shouldContain "COVERED_BY_CHALLENGE"
        Allocator.pickTargets(targets, emptySet(), params) shouldBe targets
    }

    @Test
    fun `a skipped group stays out, a family with only skipped groups is trained`() {
        val skipTraps = targets.copy(groups = targets.groups + ("upper_traps" to targets.groups.getValue("upper_traps").copy(goal = "skip", status = "skip", t = 0.0)))
        Allocator.pickTargets(skipTraps, setOf("PULL"), params).groups.getValue("upper_traps").status shouldBe "skip"
        val skipCore = targets.copy(groups = targets.groups.mapValues { (g, gt) -> if (Groups.familyOf(g) == "CORE") gt.copy(goal = "skip", status = "skip", t = 0.0) else gt })
        Allocator.pickTargets(skipCore, setOf("CORE"), params).groups.getValue("abs").status shouldBe "maintain"
        val r = Building.build(Building.pick(protectedDay(60.0).copy(targets = skipCore), setOf("CORE"), emptySet(), params), catalog, params)
        r.exercises.shouldNotBeEmpty()
    }

    @Test
    fun `core is named when it was picked next to other parts`() {
        Allocator.label(mapOf("quads" to 3.0, "abs" to 2.0), addon = false, core = true) shouldBe "Legs + core"
        Allocator.label(mapOf("quads" to 3.0, "abs" to 2.0), addon = false) shouldBe "Legs"
        SessionType.ofFamilies(setOf("LEGS", "CORE")) shouldBe SessionType.LEGS
        SessionType.ofFamilies(setOf("CORE")) shouldBe SessionType.CORE
        mixes.map { SessionType.ofFamilies(it) }.toSet() shouldBe SessionType.entries.toSet()
    }

    @Test
    fun `a pick is deterministic`() {
        val req = Building.pick(protectedDay(60.0), setOf("PUSH", "PULL", "CORE"), emptySet(), params)
        Building.build(req, catalog, params) shouldBe Building.build(req, catalog, params)
    }

    @Test
    fun `a ban on one-arm pulls also removes the general one-arm rows`() {
        val row = TestCatalog.ex("db_row_single_arm")
        Elig.reason(row, catalog, EligContext(), params).shouldBeNull()
        Elig.reason(row, catalog, EligContext(forbidExerciseTags = listOf("unilateral_pull")), params) shouldBe EligReason.SAFETY_TAG
        Elig.reason(TestCatalog.ex("seated_cable_row_neutral"), catalog, EligContext(forbidExerciseTags = listOf("unilateral_pull")), params).shouldBeNull()
    }
}
