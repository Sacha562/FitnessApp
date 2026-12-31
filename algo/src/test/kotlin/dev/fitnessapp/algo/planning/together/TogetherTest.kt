package dev.fitnessapp.algo.planning.together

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
import dev.fitnessapp.algo.planning.together.TogetherSupport.share
import dev.fitnessapp.algo.planning.together.TogetherSupport.stations
import dev.fitnessapp.algo.selection.elig.Elig
import dev.fitnessapp.algo.selection.pref.PrefTier
import dev.fitnessapp.algo.selection.select.Select
import dev.fitnessapp.algo.selection.time.TimeModel
import dev.fitnessapp.algo.selection.time.WarmupKind
import dev.fitnessapp.algo.testing.TestCatalog
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.doubles.shouldBeGreaterThan
import io.kotest.matchers.doubles.shouldBeGreaterThanOrEqual
import io.kotest.matchers.doubles.shouldBeLessThanOrEqual
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test

/** TOG-1 (ALGORITHMS_PLANNING 27): one plan for two people, on made-up people. */
class TogetherTest {
    private fun parts(l: TogetherLane): Set<String> = l.steps.filter { it.key == null }.mapNotNull { s -> Elig.primaryGroup(TestCatalog.ex(s.slug!!), catalog)?.let { Groups.familyOf(it) } }.toSet()

    /** What must hold for every plan, whoever the two are. */
    internal fun check(p: TogetherPlan, a: TogetherSide, b: TogetherSide, minutes: Double) {
        for ((lane, side, other) in listOf(Triple(p.a, a, p.b), Triple(p.b, b, p.a))) {
            val own = lane.steps.filter { it.key == null }
            val needs = if (side.block.isEmpty()) lane.type?.let { side.needs.getValue(it) } else lane.addOn?.let { side.addOns.getValue(it) }
            withClue("the block stays as it is, but for rests that last until the friend's set on the same station is done") {
                lane.steps.filter { it.key != null }.map { it.key } shouldBe side.block.map { it.key }
                for ((s, i) in lane.steps.zip(side.block)) {
                    s.slug shouldBe i.slug
                    s.sets shouldBe i.sets
                    val longer = s.endS - s.startS - i.seconds
                    longer shouldBeGreaterThan -0.11
                    if (longer > 0.11) other.steps.any { it.key == null && it.startS < s.endS && it.endS > s.startS && Turns.share(it.slug!!, s.slug!!) } shouldBe true
                }
            }
            withClue("one exercise at a time, within the agreed length") {
                lane.steps.zipWithNext().all { (x, y) -> y.startS >= x.endS - 0.05 } shouldBe true
                lane.steps.lastOrNull()?.let { it.endS shouldBeLessThanOrEqual minutes * 60 + 0.05 }
            }
            withClue("only what the side allows: ${own.map { it.slug }}") {
                own.all { it.slug in side.pool || it.slug in needs!!.unlocked } shouldBe true
                own.map { it.slug }.distinct().size shouldBe own.size
                own.groupBy { TestCatalog.ex(it.slug!!).pattern }.all { it.value.size <= params.int("select.max_per_pattern") } shouldBe true
                (own.size <= params.int("select.max_ex")) shouldBe true
                needs?.only?.let { only -> own.all { it.slug in only } shouldBe true }
                needs?.maxSets?.let { (own.sumOf { s -> s.sets } <= it) shouldBe true }
            }
            withClue("the person's own phone accepts it") { TogetherUse.fits(lane, side, minutes, stations, catalog, params) shouldBe true }
        }
        // Two challenge sessions at the same time keep the times each has alone (27.8).
        if (a.block.isEmpty() || b.block.isEmpty()) withClue("both can keep to it, also where they take turns") { Turns.possible(p, a, b) shouldBe true }
        for ((x, y) in listOf(p.a to p.b, p.b to p.a)) for (s in x.steps) {
            val other = s.with?.let { y.steps[it] } ?: continue
            if (s.closeness == Closeness.SAME) other.slug shouldBe s.slug
            (minOf(s.endS, other.endS) > maxOf(s.startS, other.startS)) shouldBe true
        }
    }

