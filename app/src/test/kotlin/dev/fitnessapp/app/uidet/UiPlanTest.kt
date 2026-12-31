package dev.fitnessapp.app.uidet

import dev.fitnessapp.algo.planning.together.Closeness.APART
import dev.fitnessapp.algo.planning.together.Closeness.NEAR
import dev.fitnessapp.algo.planning.together.Closeness.SAME
import dev.fitnessapp.algo.planning.together.Closeness.STATION
import dev.fitnessapp.app.ui.together.PlanCases
import dev.fitnessapp.app.ui.together.PlanCases.facts
import dev.fitnessapp.app.ui.together.PlanCases.lane
import dev.fitnessapp.app.ui.together.PlanCases.step
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** The joint plan in words and as two lines (UX 28.5, 28.6). */
class UiPlanTest {
    private fun sentence(same: Double = 0.0, station: Double = 0.0, near: Double = 0.0, apart: Double = 0.0) =
        UiPlan.sentence(UiPlan.shares(mapOf(SAME to same * 60, STATION to station * 60, NEAR to near * 60, APART to apart * 60)))

    @Test
    fun `how much of the session is together`() {
        sentence(same = 40.0, station = 12.0) shouldBe "Together the whole session."
        sentence(same = 10.0, station = 7.0, near = 22.0, apart = 20.0) shouldBe "Together for 17 of 59 min, close for 22 more."
        sentence(same = 17.0, apart = 42.0) shouldBe "Together for 17 of 59 min."
        sentence(near = 22.0, apart = 37.0) shouldBe "Close to each other for 22 of 59 min."
        sentence(apart = 40.0) shouldBe "Not close to each other this time."
        // They are never in the gym at the same time.
        sentence().shouldBeNull()
        // Rounded minutes never add up to more than the whole.
        UiPlan.shares(mapOf(SAME to 630.0, NEAR to 630.0)) shouldBe Shares(11, 10, 21)
    }

    @Test
    fun `each exercise says what the friend does unless it is the same`() {
        val p = PlanCases.free()
        p.sentence shouldBe "Together for 43 of 52 min, close for 9 more."
        p.rows.map { listOf(it.name, it.sets, it.closeness, it.friend) } shouldBe listOf(
            listOf("Bench press", "3 sets", SAME, null),
            listOf("Bulgarian split squat", "3 sets", SAME, null),
            listOf("Chest press machine", "3 sets", SAME, null),
            listOf("Leg extension", "3 sets", NEAR, "Sanne: seated leg curl"),
            listOf("Triceps pushdown, rope", "3 sets", STATION, "Sanne: kneeling cable crunch, same cable station"),
            listOf("Dumbbell lateral raise", "2 sets", null, "Sanne is done by then"),
        )
        p.leftOut shouldBe listOf("Sanne would like pull. It did not fit the two of you this time.")
    }

    @Test
    fun `a challenge session that stays is listed as it is, without its warm-up`() {
        val p = PlanCases.stays()
        p.rows.map { listOf(it.name, it.closeness, it.friend) } shouldBe listOf(
            listOf("Assisted one-arm pull-up (machine)", STATION, "Sanne: assisted pull-up (overhand, machine), same assisted pull-up machine, then lat pulldown (wide)"),
            // An exercise outside the catalog has no place, so nobody can be close to it.
            listOf("One-arm holds", APART, "Sanne: seated cable row (neutral)"),
            listOf("Dip, neutral handles", p.rows[2].closeness, "Sanne: cable curl, then face pull"),
            listOf("45\u00B0 leg press", SAME, null),
            listOf("Lying leg curl", SAME, null),
        )
        p.leftOut shouldBe listOf("You wished for pull. It is left out, because your challenge trains it already.", "You wished for core. It did not fit the two of you this time.")
    }

