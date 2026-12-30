package dev.fitnessapp.algo.planning.together

import dev.fitnessapp.algo.core.det.Grid
import dev.fitnessapp.algo.planning.together.TogetherSupport.PULLS
import dev.fitnessapp.algo.planning.together.TogetherSupport.Someone
import dev.fitnessapp.algo.planning.together.TogetherSupport.catalog
import dev.fitnessapp.algo.planning.together.TogetherSupport.params
import dev.fitnessapp.algo.planning.together.TogetherSupport.plan
import dev.fitnessapp.algo.planning.together.TogetherSupport.pullBlock
import dev.fitnessapp.algo.planning.together.TogetherSupport.stations
import dev.fitnessapp.algo.selection.elig.Elig
import dev.fitnessapp.algo.selection.elig.EligContext
import dev.fitnessapp.algo.selection.pref.Pref
import dev.fitnessapp.algo.selection.pref.PrefRow
import dev.fitnessapp.algo.selection.pref.PrefTier
import dev.fitnessapp.algo.selection.substitute.SubInput
import dev.fitnessapp.algo.testing.TestCatalog
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** What the screens and the live session say about two people in the gym (ALGORITHMS_PLANNING 27.9). */
class PlacesTest {
    private val places = Places(stations, catalog, params)

    @Test
    fun `how close two exercises are is the same both ways`() {
        fun both(x: String?, y: String?, c: Closeness, station: String? = null) = withClue("$x and $y") {
            places.closeness(x, y) shouldBe c
            places.closeness(y, x) shouldBe c
            places.shared(x, y) shouldBe station
            places.shared(y, x) shouldBe station
        }
        both("bench_press_barbell", "bench_press_barbell", Closeness.SAME)
        both("triceps_pushdown_rope", "cable_crunch", Closeness.STATION, "cable_station")
        both("bench_press_barbell", "rdl_barbell", Closeness.NEAR)
        both("leg_press", "triceps_pushdown_rope", Closeness.APART)
        both("bench_press_barbell", "from_a_newer_catalog", Closeness.APART)
        both("bench_press_barbell", null, Closeness.APART)
        both(null, null, Closeness.APART)
    }

    @Test
    fun `the track of a plan holds the seconds the plan counted`() {
        val free = plan(Someone(did = mapOf("chest" to 4.0)).side(70.0), Someone().side(70.0), 70.0).shouldNotBeNull()
        val along = plan(Someone(owns = PULLS).side(80.0, pullBlock, addOnMin = 36.0), Someone().side(80.0), 80.0).shouldNotBeNull()
        for (p in listOf(free, along)) {
            val track = places.track(p.a, p.b)
            track.shouldNotBeEmpty()
            for (c in Closeness.entries) withClue(c) { Grid.s(track.filter { it.closeness == c }.sumOf { it.endS - it.startS }) shouldBe p.seconds.getValue(c) }
            track.zipWithNext().all { (x, y) -> x.endS <= y.startS } shouldBe true
            // Every step of both is in it, from its start to its end.
            for ((lane, own) in listOf<Pair<TogetherLane, (Stretch) -> Int?>>(p.a to { it.a }, p.b to { it.b })) lane.steps.forEachIndexed { i, s ->
                val mine = track.filter { own(it) == i }
                mine.first().startS shouldBe s.startS
                mine.last().endS shouldBe s.endS
                Grid.s(mine.sumOf { it.endS - it.startS }) shouldBe Grid.s(s.endS - s.startS)
            }
            // The other way round it is the same track.
            places.track(p.b, p.a) shouldBe track.map { it.copy(a = it.b, b = it.a) }
        }
        // While the owner of the challenge warms up on the bar, the friend has not started.
        places.track(along.a, along.b).first().let { it.a shouldBe 0; it.b.shouldBeNull(); it.closeness.shouldBeNull() }
    }

    @Test
    fun `after a friend's swap the same exercise is offered, else one beside them`() {
        val date = LocalDate.of(2026, 10, 9)
        val from = TestCatalog.ex("bench_press_barbell")
        fun follow(to: String, prefs: Map<String, PrefTier> = emptyMap(), inSession: Set<String> = setOf(from.slug), without: Set<String> = emptySet()): String? {
            val values = prefs.toSortedMap().mapValues { Pref.evaluate(PrefRow(it.value), emptyList(), date, params) }
            val pool = Elig.pool(catalog, EligContext(prefs = values), params).pool.filter { it.slug !in without }
            return TogetherUse.follow(to, SubInput(from, pool, inSession, prefs = values), places, catalog, params)?.slug
        }
        val machine = "machine_chest_press"
        val beside = "incline_machine_press" // on the same machine
        follow(machine) shouldBe machine
        withClue("liked or not, but not disliked") {
            follow(machine, mapOf(machine to PrefTier.LIKE)) shouldBe machine
            follow(machine, mapOf(machine to PrefTier.DISLIKE)) shouldBe beside
            follow(machine, mapOf(machine to PrefTier.NEVER)) shouldBe beside
            follow(machine, mapOf(machine to PrefTier.NEVER, beside to PrefTier.DISLIKE)).shouldBeNull()
        }
        withClue("the exercise is not for this person or in their session already") {
            follow(machine, without = setOf(machine)) shouldBe beside
            follow(machine, inSession = setOf(from.slug, machine)) shouldBe beside
            follow(machine, inSession = setOf(from.slug, machine, beside)).shouldBeNull()
        }
        withClue("a chest exercise on the same cable station") {
            val cable = follow("cable_crunch", without = setOf("cable_crunch")).shouldNotBeNull()
            places.closeness(cable, "cable_crunch") shouldBe Closeness.STATION
            (catalog.similarity(from, TestCatalog.ex(cable)) >= params.double("substitute.sim_min")) shouldBe true
            follow("cable_crunch", prefs = mapOf("cable_crunch" to PrefTier.NEVER, cable to PrefTier.DISLIKE)) shouldBe
                follow("cable_crunch", without = setOf("cable_crunch", cable))
        }
        withClue("back to the exercise this person still has") { follow(from.slug).shouldBeNull() }
    }
}
