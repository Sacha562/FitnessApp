package dev.fitnessapp.algo.planning.together

import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.planning.together.TogetherSupport.Someone
import dev.fitnessapp.algo.planning.together.TogetherSupport.catalog
import dev.fitnessapp.algo.planning.together.TogetherSupport.params
import dev.fitnessapp.algo.planning.together.TogetherSupport.plan
import dev.fitnessapp.algo.selection.pref.PrefTier
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.Random

/** What holds for every joint plan, on pairs of people drawn at random from fixed seeds: 27 is not tuned to the few people of [TogetherTest]. */
class TogetherPairsTest {
    private val heavy = listOf("chinup_weighted", "pullup_weighted", "oap_finger_assisted")
    private val light = listOf("active_hang_bar", "pallof_press", "face_pull_cable", "lat_pulldown_wide", "cable_external_rotation", "hanging_knee_raise", "leg_press_45")

    private fun <T> Random.pick(l: List<T>): T = l[nextInt(l.size)]

    /** A challenge session with a warm-up and two to five exercises, some of which the catalog does not know. */
    private fun block(r: Random, transitionS: Double): List<BlockItem> {
        val slugs = heavy.shuffled(r).take(1 + r.nextInt(2)) + light.shuffled(r).take(1 + r.nextInt(3))
        return listOf(BlockItem("warm", "scap_pull_bar", null, 1, 420.0, workS = 350.0, restS = 0.0, warmup = true)) + slugs.mapIndexed { i, s ->
            val sets = 2 + r.nextInt(4)
            val work = r.pick(listOf(20.0, 30.0, 45.0, 70.0))
            val rest = r.pick(listOf(30.0, 60.0, 90.0, 120.0, 180.0))
            val own = r.nextInt(10) == 0
            BlockItem("i$i", s.takeIf { !own }, "Something of its own".takeIf { own }, sets, catalog.exercise(s)!!.setupS + sets * (work + rest) - rest + transitionS, work, rest)
        }
    }

    private fun someone(r: Random, challenge: Boolean): Someone {
        val slugs = catalog.exercises.map { it.slug }
        return Someone(
            preset = r.pick(listOf("balanced", "pull_focus", "no_legs", "legs_only")),
            did = Groups.CANONICAL.filter { r.nextInt(3) == 0 }.associateWith { r.nextInt(12).toDouble() },
            readiness = Groups.CANONICAL.filter { r.nextInt(8) == 0 }.associateWith { 0.2 + 0.1 * r.nextInt(6) },
            prefs = slugs.filter { r.nextInt(8) == 0 }.associateWith { r.pick(PrefTier.entries) },
            owns = if (challenge || r.nextInt(5) == 0) TogetherSupport.PULLS else emptyList(),
            known = if (r.nextInt(3) == 0) slugs.filter { r.nextInt(100) < 60 }.toSet() else slugs.toSet(),
            done = slugs.filter { r.nextInt(4) == 0 }.toSet(),
            wish = if (r.nextInt(3) == 0) listOf("LEGS", "PUSH", "PULL", "CORE").filter { r.nextBoolean() }.toSet() else emptySet(),
            params = params.withNumbers(mapOf("time.rest_ratio" to r.pick(listOf(0.8, 1.0, 1.25)), "time.transition_s" to r.pick(listOf(45.0, 60.0, 90.0)))),
        )
    }

    @Test
    fun `whoever the two are, both can keep to the plan and both phones make the same one`() {
        val waited = (1..PAIRS).mapNotNull { seed ->
            withClue("pair $seed") {
                val r = Random(seed * 7919L + 13)
                val minutes = r.pick(listOf(45.0, 60.0, 75.0, 90.0))
                fun side(challenge: Boolean): TogetherSide {
                    val s = someone(r, challenge)
                    val block = if (challenge) block(r, s.params.double("time.transition_s")).let { b -> b.take(b.indices.last { n -> b.take(n + 1).sumOf { it.seconds } <= minutes * 60 } + 1) } else emptyList()
                    val left = minutes - block.sumOf { it.seconds } / 60 - 5
                    return s.side(minutes, block, addOnMin = if (challenge && r.nextInt(4) > 0) left else 0.0)
                }
                val a = side(seed % 4 != 0)
                val b = side(seed % 8 == 3)
                val p = plan(a, b, minutes)
                plan(b, a, minutes) shouldBe p?.copy(a = p.b, b = p.a)
                if (p != null) TogetherTest().check(p, a, b, minutes)
                seed.takeIf { p != null && p.a.steps.zip(a.block).any { (s, i) -> s.endS - s.startS > i.seconds + 0.11 } }
            }
        }
        withClue("challenge sessions with a longer rest for the friend's set") { waited.shouldNotBeEmpty() }
    }

    private companion object {
        const val PAIRS = 40
    }
}