    @Test
    fun `only what the friend does for some minutes is named`() {
        val mine = lane(step("bench_press_barbell", 3, 5.0, 17.0), step("db_curl", 3, 17.0, 26.0), leftOut = listOf("LEGS", "CORE"))
        val theirs = lane(step("bench_press_barbell", 4, 5.0, 19.0), step("db_curl", 3, 19.0, 28.0))
        UiPlan.of(facts(mine, theirs)).let { p ->
            p.rows.map { it.friend } shouldBe listOf(null, null)
            p.leftOut shouldBe listOf("You wished for legs and core. They did not fit the two of you this time.")
        }
        val later = lane(step("bench_press_barbell", 4, 5.0, 21.0), step("db_curl", 3, 21.0, 30.0))
        UiPlan.of(facts(mine, later)).rows[1].let {
            it.closeness shouldBe SAME
            it.friend shouldBe "Sanne: bench press, then the same"
        }
        // Sanne warms up while the user's challenge session has begun; an exercise of their own has no name here.
        val block = lane(step("dip_neutral", 2, 0.0, 4.0, key = "a"), step("dip_neutral", 3, 4.0, 14.0, key = "b"), type = null)
        UiPlan.of(facts(block, lane(step(null, 3, 5.0, 14.0)))).rows.map { it.friend } shouldBe listOf("Sanne is still warming up", "Sanne: an exercise of their own")
        val warmsUp = lane(step("scap_pull_bar", 1, 0.0, 4.0, key = "w1", warmup = true), step("oa_dead_hang", 1, 4.0, 8.0, key = "w2", warmup = true), step("pullup_weighted", 3, 8.0, 20.0, key = "p"), type = null)
        UiPlan.of(facts(lane(step("bench_press_barbell", 3, 0.0, 14.0)), warmsUp)).rows.single().friend shouldBe "Sanne: warm-up, then weighted pull-up (overhand)"
    }

    @Test
    fun `two lines follow the closeness and end when each of the two is done`() {
        val s = PlanCases.free().strands.shouldNotBeNull()
        s.start shouldBe "18:00"
        s.end shouldBe "19:05"
        s.mine shouldBe 1f
        s.friend shouldBe (58.5 / 65).toFloat()
        // The time between two exercises keeps the distance of the one before it.
        s.pieces.map { it.closeness } shouldBe listOf(SAME, NEAR, STATION)
        s.pieces.first().from shouldBe 0f
        s.pieces.zipWithNext().all { (a, b) -> a.to == b.from } shouldBe true
        s.pieces.last().to shouldBe 1f
    }

    @Test
    fun `a change that is too short to see is not drawn`() {
        val mine = lane(step("bench_press_barbell", 3, 0.0, 10.0), step("leg_extension", 3, 10.0, 20.0), step("cable_curl", 3, 20.0, 30.0))
        // One minute on the same bench at the start, and one on the leg extension.
        val theirs = lane(step("db_curl", 1, 0.0, 1.0), step("bench_press_barbell", 3, 1.0, 11.0), step("leg_extension", 3, 11.0, 20.0), step("cable_crunch", 3, 20.0, 30.0))
        val s = UiPlan.of(facts(mine, theirs)).strands.shouldNotBeNull()
        s.pieces.map { it.closeness } shouldBe listOf(SAME, STATION)
        s.pieces.map { it.to } shouldBe listOf((20.0 / 30).toFloat(), 1f)
        UiPlan.of(facts(mine, lane(step("db_curl", 3, 30.0, 40.0)))).let { p ->
            p.strands.shouldBeNull()
            p.sentence.shouldBeNull()
            p.leftOut.shouldBeEmpty()
        }
    }

    @Test
    fun `names inside a sentence`() {
        mapOf(
            "Bench press" to "bench press", "Bulgarian split squat" to "Bulgarian split squat", "EZ-bar curl" to "EZ-bar curl", "T-bar row" to "T-bar row", "Push-up" to "push-up",
            "Triceps pushdown, V-bar" to "triceps pushdown (V-bar)", "Assisted pull-up (overhand, machine)" to "assisted pull-up (overhand, machine)", "Smith machine" to "Smith machine",
            "45\u00B0 leg press" to "45\u00B0 leg press",
        ).forEach { (name, inline) -> Words.inline(name) shouldBe inline }
    }
}