    @Test
    fun `two people without a challenge mostly do the same exercises`() {
        val a = Someone(did = mapOf("chest" to 4.0)).side(70.0)
        val b = Someone(preset = "pull_focus", did = mapOf("quads" to 3.0)).side(70.0)
        val p = plan(a, b, 70.0).shouldNotBeNull()
        check(p, a, b, 70.0)
        share(p, Closeness.SAME) shouldBeGreaterThanOrEqual 0.6
        share(p, Closeness.APART) shouldBeLessThanOrEqual 0.1
        p.minutes shouldBeGreaterThan 50.0
        // A shared exercise starts at the same moment with the same sets for both.
        for (s in p.a.steps.filter { it.closeness == Closeness.SAME }) {
            val o = p.b.steps[s.with!!]
            o.sets shouldBe s.sets
            o.startS shouldBe s.startS
            o.endS shouldBe s.endS
        }
        p.a.value shouldBeGreaterThan 0.5
        p.b.value shouldBeGreaterThan 0.5
    }

    @Test
    fun `the plan prefers what both like`() {
        val both = mapOf("bench_press_barbell" to PrefTier.FAVORITE, "leg_press_45" to PrefTier.FAVORITE)
        val a = Someone(prefs = both + ("tbar_row" to PrefTier.LIKE)).side(60.0)
        val b = Someone(prefs = both).side(60.0)
        val p = plan(a, b, 60.0).shouldNotBeNull()
        check(p, a, b, 60.0)
        val shared = p.a.steps.filter { it.closeness == Closeness.SAME }.map { it.slug }
        (shared.contains("bench_press_barbell") || shared.contains("leg_press_45")) shouldBe true
    }

    @Test
    fun `an exercise one of them never does or dislikes is not shared`() {
        val base = plan(Someone().side(60.0), Someone().side(60.0), 60.0).shouldNotBeNull()
        val shared = base.a.steps.filter { it.closeness == Closeness.SAME }.map { it.slug!! }
        shared.shouldNotBeEmpty()
        for (tier in listOf(PrefTier.NEVER, PrefTier.DISLIKE)) {
            val a = Someone(prefs = shared.associateWith { tier }).side(60.0)
            val b = Someone().side(60.0)
            shared.forEach { a.pool shouldNotContain it }
            val p = plan(a, b, 60.0).shouldNotBeNull()
            check(p, a, b, 60.0)
            p.a.steps.filter { it.closeness == Closeness.SAME }.map { it.slug } .forEach { shared shouldNotContain it }
        }
    }

    @Test
    fun `an exercise somebody dislikes but may need is no way to be together`() {
        val a = Someone(owns = PULLS, known = setOf("leg_press_calf_raise", "single_arm_cable_pushdown")).side(60.0, before, addOnMin = 40.0)
        fun friend(prefs: Map<String, PrefTier>) = Someone(prefs = prefs, known = setOf("leg_press_calf_raise", "cable_rear_delt_fly")).side(60.0)
        fun shared(b: TogetherSide): List<Pair<String, Closeness>> = plan(a, b, 60.0).shouldNotBeNull().let { p ->
            check(p, a, b, 60.0)
            TogetherSupport.track(p.b, p.a).map { p.b.steps[it.a!!].slug!! to it.closeness!! }.filter { it.second <= Closeness.STATION }.distinct()
        }
        shared(friend(emptyMap())) shouldContain ("leg_press_calf_raise" to Closeness.SAME)
        // Nothing for the calves that they like, so the one exercise that does the most for them may be used (C26).
        val b = friend(catalog.exercises.filter { catalog.groupCoeff(it, "calves") >= 0.5 }.associate { it.slug to PrefTier.DISLIKE })
        b.needs.values.any { "leg_press_calf_raise" in it.unlocked } shouldBe true
        shared(b) shouldBe listOf("cable_rear_delt_fly" to Closeness.STATION)
    }

