package dev.fitnessapp.algo.planning.together

import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.selection.catalog.Catalog

/**
 * A part of a visit in which neither of the two changes exercise (ALGORITHMS_PLANNING 27.9). [a] and [b] are the numbers of
 * their steps, null for someone who waits, has not started or is done; [closeness] is null unless both train.
 */
data class Stretch(val startS: Double, val endS: Double, val a: Int?, val b: Int?, val closeness: Closeness?)

/**
 * How close two people are by what they do (27.1), for the screens and the live session. [stations] are all equipment keys of
 * category `station`, as in `Together.plan`, so the answers are those of the plan.
 */
class Places(stations: Set<String>, private val catalog: Catalog, params: ParamView) {
    private val keys = stations.sorted()
    private val k = JointParams(params)

    private fun pair(x: String?, y: String?): Pair<Trait, Trait>? {
        val ex = x?.let { catalog.exercise(it) } ?: return null
        val ey = y?.let { catalog.exercise(it) } ?: return null
        return Trait(0, ex, catalog, keys, k) to Trait(if (x == y) 0 else 1, ey, catalog, keys, k)
    }

    /** How close someone doing [x] is to someone doing [y]; apart when the catalog does not know one of them. */
    fun closeness(x: String?, y: String?): Closeness = pair(x, y)?.let { (tx, ty) -> tx.closeness(ty) } ?: Closeness.APART

    /** The station two different exercises share, null when they share none. */
    fun shared(x: String?, y: String?): String? {
        val (tx, ty) = pair(x, y) ?: return null
        val both = tx.single and ty.single
        return if (tx.index == ty.index || both == 0L) null else keys[both.countTrailingZeroBits()]
    }

    /** The two sessions of a plan side by side, in order. The time in which nobody trains is left out. */
    fun track(a: TogetherLane, b: TogetherLane): List<Stretch> =
        (a.steps + b.steps).flatMap { listOf(it.startS, it.endS) }.distinct().sorted().zipWithNext().mapNotNull { (from, to) ->
            val x = at(a, from)
            val y = at(b, from)
            when {
                x == null && y == null -> null
                x == null || y == null -> Stretch(from, to, x, y, null)
                else -> Stretch(from, to, x, y, closeness(a.steps[x].slug, b.steps[y].slug))
            }
        }

    private fun at(l: TogetherLane, s: Double): Int? = l.steps.indexOfFirst { it.startS <= s && s < it.endS }.takeIf { it >= 0 }
}
