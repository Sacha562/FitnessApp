package dev.fitnessapp.algo.planning.together

import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.det.Grid
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.selection.catalog.Catalog
import dev.fitnessapp.algo.selection.catalog.CatalogExercise
import dev.fitnessapp.algo.selection.elig.Elig
import dev.fitnessapp.algo.selection.order.Order
import dev.fitnessapp.algo.selection.select.Select
import dev.fitnessapp.algo.selection.select.SelectInput
import dev.fitnessapp.algo.selection.time.TimeModel

/** The params of the joint search, read once per plan. */
internal class JointParams(p: ParamView) {
    val w = p.double("together.w")
    val closeness: DoubleArray = p.table("together.closeness").let { t -> DoubleArray(Closeness.entries.size) { t.getValue(Closeness.entries[it].code) } }
    val fill = p.double("together.fill")
    val floor = p.double("together.floor")
    val wFloor = p.double("together.w_floor")
    val wVote = p.double("together.w_vote")
    val voteShare = p.double("together.vote_share")
    val wPlanned = p.double("together.w_planned")
    val orderClass = p.table("together.w_order").getValue("class")
    val orderFatigue = p.table("together.w_order").getValue("pre_fatigue")
    val orderGoal = p.table("together.w_order").getValue("goal")
    val orderAxial = p.table("together.w_order").getValue("axial")
    val wChain = p.double("together.w_chain")
    val wIdle = p.double("together.w_idle")
    val beam = p.int("together.beam_width")
    val k: IntArray = p.table("together.k").let { t -> IntArray(Closeness.entries.size) { t.getValue(Closeness.entries[it].code).toInt() } }
    val groupK = p.int("together.group_k")
    val pairGain = p.table("together.min_gain").getValue("pair")
    val stationGain = p.table("together.min_gain").getValue("station")
    val alongBeam = p.int("together.along_beam")
    val alongK = p.int("together.along_k")
    val alongStationK = p.int("together.along_station_k")
    val leads = p.int("together.lead_k")
    val maxWaitS = p.double("together.max_wait_s")
    val bucketS = p.double("together.bucket_s")
    val minTailS = p.double("together.min_tail_s")
    val setupRefS = p.double("together.setup_ref_s")
    val tuneEps = p.double("together.tune_eps")
    val swapPinS = p.table("together.swap_s").getValue("pin")
    val swapPlatesS = p.table("together.swap_s").getValue("plates")
    val swapSetupS = p.table("together.swap_s").getValue("setup")
    val area = p.table("together.area")
    val plates = p.strings("together.plate_equipment").toSortedSet()
    val sideBySide = p.strings("together.side_by_side").toSortedSet()
    val maxEx = p.int("select.max_ex")
    val maxPerPattern = p.int("select.max_per_pattern")
    val dedup = p.double("select.dedup_cos")
    val chainS = p.double("order.chain_setup_s")
    val tunePasses = p.int("select.tune_passes")
}

/** What is the same about an exercise for everyone: where it is done and its place in a session. */
internal class Trait(val index: Int, val e: CatalogExercise, catalog: Catalog, stationKeys: List<String>, k: JointParams) {
    /**
     * The stations it uses, as bits of [stationKeys]; [single] leaves out those a gym has several of side by side, such as
     * benches: two people on two benches are near each other, not on one station.
     */
    val stations: Long = e.requiresStation.fold(0L) { m, key -> stationKeys.indexOf(key).let { if (it < 0) m else m or (1L shl it) } }
    val single: Long = e.requiresStation.filter { it !in k.sideBySide }.fold(0L) { m, key -> stationKeys.indexOf(key).let { if (it < 0) m else m or (1L shl it) } }

    /** The areas of the gym its equipment stands in, as bits; [anywhere] for an exercise that needs no equipment. */
    val areas: Long = e.requiresStation.mapNotNull { k.area[it] }.fold(0L) { m, a -> m or (1L shl a.toInt()) }
    val anywhere: Boolean = e.requiresStation.isEmpty()
    val plates: Boolean = e.requiresStation.any { it in k.plates }

    /** Whether two people doing it share one implement and so take turns: a loaded barbell, not a pair of dumbbells. */
    val shared: Boolean = single != 0L || (plates && e.requiresStation.isNotEmpty())
    val cls: Int = Order.exerciseClass(e)
    val primary: String? = Elig.primaryGroup(e, catalog)
    val family: String? = primary?.let { Groups.familyOf(it) }
    val coeff: DoubleArray = DoubleArray(Groups.CANONICAL.size) { catalog.groupCoeff(e, Groups.CANONICAL[it]) }
    val primaryIndex: Int = primary?.let { Groups.CANONICAL.indexOf(it) } ?: -1

    fun closeness(o: Trait): Closeness = when {
        o.index == index -> Closeness.SAME
        single and o.single != 0L -> Closeness.STATION
        anywhere || o.anywhere || areas and o.areas != 0L -> Closeness.NEAR
        else -> Closeness.APART
    }
}

/** One exercise as one person would do it. */
internal class Option(val t: Trait, val facts: Select.Facts, val bounds: Pair<Int, Int>, val workS: Double, val restS: Double, val unlocked: Boolean, val improveWork: Double)