    @Test
    fun `a challenge session stays and the friend trains along it`() {
        val a = Someone(owns = PULLS).side(60.0, pullBlock)
        val b = Someone().side(60.0)
        val p = plan(a, b, 60.0).shouldNotBeNull()
        check(p, a, b, 60.0)
        p.a.type.shouldBeNull()
        p.a.addOn.shouldBeNull()
        p.a.steps.map { it.key } shouldBe listOf("warm", "heavy", "own", "cable")
        p.a.steps[2].name shouldBe "Holds on the small bar"
        p.b.steps.shouldNotBeEmpty()
        // The friend starts after the general warm-up and shares a station or an exercise somewhere along the block.
        p.b.steps.first().startS shouldBeGreaterThanOrEqual TimeModel.warmupSeconds(WarmupKind.GENERAL, params)
        (share(p, Closeness.SAME) + share(p, Closeness.STATION)) shouldBeGreaterThan 0.1
        // The same visit from the other side is the same plan with the lanes swapped.
        val q = plan(b, a, 60.0).shouldNotBeNull()
        q.a.steps shouldBe p.b.steps
        q.b.steps shouldBe p.a.steps
    }

    /** The first 15 minutes of a challenge session, in which nobody else needs its stations. */
    private val before = listOf(pullBlock[0], pullBlock[2])

    @Test
    fun `beside a challenge session a station is used in turns, and its rests last until the friend is done`() {
        val a = Someone(owns = PULLS).side(45.0, before + BlockItem("cable", "face_pull_cable", null, 4, 445.0, workS = 40.0, restS = 60.0))
        val b = Someone(known = setOf("cable_crunch")).side(45.0)
        val p = plan(a, b, 45.0).shouldNotBeNull()
        check(p, a, b, 45.0)
        // Both begin at 15:00 with 45 s of setting up. A set of the first takes 40 s and one of the friend 35 s, with 28 s to change
        // over on a cable station for another exercise. That is 131 s a round, 31 more than the first takes alone.
        val crunch = p.b.steps.single()
        crunch.sets shouldBe 3
        crunch.startS shouldBe 900.0
        crunch.endS shouldBe 900.0 + 45 + 2 * 131 + 40 + 28 + 35 + 60
        val cable = p.a.steps.last()
        cable.startS shouldBe 900.0
        cable.endS shouldBe 900.0 + 445 + 3 * 31
        TogetherSupport.track(p.b, p.a).last().closeness shouldBe Closeness.STATION
    }

    @Test
    fun `in a long rest of a challenge session the friend does two sets, and nobody waits`() {
        val a = Someone(owns = PULLS).side(45.0, before + pullBlock[1])
        val b = Someone(known = setOf("hanging_knee_raise")).side(45.0)
        val p = plan(a, b, 45.0).shouldNotBeNull()
        check(p, a, b, 45.0)
        // The first set is done while the other sets up for 90 s; the next two fit into the rest of 210 s after the first heavy set.
        val raise = p.b.steps.single()
        raise.sets shouldBe 3
        raise.startS shouldBe 900.0
        raise.endS shouldBe 900.0 + 90 + 30 + 28 + 35 + 60 + 35 + 60
        p.a.steps.last().let { it.startS to it.endS } shouldBe (900.0 to 1800.0)
    }

    @Test
    fun `whoever could begin earlier waits until the friend is done on the station`() {
        val a = Someone(owns = PULLS, known = setOf("smith_shoulder_press", "lean_away_lateral_raise")).side(45.0, before, addOnMin = 25.0)
        val b = Someone(known = setOf("smith_incline_press", "db_row_single_arm")).side(45.0)
        val p = plan(a, b, 45.0).shouldNotBeNull()
        check(p, a, b, 45.0)
        // The warm-up for the add-on is over at 17:58, while the friend is still on the Smith machine.
        val press = p.b.steps.first()
        press.slug shouldBe "smith_incline_press"
        (press.endS > 900.0 + TimeModel.warmupSeconds(WarmupKind.ADDON, params)) shouldBe true
        p.a.steps.single { it.slug == "smith_shoulder_press" }.startS shouldBeGreaterThanOrEqual press.endS
    }

