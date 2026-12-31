package dev.fitnessapp.algo.planning.together

import dev.fitnessapp.algo.planning.together.TogetherSupport.catalog
import dev.fitnessapp.algo.planning.together.TogetherSupport.params
import dev.fitnessapp.algo.planning.together.TogetherSupport.stations
import dev.fitnessapp.algo.selection.select.Select
import dev.fitnessapp.algo.selection.select.SelectInput
import dev.fitnessapp.algo.selection.time.TimeModel

/**
 * Whether two people can do a joint plan in the time it gives them, found without the engine's own rules for taking turns: every
 * set at its owner's pace, and of two sets on one station one after the other with a change-over in between. It tries every
 * order in which the sets of the two can follow each other.
 */
object Turns {
    private class Set(val slug: String?, val begin: Double, val end: Double, val work: Double, val pace: Double, val first: Boolean, val turns: Boolean)

    private val swaps = params.table("together.swap_s")
    private val plates = params.strings("together.plate_equipment").toSet()
    private val sideBySide = params.strings("together.side_by_side").toSet()

    private fun needs(slug: String) = catalog.exercise(slug)!!.requiresStation
    private fun one(slug: String) = needs(slug).filter { it in stations && it !in sideBySide }.toSet()
    private fun loaded(slug: String) = needs(slug).any { it in plates }

    /** Whether two people need one piece of equipment for [x] and [y]. */
    fun share(x: String, y: String): Boolean = if (x == y) one(x).isNotEmpty() || loaded(x) else one(x).any { it in one(y) }

    /** The seconds of a change-over between the two. */
    fun swap(x: String, y: String): Double = swaps.getValue(if (loaded(x) || loaded(y)) "plates" else "pin") + if (x == y) 0.0 else swaps.getValue("setup")

    /** The seconds of one set of [slug], and with the rest after it. */
    fun set(slug: String, side: TogetherSide): Pair<Double, Double> {
        val e = catalog.exercise(slug)!!
        val item = Select.Search(SelectInput(pool = listOf(e), target = emptyMap(), goals = emptyMap(), capS = emptyMap(), budgetMin = 60.0), catalog, params).timeItem(e, 1)
        return TimeModel.work(item, params).let { it to it + item.restS * side.restRatio }
    }

    private fun sets(lane: TogetherLane, side: TogetherSide): List<Set> = lane.steps.flatMapIndexed { i, s ->
        val item = side.block.getOrNull(i)?.takeIf { it.key == s.key }
        val (work, pace) = if (item != null) item.workS to item.workS + item.restS else set(s.slug!!, side)
        val before = lane.steps.getOrNull(i - 1)?.takeIf { it.key == null }?.slug
        val setup = when {
            item != null -> item.seconds - side.transitionS - item.sets * pace + item.restS
            before != null && needs(before).any { it in needs(s.slug!!) && it in stations } -> params.double("order.chain_setup_s")
            else -> catalog.exercise(s.slug!!)!!.setupS.toDouble()
        }
        List(s.sets) { n -> Set(s.slug, s.startS + setup + n * pace, s.endS - side.transitionS - (s.sets - 1 - n) * pace, work, pace, n == 0, !s.warmup && s.slug != null) }
    }

    /** Whether [plan] can be done as it is written, up to [slack] seconds. */
    fun possible(plan: TogetherPlan, a: TogetherSide, b: TogetherSide, slack: Double = 0.5): Boolean {
        val all = listOf(sets(plan.a, a), sets(plan.b, b))
        val at = all.map { DoubleArray(it.size) }
        var tries = 0

        /** The sets of the other that need the station of [s] and could come before or after it. */
        fun rival(s: Set, o: Set) = s.turns && o.turns && s.begin < o.end + slack && o.begin < s.end + slack && share(s.slug!!, o.slug!!)

        fun next(i: Int, j: Int): Boolean {
            check(++tries < 2_000_000) { "too many orders" }
            if (i == all[0].size && j == all[1].size) return true
            /** Puts the next set of person [w] as early as it can be; false when that is too late. */
            fun place(w: Int): Boolean {
                val n = if (w == 0) i else j
                val s = all[w][n]
                var t = if (s.first) s.begin else maxOf(s.begin, at[w][n - 1] + s.pace)
                for (m in 0 until (if (w == 0) j else i)) all[1 - w][m].let { o -> if (rival(s, o)) t = maxOf(t, at[1 - w][m] + o.work + swap(s.slug!!, o.slug!!)) }
                at[w][n] = t
                return t + s.work <= s.end + slack
            }
            fun free(w: Int): Boolean {
                val s = all[w].getOrNull(if (w == 0) i else j) ?: return false
                return all[1 - w].drop(if (w == 0) j else i).none { rival(s, it) }
            }
            // A set that is in nobody's way can be done at once; otherwise try both.
            for (w in 0..1) if (free(w)) return place(w) && (if (w == 0) next(i + 1, j) else next(i, j + 1))
            return i < all[0].size && place(0) && next(i + 1, j) || j < all[1].size && place(1) && next(i, j + 1)
        }
        return next(0, 0)
    }
}
