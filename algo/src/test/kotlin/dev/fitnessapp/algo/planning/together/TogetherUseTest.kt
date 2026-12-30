package dev.fitnessapp.algo.planning.together

import dev.fitnessapp.algo.accounting.setcredit.SetCredit
import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.det.Grid
import dev.fitnessapp.algo.pipeline.TogetherSides
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.planning.allocator.W41Support
import dev.fitnessapp.algo.planning.together.TogetherSupport.PULLS
import dev.fitnessapp.algo.planning.together.TogetherSupport.Someone
import dev.fitnessapp.algo.planning.together.TogetherSupport.catalog
import dev.fitnessapp.algo.planning.together.TogetherSupport.params
import dev.fitnessapp.algo.planning.together.TogetherSupport.plan
import dev.fitnessapp.algo.planning.together.TogetherSupport.pullBlock
import dev.fitnessapp.algo.planning.together.TogetherSupport.stations
import dev.fitnessapp.algo.selection.pref.PrefTier
import dev.fitnessapp.algo.testing.TestCatalog
import io.kotest.assertions.withClue
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneOffset

/** What a phone does with a joint plan for its own user (ALGORITHMS_PLANNING 27.9). */
class TogetherUseTest {
    private val start = Instant.parse("2026-10-09T17:00:00Z")
    private fun fits(l: TogetherLane, s: TogetherSide, minutes: Double) = TogetherUse.fits(l, s, minutes, stations, catalog, params)
    private fun TogetherLane.change(i: Int, f: (TogetherStep) -> TogetherStep) = copy(steps = steps.mapIndexed { n, s -> if (n == i) f(s) else s })

    @Test
    fun `a plan with something the person cannot do is not used`() {
        val a = Someone(did = mapOf("chest" to 4.0)).side(70.0)
        val lane = plan(a, Someone().side(70.0), 70.0).shouldNotBeNull().a
        fits(lane, a, 70.0) shouldBe true
        withClue("an exercise this phone does not know") { fits(lane.change(1) { it.copy(slug = "from_a_newer_catalog") }, a, 70.0) shouldBe false }
        withClue("an exercise the person has excluded since") {
            for (s in lane.steps) fits(lane, Someone(did = mapOf("chest" to 4.0), prefs = mapOf(s.slug!! to PrefTier.NEVER)).side(70.0), 70.0) shouldBe false
        }
        withClue("muscles that recover") { fits(lane, Someone(readiness = Groups.CANONICAL.associateWith { 0.2 }).side(70.0), 70.0) shouldBe false }
        withClue("more sets than SEL-1 gives") { fits(lane.change(0) { it.copy(sets = 12) }, a, 70.0) shouldBe false }
        withClue("no sets") { fits(lane.change(0) { it.copy(sets = 0) }, a, 70.0) shouldBe false }
        withClue("the same exercise twice") { fits(lane.change(1) { it.copy(slug = lane.steps[0].slug) }, a, 70.0) shouldBe false }
        withClue("two at once") { fits(lane.change(1) { it.copy(startS = lane.steps[0].startS) }, a, 70.0) shouldBe false }
        withClue("a shorter visit") { fits(lane, a, 40.0) shouldBe false }
        withClue("no session type") { fits(lane.copy(type = null), a, 70.0) shouldBe false }
        withClue("a challenge session that is not the person's") { fits(lane.copy(steps = listOf(TogetherStep("chinup_weighted", 4, 0.0, 300.0, Closeness.APART, null, key = "heavy")) + lane.steps), a, 70.0) shouldBe false }
    }

    @Test
    fun `a challenge session stays exactly as it is`() {
        val a = Someone(owns = PULLS).side(80.0, pullBlock, addOnMin = 36.0)
        val lane = plan(a, Someone().side(80.0), 80.0).shouldNotBeNull().a
        fits(lane, a, 80.0) shouldBe true
        lane.steps.size shouldBe pullBlock.size + lane.steps.count { it.key == null }
        fits(lane.copy(steps = lane.steps.drop(1)), a, 80.0) shouldBe false
        fits(lane.change(1) { it.copy(sets = it.sets + 1) }, a, 80.0) shouldBe false
        fits(lane.change(3) { it.copy(slug = "cable_crunch") }, a, 80.0) shouldBe false
        // Another challenge session, or none: the plan was made for this one.
        fits(lane, Someone(owns = PULLS).side(80.0, pullBlock.take(3), addOnMin = 36.0), 80.0) shouldBe false
        fits(lane, Someone(owns = PULLS).side(80.0), 80.0) shouldBe false
        // Only the block is a whole session too.
        fits(lane.copy(addOn = null, steps = lane.steps.take(pullBlock.size)), a, 80.0) shouldBe true
        // The add-on slot keeps its set cap and its own exercises.
        val free = Someone(owns = PULLS).side(80.0).pool
        val outside = free.first { slug -> a.addOns.values.none { slug in it.only.orEmpty() } }
        fits(lane.change(pullBlock.size) { it.copy(slug = outside) }, a, 80.0) shouldBe false
    }