    @Test
    fun `after the challenge session the add-on is planned together`() {
        val a = Someone(owns = PULLS).side(80.0, pullBlock, addOnMin = 36.0)
        val b = Someone().side(80.0)
        val p = plan(a, b, 80.0).shouldNotBeNull()
        check(p, a, b, 80.0)
        p.a.addOn.shouldNotBeNull()
        val end = pullBlock.sumOf { it.seconds }
        val added = p.a.steps.drop(pullBlock.size)
        added.shouldNotBeEmpty()
        (added.sumOf { it.sets } <= 4) shouldBe true
        added.first().startS shouldBeGreaterThanOrEqual end + TimeModel.warmupSeconds(WarmupKind.ADDON, params) - 0.05
        added.last().endS shouldBeLessThanOrEqual end + 36 * 60 + 0.05
        added.map { it.slug } shouldNotContain "face_pull_cable"
        added.any { it.closeness == Closeness.SAME } shouldBe true
    }

    @Test
    fun `two challenge sessions both stay and only the rest is planned`() {
        val a = Someone(owns = PULLS).side(80.0, pullBlock, addOnMin = 36.0)
        val short = pullBlock.take(3)
        val b = Someone(owns = PULLS).side(80.0, short, addOnMin = 45.0)
        val p = plan(a, b, 80.0).shouldNotBeNull()
        check(p, a, b, 80.0)
        p.a.type.shouldBeNull()
        p.b.type.shouldBeNull()
        p.b.steps.take(3).map { it.key } shouldBe listOf("warm", "heavy", "own")
        p.b.addOn.shouldNotBeNull()
        // Without room for more, both blocks are the whole plan.
        val only = plan(Someone(owns = PULLS).side(45.0, pullBlock), Someone(owns = PULLS).side(45.0, short), 45.0).shouldNotBeNull()
        only.a.steps.size shouldBe 4
        only.b.steps.size shouldBe 3
        only.seconds.getValue(Closeness.SAME) shouldBeGreaterThan 1000.0
    }

    @Test
    fun `what both ask for is all they train besides core`() {
        for (part in listOf("LEGS", "PUSH", "PULL")) {
            val a = Someone(did = mapOf("quads" to 20.0, "hamstrings" to 20.0, "glutes" to 20.0), wish = setOf(part)).side(60.0)
            val b = Someone(wish = setOf(part)).side(60.0)
            val p = plan(a, b, 60.0).shouldNotBeNull()
            check(p, a, b, 60.0)
            withClue(part) {
                (parts(p.a) - "CORE") shouldBe setOf(part)
                (parts(p.b) - "CORE") shouldBe setOf(part)
                p.a.leftOut.shouldBeEmpty()
            }
        }
    }

    @Test
    fun `two different wishes are both trained`() {
        val a = Someone(wish = setOf("PUSH")).side(75.0)
        val b = Someone(wish = setOf("LEGS")).side(75.0)
        val p = plan(a, b, 75.0).shouldNotBeNull()
        check(p, a, b, 75.0)
        parts(p.a) shouldContain "PUSH"
        parts(p.b) shouldContain "LEGS"
        p.a.leftOut.shouldBeEmpty()
        p.b.leftOut.shouldBeEmpty()
    }

    @Test
    fun `a wish does not cost the other the exercises after their challenge session`() {
        for (minutes in listOf(70.0, 80.0, 90.0)) withClue("$minutes min") {
            val a = Someone(owns = PULLS).side(minutes, pullBlock, addOnMin = minutes - 43)
            val b = Someone(owns = PULLS, wish = setOf("CORE")).side(minutes, pullBlock.take(2), addOnMin = minutes - 28)
            val p = plan(a, b, minutes).shouldNotBeNull()
            check(p, a, b, minutes)
            parts(p.b) shouldContain "CORE"
            p.a.addOn.shouldNotBeNull()
        }
    }

    @Test
    fun `one wish leads the visit when the other has none`() {
        fun setsIn(l: TogetherLane, part: String): Double {
            val sets = l.steps.groupBy { s -> Elig.primaryGroup(TestCatalog.ex(s.slug!!), catalog)?.let { Groups.familyOf(it) } }.mapValues { (_, x) -> x.sumOf { it.sets } }
            return (sets[part] ?: 0).toDouble() / sets.filterKeys { it != "CORE" }.values.sum()
        }
        val b = Someone(did = mapOf("chest" to 3.0)).side(75.0)
        val without = plan(Someone().side(75.0), b, 75.0).shouldNotBeNull()
        for (part in listOf("LEGS", "PUSH", "PULL")) withClue(part) {
            val a = Someone(wish = setOf(part)).side(75.0)
            val p = plan(a, b, 75.0).shouldNotBeNull()
            check(p, a, b, 75.0)
            setsIn(p.a, part) shouldBeGreaterThanOrEqual 0.4
            setsIn(p.a, part) shouldBeGreaterThanOrEqual setsIn(without.a, part)
            p.b.value shouldBeGreaterThan 0.4
        }
    }