/** Some exercises of one person with their sets and seconds, as the arrays the objective reads. */
internal class Picks(private val cap: Int) {
    val o: Array<Option?> = arrayOfNulls(cap)
    val f: Array<Select.Facts?> = arrayOfNulls(cap)
    val s = IntArray(cap)
    val sec = DoubleArray(cap)
    var n = 0
        private set

    fun plus(x: Option, sets: Int, seconds: Double): Picks = copy().also { it.add(x, sets, seconds) }

    fun add(x: Option, sets: Int, seconds: Double) {
        o[n] = x
        f[n] = x.facts
        s[n] = sets
        sec[n] = seconds
        n++
    }

    /** The same exercises with [sets] sets of number [i]. */
    fun with(i: Int, sets: Int, seconds: Double): Picks = copy().also { it.s[i] = sets; it.sec[i] = seconds }

    fun copy(): Picks = Picks(cap).also { p ->
        for (i in 0 until n) p.add(o[i]!!, s[i], sec[i])
    }

    fun sets(): Int { var x = 0; for (i in 0 until n) x += s[i]; return x }

    /** The exercises as a key that does not depend on their order: the sorted catalog indices, 16 bits each. */
    fun key(): Key {
        val ix = IntArray(n) { o[it]!!.t.index + 1 }.also { it.sort() }
        fun four(from: Int): Long {
            var x = 0L
            for (i in from until from + 4) x = (x shl 16) or (if (i < n) ix[i].toLong() else 0L)
            return x
        }
        return Key(four(0), four(4), four(8))
    }
}

/** Room for twelve exercises, the most `select.max_ex` can be. */
internal data class Key(val a: Long, val b: Long, val c: Long) : Comparable<Key> {
    override fun compareTo(other: Key): Int = compareValuesBy(this, other, Key::a, Key::b, Key::c)
}

/** One person with one [Need]: SEL-1's objective over what their side allows, with the params at their own [pace]. */
internal class Person(val side: TogetherSide, val need: Need, budgetS: Double, traits: List<Trait>, stations: Set<String>, catalog: Catalog, pace: ParamView, private val k: JointParams) {
    private val ratio = pace.double("time.rest_ratio")
    private val transition = pace.double("time.transition_s")

    val input: SelectInput
    private val search: Select.Search

    /** The exercises to choose from, by slug. */
    val options: List<Option>
    private val byIndex: Array<Option?> = arrayOfNulls(traits.size)
    private val scratch: Select.Scratch
    private val brackets = DoubleArray(k.maxEx)
    private val residual: DoubleArray

    init {
        val pool = traits.filter { t -> t.e.slug.let { (it in side.pool || it in need.unlocked) && (need.only == null || it in need.only) } }
        input = SelectInput(
            pool = pool.map { it.e }, target = need.target, goals = side.goals, capS = side.capS, budgetMin = budgetS / 60.0, focus = side.focus,
            mult = need.mult, history = side.regular, prefM = side.suits, forbiddenSessionTags = side.tags, tagRules = side.tagRules,
            maxSets = need.maxSets, stations = stations,
        )
        search = Select.Search(input, catalog, pace)
        scratch = search.scratch()
        residual = DoubleArray(catalog.taxonomy.activeGroups.size)
        val improve = Groups.CANONICAL.indices.filter { side.goals[Groups.CANONICAL[it]] == "improve" }
        options = pool.map { t ->
            val item = search.timeItem(t.e, 1)
            Option(
                t, search.facts(t.e.slug), search.bounds(t.e), TimeModel.work(item, pace), item.restS * ratio,
                unlocked = t.e.slug in need.unlocked, improveWork = improve.sumOf { t.coeff[it] },
            ).also { byIndex[t.index] = it }
        }
    }

    fun option(index: Int): Option? = byIndex[index]

    /** Seconds of [s] sets of [o] alone (TIME-1, 17.3); [chained] on the station of the exercise before it. */
    fun seconds(o: Option, s: Int, chained: Boolean): Double =
        Grid.s((if (chained) k.chainS else o.t.e.setupS.toDouble()) + s * (o.workS + o.restS) - o.restS + transition)

    val transitionS: Double get() = transition

    /** The session's value on the scale both people share: `J / norm`. */
    fun value(p: Picks): Double = search.value(p.f, p.s, p.sec, p.n, brackets, scratch) / side.norm

    /** What the plan would still miss, for [sets]. */
    fun missing(p: Picks) = search.residual(p.f, p.s, p.n, residual)

    /** The sets [o] gets after the picks last given to [missing], or 0 when the add-on's set cap leaves too few for it. */
    fun sets(o: Option, soFar: Int): Int {
        val left = (input.maxSets ?: return search.alloc(o.facts, o.bounds, residual)) - soFar
        return if (left < o.bounds.first) 0 else minOf(search.alloc(o.facts, o.bounds, residual), left)
    }

    /** Whether [s] sets of [o] are allowed after [soFar] sets. */
    fun allows(o: Option, s: Int, soFar: Int): Boolean = s in o.bounds.first..o.bounds.second && input.maxSets.let { it == null || soFar + s <= it }

    fun forbidden(p: Picks): Boolean =
        input.forbiddenSessionTags.isNotEmpty() && search.forbiddenTag((0 until p.n).map { Select.Pick(p.o[it]!!.t.e, p.s[it]) })
}