    @Test
    fun `a forbidden session tag is refused`() {
        val gap = Someone(owns = PULLS)
        fun side(tags: Set<String>) = TogetherSides.side(gap.input(70.0).let { i -> i.copy(requests = i.requests.mapValues { (_, r) -> r.copy(forbiddenSessionTags = tags, tagRules = W41Support.tagRules) }) }, catalog, params)
        val b = Someone(prefs = mapOf("rdl_barbell" to PrefTier.FAVORITE, "db_row_single_arm" to PrefTier.FAVORITE)).side(70.0)
        val lane = plan(side(emptySet()), b, 70.0).shouldNotBeNull().a
        val grip = lane.steps.filter { TestCatalog.ex(it.slug!!).gripDemand >= 2 }.sumOf { it.sets }
        (grip >= 2) shouldBe true
        fits(lane, side(emptySet()), 70.0) shouldBe true
        fits(lane, side(setOf("grip_heavy")), 70.0) shouldBe false
    }

    @Test
    fun `the planned sets give the volume the plan was made for`() {
        val a = Someone(did = mapOf("chest" to 4.0)).side(70.0)
        val lane = plan(a, Someone().side(70.0), 70.0).shouldNotBeNull().a
        val sets = TogetherUse.plannedSets("visit:1", lane, start, catalog, params)
        sets.size shouldBe lane.steps.sumOf { it.sets }
        sets.map { it.id }.distinct().size shouldBe sets.size
        sets.map { it.sessionId }.distinct() shouldBe listOf("visit:1")
        sets.first().ts shouldBe start.plusMillis(Math.round(lane.steps.first().startS * 1000))
        val fs = sets.map { SetCredit.credit(it, TestCatalog.ex(it.exerciseSlug), catalog, null, ZoneOffset.UTC, params).fs }
        for (g in Groups.CANONICAL) withClue(g) {
            val planned = lane.steps.sumOf { s ->
                val e = TestCatalog.ex(s.slug!!)
                val c = catalog.groupCoeff(e, g)
                val hold = e.contraction == "isometric" || e.contraction == "hang"
                if (c < params.double("setcredit.min_hyp_coeff") || (e.contraction == "hang" && g != "forearms")) 0.0 else s.sets * c * (if (hold) params.double("setcredit.hold_factor_long") else 1.0)
            }
            Grid.ratio(fs.sumOf { it[g] ?: 0.0 }) shouldBe Grid.ratio(planned)
        }
    }

    @Test
    fun `the challenge session's own sets are not counted twice`() {
        val a = Someone(owns = PULLS).side(80.0, pullBlock, addOnMin = 36.0)
        val lane = plan(a, Someone().side(80.0), 80.0).shouldNotBeNull().a
        val sets = TogetherUse.plannedSets("visit:1", lane, start, catalog, params)
        sets.shouldNotBeEmpty()
        sets.map { it.exerciseSlug }.toSet() shouldBe lane.steps.filter { it.key == null }.map { it.slug }.toSet()
        TogetherUse.plannedSets("visit:1", lane.copy(steps = lane.steps.take(pullBlock.size)), start, catalog, params).shouldBeEmpty()
    }

    @Test
    fun `the input document carries the side and the inviter's gym`() {
        val side = Someone(wish = setOf("LEGS")).side(60.0)
        fun again(i: VisitInput) = TogetherJson.input(Json.parseToJsonElement(TogetherJson.encode(i).toString()).jsonObject)
        for (i in listOf(VisitInput(side), VisitInput(side, stations), VisitInput(side, emptySet()))) again(i) shouldBe i
        val newer = TogetherJson.encode(VisitInput(side)).toString().replaceFirst("\"v\":1", "\"v\":2")
        shouldThrow<IllegalArgumentException> { TogetherJson.input(Json.parseToJsonElement(newer).jsonObject) }
        side.needs.keys shouldBe SessionType.entries.filter { it in side.needs }.toSet()
    }
}