    @Test
    fun `a wish lowers the need for other parts, but not when nothing of it can be trained`() {
        val full = Someone().side(60.0).needs.getValue(SessionType.PUSH_LEGS).target
        val asked = Someone(wish = setOf("LEGS")).side(60.0).needs.getValue(SessionType.PUSH_LEGS).target
        asked.getValue("chest") shouldBe Grid.ratio(params.double("together.unasked") * full.getValue("chest"))
        asked.getValue("quads") shouldBeGreaterThanOrEqual full.getValue("quads")
        val legs = Groups.FAMILIES.getValue("LEGS").associateWith { 0.1 }
        val tired = Someone(readiness = legs).side(60.0).needs.getValue(SessionType.PUSH).target
        Someone(readiness = legs, wish = setOf("LEGS")).side(60.0).needs.getValue(SessionType.PUSH).target.getValue("chest") shouldBe tired.getValue("chest")
    }

    @Test
    fun `a wished part the challenge keeps for itself is left out and named`() {
        val pull = Groups.FAMILIES.getValue("PULL")
        val a = Someone(owns = pull, wish = setOf("PULL")).side(60.0)
        val b = Someone(wish = setOf("PULL")).side(60.0)
        val p = plan(a, b, 60.0).shouldNotBeNull()
        check(p, a, b, 60.0)
        p.a.leftOut shouldBe listOf("PULL")
        parts(p.a) shouldNotContain "PULL"
    }

    @Test
    fun `someone whose week is done still gets a whole visit`() {
        val full = Groups.CANONICAL.associateWith { 14.0 }
        val a = Someone(did = full).side(60.0)
        a.needs.keys.shouldNotBeEmpty()
        val b = Someone().side(60.0)
        val p = plan(a, b, 60.0).shouldNotBeNull()
        check(p, a, b, 60.0)
        p.a.steps.last().endS shouldBeGreaterThan 35 * 60.0
    }

    @Test
    fun `without anything to train there is no plan`() {
        val tired = Someone(readiness = Groups.CANONICAL.associateWith { 0.1 })
        plan(tired.side(60.0), Someone().side(60.0), 60.0).shouldBeNull()
        plan(tired.side(60.0), Someone(owns = PULLS).side(60.0, pullBlock), 60.0).shouldBeNull()
    }

    @Test
    fun `muscles that recover or belong to the challenge are not trained directly, for the friend's sake neither`() {
        val a = Someone(owns = PULLS, readiness = mapOf("quads" to 0.3, "chest" to 0.4)).side(70.0)
        val direct = params.double("elig.avail_coeff")
        a.pool.shouldNotBeEmpty()
        for (slug in a.pool) for (g in listOf("quads", "chest")) withClue("$slug trains $g") { (catalog.groupCoeff(TestCatalog.ex(slug), g) < direct) shouldBe true }
        for (slug in a.pool) withClue(slug) { (Elig.primaryGroup(TestCatalog.ex(slug), catalog) !in PULLS) shouldBe true }
        val b = Someone(wish = setOf("LEGS")).side(70.0)
        check(plan(a, b, 70.0).shouldNotBeNull(), a, b, 70.0)
    }

    @Test
    fun `a lift with the full bodyweight needs to be known, other exercises do not`() {
        val never = Someone().side(60.0).pool
        val did = Someone(done = setOf("pullup_bw")).side(60.0).pool
        never shouldNotContain "pullup_bw"
        did shouldContain "pullup_bw"
        never shouldContain "lat_pulldown_wide"
        never.none { TestCatalog.ex(it).loadMode in setOf("bodyweight", "bodyweight_plus_external") && TestCatalog.ex(it).mechanics == "compound" } shouldBe true
        // Hanging from the bar takes the whole weight as well, with one joint or none moving. A back extension does not.
        val hangs = listOf("scap_pull_bar", "active_hang_bar", "one_arm_dead_hang_bar")
        val hung = Someone(done = hangs.toSet()).side(60.0).pool
        for (slug in hangs) withClue(slug) {
            never shouldNotContain slug
            hung shouldContain slug
        }
        never shouldContain "back_extension_45"
    }

    @Test
    fun `a regular exercise that is not possible that day is not told to the friend`() {
        val regular = setOf("bench_press_barbell", "leg_press_45", "lat_pulldown_wide", "db_fly")
        val sides = listOf(Someone(), Someone(prefs = mapOf("bench_press_barbell" to PrefTier.NEVER), readiness = mapOf("quads" to 0.3))).map { s ->
            TogetherSides.side(s.input(60.0).let { i -> i.copy(requests = i.requests.mapValues { (_, r) -> r.copy(history = regular - "db_fly", anchors = listOf("db_fly")) }) }, catalog, params)
        }
        sides[0].regular shouldBe regular
        sides[1].regular shouldBe setOf("db_fly", "lat_pulldown_wide")
    }

    @Test
    fun `exercises the other phone does not know stay out`() {
        val known = catalog.exercises.map { it.slug }.filter { it != "leg_press_45" }.toSet()
        Someone().side(60.0).pool shouldContain "leg_press_45"
        Someone(known = known).side(60.0).pool shouldNotContain "leg_press_45"
    }

    @Test
    fun `mild pain in a joint lowers what loads it, without saying why`() {
        val plain = Someone().side(60.0)
        val sore = Someone(joints = mapOf("elbow_medial" to 1)).side(60.0)
        plain.suits shouldBe emptyMap()
        sore.suits.shouldNotBeNull()
        sore.suits.keys.shouldNotBeEmpty()
        sore.suits.values.all { it in 0.1..1.0 } shouldBe true
        TogetherJson.encode(sore).toString().contains("elbow") shouldBe false
    }

    @Test
    fun `closeness levels`() {
        val k = JointParams(params)
        val keys = stations.toList()
        val traits = catalog.exercises.mapIndexed { i, e -> Trait(i, e, catalog, keys, k) }.associateBy { it.e.slug }
        fun level(x: String, y: String) = traits.getValue(x).closeness(traits.getValue(y)).also { it shouldBe traits.getValue(y).closeness(traits.getValue(x)) }
        level("triceps_pushdown_rope", "triceps_pushdown_rope") shouldBe Closeness.SAME
        level("triceps_pushdown_rope", "cable_crunch") shouldBe Closeness.STATION
        level("triceps_pushdown_rope", "lat_pulldown_wide") shouldBe Closeness.NEAR
        level("triceps_pushdown_rope", "leg_press_45") shouldBe Closeness.APART
        // Two barbells are two places next to each other, and an exercise on the floor can be done anywhere.
        level("rdl_barbell", "barbell_row_pronated") shouldBe Closeness.NEAR
        level("side_plank", "leg_press_45") shouldBe Closeness.NEAR
    }

    @Test
    fun `an exercise takes as long as TIME-1 says`() {
        val side = Someone(params = params.withNumbers(mapOf("time.rest_ratio" to 1.3, "time.transition_s" to 95.0))).side(60.0)
        side.restRatio shouldBe 1.3
        val k = JointParams(params)
        val traits = catalog.exercises.mapIndexed { i, e -> Trait(i, e, catalog, stations.toList(), k) }
        val pace = params.withNumbers(mapOf("time.rest_ratio" to side.restRatio, "time.transition_s" to side.transitionS))
        val p = Person(side, side.needs.getValue(SessionType.FULL), 3600.0, traits, stations, catalog, pace, k)
        val s = Select.Search(p.input, catalog, pace)
        for (o in p.options) for (n in 1..4) p.seconds(o, n, chained = false) shouldBe TimeModel.exerciseSeconds(s.timeItem(o.t.e, n), pace)
    }

    @Test
    fun `sides and plans survive their JSON and give the same plan again`() {
        val a = Someone(
            preset = "pull_focus", owns = PULLS, prefs = mapOf("bench_press_barbell" to PrefTier.FAVORITE, "db_fly" to PrefTier.DISLIKE), joints = mapOf("elbow_medial" to 1), wish = setOf("PUSH", "LEGS"),
        ).side(80.0, pullBlock, addOnMin = 36.0)
        val b = Someone(did = mapOf("chest" to 3.3), wish = setOf("PULL", "LEGS", "PUSH")).side(80.0)
        fun read(text: String) = Json.parseToJsonElement(text).jsonObject
        fun again(s: TogetherSide) = TogetherJson.side(read(TogetherJson.encode(s).toString()))
        again(a) shouldBe a
        again(b) shouldBe b
        val p = plan(a, b, 80.0).shouldNotBeNull()
        check(p, a, b, 80.0)
        plan(again(a), again(b), 80.0) shouldBe p
        val text = TogetherJson.encode(p).toString()
        TogetherJson.plan(read(text)) shouldBe p
        TogetherJson.encode(TogetherJson.plan(read(text))).toString() shouldBe text
    }

    @Test
    fun `every pair of people gets a sound plan`() {
        val people = listOf(
            Someone(),
            Someone(preset = "no_legs", did = mapOf("chest" to 6.0, "lats" to 5.0), prefs = mapOf("cable_crunch" to PrefTier.LIKE, "db_bench_press" to PrefTier.NEVER)),
            Someone(preset = "legs_only", readiness = mapOf("glutes" to 0.4)),
            Someone(preset = "pull_focus", did = Groups.CANONICAL.associateWith { 9.0 }, done = setOf("pullup_bw", "dip_chest"), joints = mapOf("shoulder_anterior" to 1)),
            Someone(owns = PULLS, wish = setOf("LEGS")),
        )
        for (minutes in listOf(30.0, 60.0, 90.0)) {
            val sides = people.map { it.side(minutes) }
            /** Both phones plan the same visit, and each may name its own user first. */
            fun both(a: TogetherSide, b: TogetherSide) {
                val p = plan(a, b, minutes).shouldNotBeNull()
                check(p, a, b, minutes)
                plan(b, a, minutes) shouldBe p.copy(a = p.b, b = p.a)
            }
            for (i in sides.indices) for (j in i until sides.size) withClue("$i with $j, $minutes min") { both(sides[i], sides[j]) }
            val host = Someone(owns = PULLS).side(minutes, pullBlock.take(2), addOnMin = minutes - 23 - 5)
            for (j in sides.indices) withClue("a block with $j, $minutes min") { both(host, sides[j]) }
        }
    }

    @Test
    fun `exercises are told apart up to the largest session there can be`() {
        val side = Someone().side(60.0)
        val p = Person(side, side.needs.getValue(SessionType.FULL), 3600.0, catalog.exercises.mapIndexed { i, e -> Trait(i, e, catalog, stations.toList(), JointParams(params)) }, stations, catalog, params, JointParams(params))
        fun key(o: List<Option>) = Picks(12).also { x -> o.forEach { x.add(it, 3, 300.0) } }.key()
        val twelve = p.options.take(12)
        for (n in 1..12) {
            key(twelve.take(n).reversed()) shouldBe key(twelve.take(n))
            for (i in 0 until n) withClue("number $i of $n") { (key(twelve.take(n).toMutableList().also { it[i] = p.options[12] }) == key(twelve.take(n))) shouldBe false }
        }
        (1..12).map { key(twelve.take(it)) }.distinct().size shouldBe 12
    }

    @Test
    fun `the session tags a day forbids hold in a joint plan too`() {
        val gap = Someone(owns = PULLS)
        val rules = W41Support.tagRules
        val input = gap.input(70.0).let { i ->
            i.copy(requests = i.requests.mapValues { (_, r) -> r.copy(forbiddenSessionTags = setOf("grip_heavy"), tagRules = rules) })
        }
        val a = TogetherSides.side(input, catalog, params)
        a.tags shouldBe setOf("grip_heavy")
        val b = Someone(prefs = mapOf("rdl_barbell" to PrefTier.FAVORITE, "db_row_single_arm" to PrefTier.FAVORITE)).side(70.0)
        val p = plan(a, b, 70.0).shouldNotBeNull()
        check(p, a, b, 70.0)
        (p.a.steps.filter { TestCatalog.ex(it.slug!!).gripDemand >= 2 }.sumOf { it.sets } < 2) shouldBe true
    }
}
