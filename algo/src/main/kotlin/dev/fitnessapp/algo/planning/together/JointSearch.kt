package dev.fitnessapp.algo.planning.together

import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.det.Det
import dev.fitnessapp.algo.core.det.Grid
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.planning.allocator.Allocator
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.selection.catalog.Catalog
import dev.fitnessapp.algo.selection.time.TimeModel
import dev.fitnessapp.algo.selection.time.WarmupKind
import java.util.TreeMap

/**
 * The search behind [Together.plan] (ALGORITHMS_PLANNING 27.3-27.6). One instance makes one plan; nothing in it is
 * shared between threads.
 */
internal class JointSearch(stationKeys: Set<String>, private val catalog: Catalog, private val params: ParamView) {
    private val k = JointParams(params)
    private val stations = stationKeys.toSortedSet()
    private val traits: List<Trait> = stations.toList().let { keys ->
        require(keys.size <= 64) { "more than 64 stations" }
        catalog.exercises.mapIndexed { i, e -> Trait(i, e, catalog, keys, k) }
    }
    private val bySlug: Map<String, Trait> = traits.associateBy { it.e.slug }
    private val warmS = TimeModel.warmupSeconds(WarmupKind.GENERAL, params)
    private val warmAddOnS = TimeModel.warmupSeconds(WarmupKind.ADDON, params)

    /** Whether two exercises of one pattern train too much of the same (13.4 `DEDUP_COS`): 0 not known yet, 1 no, 2 yes. */
    private val twins = Array(traits.size) { ByteArray(traits.size) }

    private fun twins(x: Trait, y: Trait): Boolean {
        if (twins[x.index][y.index] == 0.toByte()) {
            val v: Byte = if (catalog.similarity(x.e, y.e) >= k.dedup) 2 else 1
            twins[x.index][y.index] = v
            twins[y.index][x.index] = v
        }
        return twins[x.index][y.index] == 2.toByte()
    }

    /** The params at each person's own pace (TIME-1, 17.4), made once per pace. */
    private val paces = LinkedHashMap<Pair<Double, Double>, ParamView>()

    private fun person(side: TogetherSide, need: Need, budgetS: Double): Person {
        val pace = paces.getOrPut(side.restRatio to side.transitionS) {
            params.withNumbers(mapOf("time.rest_ratio" to side.restRatio, "time.transition_s" to side.transitionS))
        }
        return Person(side, need, budgetS, traits, stations, catalog, pace, k)
    }

    /**
     * Whether [lane] is a session [side] allows (27.9): the challenge session exactly as it is, and beside it only exercises
     * of the person's own pool, within the limits of SEL-1 and of the day, one at a time and inside the visit. Every plan
     * the search makes passes for both people.
     */
    fun allows(lane: TogetherLane, side: TogetherSide, budgetMin: Double): Boolean {
        val (block, own) = lane.steps.partition { it.key != null }
        if (block.map { Triple(it.key, it.slug, it.sets) } != side.block.map { Triple(it.key, it.slug, it.sets) }) return false
        if (lane.steps.any { it.sets < 1 || it.endS <= it.startS } || lane.steps.zipWithNext().any { (x, y) -> y.startS < x.endS - GRID_S }) return false
        if (own.isEmpty()) return block.isNotEmpty()
        val need = (if (block.isEmpty()) lane.type?.let { side.needs[it] } else lane.addOn?.let { side.addOns[it] }) ?: return false
        val end = minOf(budgetMin, need.minutes?.let { (block.lastOrNull()?.endS ?: 0.0) / 60.0 + it } ?: budgetMin) * 60.0
        val p = person(side, need, budgetMin * 60.0)
        val picks = Picks(k.maxEx)
        for (s in own) {
            val o = bySlug[s.slug]?.let { p.option(it.index) } ?: return false
            if (!fits(picks, o.t) || !p.allows(o, s.sets, picks.sets())) return false
            picks.add(o, s.sets, s.endS - s.startS)
        }
        return own.last().endS <= end + GRID_S && !p.forbidden(picks)
    }

    // ---- What may be added, and how long it takes ----

    /** Whether [x] may join [p]: not there yet, SEL-1's limits per pattern and per session, no near-copy (13.4). */
    private fun fits(p: Picks, x: Trait): Boolean {
        if (p.n >= k.maxEx) return false
        var same = 0
        for (i in 0 until p.n) {
            val t = p.o[i]!!.t
            if (t.index == x.index) return false
            if (t.e.pattern == x.e.pattern) {
                same++
                if (same >= k.maxPerPattern || twins(t, x)) return false
            }
        }
        return true
    }

    /** Whether the two need one piece of equipment at the same time and so take turns (27.3). */
    private fun turns(x: Trait, y: Trait): Boolean = if (x.index == y.index) x.shared else x.single and y.single != 0L

    /** The seconds of one change-over between two people who take turns (27.3). */
    private fun swap(x: Trait, y: Trait): Double = (if (x.plates || y.plates) k.swapPlatesS else k.swapPinS) + (if (x.index != y.index) k.swapSetupS else 0.0)

    /**
     * Seconds of a slot both spend on [x] and [y] (27.3). Taking turns, a round is the longer of both sets with two
     * change-overs and of one person's set and rest; the sets one of them has left at the end follow at their own pace.
     */
    private fun slotSeconds(a: Person, x: Option, sa: Int, b: Person, y: Option, sb: Int, chained: Boolean): Double {
        if (!turns(x.t, y.t)) return maxOf(a.seconds(x, sa, chained), b.seconds(y, sb, chained))
        val swap = swap(x.t, y.t)
        val both = x.workS + swap + y.workS
        val round = maxOf(both + swap, x.workS + x.restS, y.workS + y.restS)
        val extra = when {
            sa > sb -> (sa - sb) * (x.workS + x.restS) - x.restS
            sb > sa -> (sb - sa) * (y.workS + y.restS) - y.restS
            else -> 0.0
        }
        val setup = if (chained) k.chainS else maxOf(x.t.e.setupS, y.t.e.setupS).toDouble()
        return Grid.s(setup + (minOf(sa, sb) - 1) * round + (if (extra > 0.0) round + extra else both) + maxOf(a.transitionS, b.transitionS))
    }

    /** What both do during one part of the visit. */
    private class Slot(val a: Option, val sa: Int, val b: Option, val sb: Int, val closeness: Closeness, val seconds: Double)

    private fun slot(a: Person, x: Option, sa: Int, b: Person, y: Option, sb: Int, c: Closeness): Slot = Slot(
        x, sa, y, sb, c,
        if (c == Closeness.SAME || c == Closeness.STATION) slotSeconds(a, x, sa, b, y, sb, false) else maxOf(a.seconds(x, sa, false), b.seconds(y, sb, false)),
    )

    /**
     * The closeness a slot earns (27.4): its share of the visit, with a common setup time in place of its own so that a
     * long setup is no reason to pick an exercise. A shared exercise counts by how much both like it.
     */
    private fun close(s: Slot, spanS: Double): Double {
        val like = if (s.closeness == Closeness.SAME) Det.sqrt(s.a.facts.m * s.b.facts.m) else 1.0
        val active = s.seconds - maxOf(s.a.t.e.setupS, s.b.t.e.setupS) + k.setupRefS
        return k.w * k.closeness[s.closeness.ordinal] * like * active / spanS
    }

    /** What a plan loses when a person ends below the floor share of their own best session. */
    private fun short(value: Double, own: Double): Double = maxOf(0.0, k.floor * own - value) * k.wFloor

    // ---- Both choose freely: a beam over slots (27.4) ----

    private class State(val a: Picks, val b: Picks, val slots: List<Slot>, val seconds: Double, val close: Double, val va: Double, val vb: Double) {
        val score: Double get() = va + vb + close
    }

    private data class StateKey(val a: Key, val b: Key) : Comparable<StateKey> {
        override fun compareTo(other: StateKey): Int = compareValuesBy(this, other, StateKey::a, StateKey::b)
    }

    private class Single(val o: Option, val s: Int, val gain: Double)

    /** Every exercise [p] could add to [base], by what it adds. */
    private fun singles(p: Person, base: Picks): List<Single> {
        val v0 = p.value(base)
        p.missing(base)
        val soFar = base.sets()
        val sets = IntArray(p.options.size) { if (fits(base, p.options[it].t)) p.sets(p.options[it], soFar) else 0 }
        return p.options.indices.filter { sets[it] >= 1 }.map { i ->
            val o = p.options[i]
            Single(o, sets[i], p.value(base.plus(o, sets[i], p.seconds(o, sets[i], false))) - v0)
        }.sortedWith(compareByDescending<Single> { it.gain }.thenBy { it.o.t.index })
    }

    /** The bounds both share for one exercise, or null when their set ranges do not meet. */
    private fun common(x: Option, y: Option): IntRange? {
        val lo = maxOf(x.bounds.first, y.bounds.first)
        val hi = minOf(x.bounds.second, y.bounds.second)
        return if (lo <= hi) lo..hi else null
    }

    /**
     * The slots worth trying after [baseA] and [baseB]: the best shared exercises (overall and per muscle group with work
     * left), then pairs of each person's better exercises on one station, in one area, and anywhere.
     */
    private fun candidates(a: Person, b: Person, baseA: Picks, baseB: Picks, spanS: Double): List<Slot> {
        val sa = singles(a, baseA)
        val sb = singles(b, baseB)
        val inB: Array<Single?> = arrayOfNulls(traits.size)
        for (y in sb) inB[y.o.t.index] = y
        val va = a.value(baseA)
        val vb = b.value(baseB)
        val shared = ArrayList<Pair<Slot, Double>>()
        for (x in sa) {
            val y = inB[x.o.t.index] ?: continue
            // Useless for both is no reason to do it together, and nobody is asked to share an exercise they dislike.
            if (x.gain <= 0.0 && y.gain <= 0.0 || x.o.unlocked || y.o.unlocked) continue
            val r = common(x.o, y.o)
            val want = if (x.gain >= y.gain) x.s else y.s
            val s = slot(a, x.o, r?.let { want.coerceIn(it) } ?: x.s, b, y.o, r?.let { want.coerceIn(it) } ?: y.s, Closeness.SAME)
            val total = a.value(baseA.plus(x.o, s.sa, a.seconds(x.o, s.sa, false))) - va + b.value(baseB.plus(y.o, s.sb, b.seconds(y.o, s.sb, false))) - vb
            shared += s to total + close(s, spanS)
        }
        shared.sortWith(compareByDescending<Pair<Slot, Double>> { it.second }.thenBy { it.first.a.t.index })
        val out = LinkedHashMap<Int, Slot>()
        fun add(s: Slot) { out.getOrPut(s.a.t.index * traits.size + s.b.t.index) { s } }
        shared.take(k.k[Closeness.SAME.ordinal]).forEach { add(it.first) }
        for (g in Groups.CANONICAL.indices) {
            val group = Groups.CANONICAL[g]
            if ((a.need.target[group] ?: 0.0) < 1.0 && (b.need.target[group] ?: 0.0) < 1.0) continue
            shared.filter { it.first.a.t.primaryIndex == g }.take(k.groupK).forEach { add(it.first) }
        }

        fun good(l: List<Single>) = l.filter { it.gain > 0.0 && it.gain > k.pairGain * l[0].gain }
        val ga = good(sa)
        val gb = good(sb)
        fun pair(xs: List<Single>, ys: List<Single>) {
            for (x in xs) for (y in ys) if (x.o.t.index != y.o.t.index) add(slot(a, x.o, x.s, b, y.o, y.s, x.o.t.closeness(y.o.t)))
        }
        for (bit in 0 until stations.size) {
            fun on(l: List<Single>) = l.filter { it.o.t.single and (1L shl bit) != 0L }.take(k.k[Closeness.STATION.ordinal])
            pair(on(ga), on(gb))
        }
        for (area in k.area.values.map { it.toInt() }.distinct().sorted()) {
            fun near(l: List<Single>) = l.filter { it.o.t.anywhere || it.o.t.areas and (1L shl area) != 0L }.take(k.k[Closeness.NEAR.ordinal])
            pair(near(ga), near(gb))
        }
        pair(ga.take(k.k[Closeness.APART.ordinal]), gb.take(k.k[Closeness.APART.ordinal]))
        return out.values.toList()
    }

    /**
     * The best way to fill [limitS] seconds for both after [baseA] and [baseB]: a beam over slots, then set tuning.
     * [ownA] and [ownB] are the values their floors are measured by.
     */
    private fun fill(a: Person, b: Person, baseA: Picks, baseB: Picks, limitS: Double, spanS: Double, ownA: Double, ownB: Double): State {
        fun total(s: State) = s.score - short(s.va, ownA) - short(s.vb, ownB)
        val start = State(baseA, baseB, emptyList(), 0.0, 0.0, a.value(baseA), b.value(baseB))
        val cands = candidates(a, b, baseA, baseB, spanS)
        var beam = listOf(start)
        var best = start
        repeat(k.maxEx) {
            val next = LinkedHashMap<StateKey, State>()
            for (st in beam) {
                a.missing(st.a)
                b.missing(st.b)
                val na = st.a.sets()
                val nb = st.b.sets()
                // What one person's half of a slot is worth does not depend on the other half.
                val halfA = TreeMap<Int, Half>()
                val halfB = TreeMap<Int, Half>()
                fun half(p: Person, base: Picks, o: Option, s: Int, memo: TreeMap<Int, Half>): Half =
                    memo.getOrPut(o.t.index * 16 + s) { base.plus(o, s, p.seconds(o, s, false)).let { Half(it, p.value(it)) } }
                for (c in cands) {
                    if (!fits(st.a, c.a.t) || !fits(st.b, c.b.t)) continue
                    var sa = a.sets(c.a, na)
                    var sb = b.sets(c.b, nb)
                    if (sa < 1 || sb < 1) continue
                    if (c.closeness == Closeness.SAME) {
                        val r = common(c.a, c.b)
                        if (r != null) {
                            sa = minOf(maxOf(sa, sb), c.sa).coerceIn(r)
                            sb = sa
                        }
                        if (!a.allows(c.a, sa, na) || !b.allows(c.b, sb, nb)) continue
                    }
                    val s = slot(a, c.a, sa, b, c.b, sb, c.closeness)
                    if (st.seconds + s.seconds > limitS + 1e-6) continue
                    val ha = half(a, st.a, c.a, sa, halfA)
                    val hb = half(b, st.b, c.b, sb, halfB)
                    val state = State(ha.picks, hb.picks, st.slots + s, st.seconds + s.seconds, st.close + close(s, spanS), ha.value, hb.value)
                    val key = StateKey(ha.key, hb.key)
                    val old = next[key]
                    if (old == null || state.score > old.score + Det.TIE_EPS) next[key] = state
                }
            }
            if (next.isEmpty()) return tune(a, b, best, limitS, spanS, ::total)
            val ranked = next.entries.sortedWith(compareByDescending<Map.Entry<StateKey, State>> { it.value.score }.thenBy { it.key })
            val kept = ArrayList<State>(k.beam)
            for ((_, s) in ranked) {
                if (kept.size == k.beam) break
                if (!a.forbidden(s.a) && !b.forbidden(s.b)) kept += s
            }
            beam = kept
            for (s in beam) if (total(s) > total(best) + Det.TIE_EPS) best = s
        }
        return tune(a, b, best, limitS, spanS, ::total)
    }

    private class Half(val picks: Picks, val value: Double) {
        val key: Key = picks.key()
    }

    /** One set more or less per slot, for both when they share the exercise, while that improves the plan (as TUNE, 13.4). */
    private fun tune(a: Person, b: Person, start: State, limitS: Double, spanS: Double, total: (State) -> Double): State {
        var cur = start
        val firstA = cur.a.n - cur.slots.size
        val firstB = cur.b.n - cur.slots.size
        repeat(k.tunePasses) {
            var changed = false
            for (i in cur.slots.indices) for (d in TUNE_STEPS) {
                val old = cur.slots[i]
                val same = old.closeness == Closeness.SAME
                for ((da, db) in if (same) listOf(d to d) else listOf(d to 0, 0 to d)) {
                    val sa = old.sa + da
                    val sb = old.sb + db
                    if (!a.allows(old.a, sa, cur.a.sets() - old.sa) || !b.allows(old.b, sb, cur.b.sets() - old.sb)) continue
                    val s = slot(a, old.a, sa, b, old.b, sb, old.closeness)
                    val seconds = cur.seconds - old.seconds + s.seconds
                    if (seconds > limitS + 1e-6) continue
                    val pa = cur.a.with(firstA + i, sa, a.seconds(old.a, sa, false))
                    val pb = cur.b.with(firstB + i, sb, b.seconds(old.b, sb, false))
                    if (a.forbidden(pa) || b.forbidden(pb)) continue
                    val slots = cur.slots.toMutableList().also { it[i] = s }
                    val cand = State(pa, pb, slots, seconds, slots.sumOf { close(it, spanS) }, a.value(pa), b.value(pb))
                    if (total(cand) > total(cur) + k.tuneEps) {
                        cur = cand
                        changed = true
                        break
                    }
                }
            }
            if (!changed) return cur
        }
        return cur
    }

    // ---- Order (27.5) ----

    /** What it costs a person to do [x] before [y]: the rules of ORD-1 (14.1) as a price, since two people share one order. */
    private fun before(x: Option, y: Option): Double {
        var c = k.orderClass * maxOf(0, x.t.cls - y.t.cls)
        if (x.t.cls == 1 && y.t.e.mechanics == "compound" && x.t.primaryIndex >= 0 && y.t.coeff[x.t.primaryIndex] >= CREDIT_COEFF) c += k.orderFatigue
        if (x.t.cls == y.t.cls) {
            if (x.improveWork < y.improveWork - 1e-9) c += k.orderGoal
            else if (x.improveWork <= y.improveWork + 1e-9 && x.t.e.axial < y.t.e.axial) c += k.orderAxial
        }
        return c
    }

    private fun chained(prev: Trait?, x: Trait): Boolean = prev != null && prev.stations and x.stations != 0L

    /** The exercise whose station is still set up after [steps]; none after a challenge item, which a warm-up follows. */
    private fun last(steps: List<Step>): Trait? = steps.lastOrNull()?.takeIf { it.o != null }?.t

    /** The slots in the order that costs both the least: exact over all orders, ties to the order they were found in. */
    private fun order(slots: List<Slot>, prevA: Trait?, prevB: Trait?): List<Slot> {
        val n = slots.size
        if (n <= 1) return slots
        val pre = Array(n) { i -> DoubleArray(n) { j -> if (i == j) 0.0 else before(slots[i].a, slots[j].a) + before(slots[i].b, slots[j].b) } }
        fun link(pa: Trait?, pb: Trait?, s: Slot): Double = -k.wChain * ((if (chained(pa, s.a.t)) 1 else 0) + (if (chained(pb, s.b.t)) 1 else 0))
        val full = (1 shl n) - 1
        val cost = Array(full + 1) { DoubleArray(n) { Double.MAX_VALUE } }
        val from = Array(full + 1) { IntArray(n) { -1 } }
        for (i in 0 until n) cost[1 shl i][i] = link(prevA, prevB, slots[i])
        for (mask in 1..full) for (last in 0 until n) {
            val c0 = cost[mask][last]
            if (c0 == Double.MAX_VALUE) continue
            for (j in 0 until n) {
                if (mask and (1 shl j) != 0) continue
                var c = c0 + link(slots[last].a.t, slots[last].b.t, slots[j])
                for (i in 0 until n) if (mask and (1 shl i) != 0) c += pre[i][j]
                val next = mask or (1 shl j)
                if (c < cost[next][j] - 1e-12) { cost[next][j] = c; from[next][j] = last }
            }
        }
        var last = 0
        for (i in 1 until n) if (cost[full][i] < cost[full][last] - 1e-12) last = i
        var mask = full
        val out = ArrayList<Slot>()
        while (last >= 0) {
            out += slots[last]
            val p = from[mask][last]
            mask = mask and (1 shl last).inv()
            last = p
        }
        return out.reversed()
    }

    // ---- Lanes ----

    /**
     * One step of a person's timeline: an exercise of the search ([o]) or an item of the challenge block ([item]). [begins]
     * is when each set begins, known where taking turns moved them.
     */
    private class Step(
        val o: Option?, val item: BlockItem?, val t: Trait?, val sets: Int, val start: Double, val end: Double, private val begins: DoubleArray? = null,
    ) {
        val warmup: Boolean get() = item?.warmup == true
        val workS: Double get() = o?.workS ?: item!!.workS

        /** When each set begins, at the pace of a person who takes [changeS] to get to the next exercise. */
        fun begins(changeS: Double): DoubleArray = begins ?: run {
            val pace = workS + (o?.restS ?: item!!.restS)
            DoubleArray(sets) { end - changeS - workS - (sets - 1 - it) * pace }
        }

        /** This step when it all moves by [s] seconds, or only the sets from number [from] on. */
        fun later(s: Double, from: Int?, changeS: Double): Step =
            if (from == null) Step(o, item, t, sets, start + s, end + s, begins?.let { b -> DoubleArray(sets) { b[it] + s } })
            else begins(changeS).let { b -> Step(o, item, t, sets, start, end + s, DoubleArray(sets) { if (it < from) b[it] else b[it] + s }) }
    }

    /** When somebody who is done at [from] can begin [x]: after what the [other] still does on a station it needs. */
    private fun free(from: Double, x: Trait, other: List<Step>): Double =
        other.filter { it.end > from && !it.warmup && it.t != null && turns(it.t, x) }.maxOfOrNull { it.end } ?: from

    /**
     * The slots as two timelines from [startA] and [startB], after what both did before: a shared station starts together, the
     * rest runs side by side.
     */
    private fun lay(
        slots: List<Slot>, a: Person, b: Person, startA: Double, startB: Double, beforeA: List<Step> = emptyList(), beforeB: List<Step> = emptyList(),
    ): Pair<List<Step>, List<Step>> {
        var ca = startA
        var cb = startB
        val la = beforeA.toMutableList()
        val lb = beforeB.toMutableList()
        for (s in slots) {
            val cha = chained(last(la), s.a.t)
            val chb = chained(last(lb), s.b.t)
            if (s.closeness == Closeness.SAME || s.closeness == Closeness.STATION) {
                val at = maxOf(ca, cb)
                val end = at + slotSeconds(a, s.a, s.sa, b, s.b, s.sb, cha && chb)
                la += Step(s.a, null, s.a.t, s.sa, at, end)
                lb += Step(s.b, null, s.b.t, s.sb, at, end)
                ca = end
                cb = end
            } else {
                val fa = free(ca, s.a.t, lb)
                val fb = free(cb, s.b.t, la)
                la += Step(s.a, null, s.a.t, s.sa, fa, fa + a.seconds(s.a, s.sa, cha))
                lb += Step(s.b, null, s.b.t, s.sb, fb, fb + b.seconds(s.b, s.sb, chb))
                ca = la.last().end
                cb = lb.last().end
            }
        }
        return la.drop(beforeA.size) to lb.drop(beforeB.size)
    }

    // ---- One follows the other's timeline (27.5) ----

    /** The timeline somebody is laid along: its [steps], what its owner takes to get to the next one ([changeS]), and when it has to be over ([stop]). */
    private class Fixed(val steps: List<Step>, val changeS: Double, val stop: Double)

    /** A session laid along the other's timeline: [lay], and that timeline with the time that taking turns added to it ([host]). */
    private class Along(val lay: List<Step>, val host: List<Step>, val picks: Picks, val clock: Double, val close: Double, val pen: Double, val value: Double) {
        val score: Double get() = value + close - pen
    }

    /** An exercise laid beside the other's timeline: its [step], that timeline with [late] seconds of waiting in it ([host]), and the closeness of those ([extra]). */
    private class Turn(val step: Step, val host: List<Step>, val late: Double, val extra: Double)

    /**
     * [s] sets of [o] for [p] from [from] on, while the other goes on with [fixed] (27.5). A set begins when [p] has rested and
     * the station is free: after the set of the other that is going on, and a change-over. When it would then run into the
     * other's next set, the one who loses less time waits: [p] for that set, or the other, and all they do after that moves.
     */
    private fun turn(fixed: Fixed, steps: List<Step>, p: Person, o: Option, s: Int, from: Double, chained: Boolean): Turn {
        var host = steps
        var late = 0.0
        var extra = 0.0
        val begins = DoubleArray(s)
        var at = from + (if (chained) k.chainS else o.t.e.setupS.toDouble())
        for (n in 0 until s) {
            if (n > 0) at += o.workS + o.restS
            search@ for (i in host.indices) {
                val h = host[i]
                if (h.end <= at || h.warmup || h.t == null || !turns(h.t, o.t)) continue
                val swap = swap(h.t, o.t)
                for ((j, set) in h.begins(fixed.changeS).withIndex()) {
                    val free = set + h.workS + swap
                    if (at >= free - Det.TIE_EPS) continue
                    val wait = at + o.workS + swap - set
                    if (wait <= Det.TIE_EPS) break@search
                    if (at < set - Det.TIE_EPS && wait < free - at - Det.TIE_EPS) {
                        host = host.mapIndexed { x, step -> if (x < i) step else step.later(wait, if (x == i) j else null, fixed.changeS) }
                        late += wait
                        extra += rate(h, o) * wait
                        break@search
                    }
                    at = free
                }
            }
            begins[n] = at
        }
        return Turn(Step(o, null, o.t, s, from, Grid.s(at + o.workS + p.transitionS), begins), host, late, extra)
    }

    /**
     * Sessions of [p] laid along the other's timeline [fixed], from [start] until [endS]: a search over the clock
     * that keeps the best plans per minute. [p] may wait up to `together.max_wait_s` to start together with an item of
     * the other on the same station. With [spread] the best plan of every number of exercises is kept too, for a session
     * that goes on after [fixed]. Best first; the first may be the plan without any exercise.
     */
    private fun along(fixed: Fixed, p: Person, base: Picks, prev: Trait?, start: Double, endS: Double, spanS: Double, spread: Boolean = false): List<Along> {
        val host = fixed.steps
        val singles = singles(p, base)
        val top = singles.firstOrNull()?.gain ?: 0.0
        val cands = LinkedHashMap<Int, Option>()
        singles.take(k.alongK).forEach { cands[it.o.t.index] = it.o }
        for (g in Groups.CANONICAL.indices) {
            if ((p.need.target[Groups.CANONICAL[g]] ?: 0.0) < 1.0) continue
            val group = singles.filter { it.gain > 0.0 && it.o.t.primaryIndex == g }
            (group.take(k.groupK) + group.sortedByDescending { it.gain / p.seconds(it.o, it.s, false) }.take(k.groupK)).forEach { cands[it.o.t.index] = it.o }
        }
        for (h in host) {
            val t = h.t ?: continue
            if (h.warmup || h.end <= start) continue
            singles.filter { it.gain > 0.0 && it.gain > k.stationGain * top && t.closeness(it.o.t) == Closeness.STATION }.take(k.alongStationK).forEach { cands[it.o.t.index] = it.o }
            singles.firstOrNull { it.o.t.index == t.index && !it.o.unlocked }?.let { cands[it.o.t.index] = it.o }
        }
        // Beside an exercise that needs none of the other's stations, everybody keeps their own pace.
        val meets = cands.values.map { o -> host.any { h -> !h.warmup && h.t != null && turns(h.t, o.t) } }
        val buckets = TreeMap<Int, MutableList<Along>>()
        buckets[bucket(start)] = arrayListOf(Along(emptyList(), host, base, start, 0.0, 0.0, p.value(base)))
        val done = ArrayList<Along>()
        val order = compareByDescending<Along> { it.score }.thenBy { it.picks.key() }.thenBy { it.clock }
        while (buckets.isNotEmpty()) {
            val (at, list) = buckets.pollFirstEntry()!!
            val ranked = list.sortedWith(order).filter { !p.forbidden(it.picks) }
            val kept = ranked.take(k.alongBeam)
            val more = if (!spread) emptyList() else ranked.drop(k.alongBeam).distinctBy { it.picks.n }.filter { s -> kept.none { it.picks.n <= s.picks.n } }
            for (st in kept + more) {
                done += st
                p.missing(st.picks)
                val soFar = st.picks.sets()
                val sets = cands.values.map { if (fits(st.picks, it.t)) p.sets(it, soFar) else 0 }
                cands.values.forEachIndexed { i, o ->
                    if (sets[i] < 1) return@forEachIndexed
                    val from = starts(st.host, st.clock, o)
                    val chained = chained(st.lay.lastOrNull()?.t ?: prev, o.t)
                    var pen = 0.0
                    for (j in base.n until st.picks.n) pen += before(st.picks.o[j]!!, o)
                    // One set more than the need asks for is worth trying when it means more time together.
                    for (s in sets[i]..sets[i] + 1) {
                        if (s > sets[i] && !p.allows(o, s, soFar)) continue
                        val seconds = p.seconds(o, s, chained)
                        if (from[0] + seconds > endS + 1e-6) continue
                        val picks = st.picks.plus(o, s, p.seconds(o, s, false))
                        val value = p.value(picks)
                        for (f in from) {
                            val x = if (meets[i]) turn(fixed, st.host, p, o, s, f, chained) else Turn(Step(o, null, o.t, s, f, f + seconds), st.host, 0.0, 0.0)
                            val to = x.step.end
                            if (to > endS + 1e-6 || x.late > 0.0 && x.host.last().end > fixed.stop + 1e-6) continue
                            // While the other waits the two are together, but that is no reason to make them wait.
                            buckets.getOrPut(maxOf(bucket(to), at + 1)) { ArrayList() } += Along(
                                st.lay + x.step, x.host, picks, to, st.close + (beside(x.host, o, f, to) - x.extra) / spanS,
                                st.pen + pen + k.wIdle * (f - st.clock + x.late) / spanS, value,
                            )
                        }
                    }
                }
            }
        }
        return done.sortedWith(order)
    }

    private fun bucket(s: Double): Int = (s / k.bucketS).toInt()

    /** When [o] can start: right away, or with one of the next items on its station within the longest wait. */
    private fun starts(host: List<Step>, clock: Double, o: Option): List<Double> {
        val out = arrayListOf(clock)
        for (h in host) {
            val t = h.t ?: continue
            if (h.warmup || h.start <= clock + 1.0 || h.start - clock > k.maxWaitS) continue
            if (h.start !in out && t.closeness(o.t) <= Closeness.STATION) out += h.start
        }
        return out
    }

    /** The closeness that a visit full of [o] beside [h] would earn. An exercise one of the two dislikes counts as its station only. */
    private fun rate(h: Step, o: Option): Double {
        var c = h.t!!.closeness(o.t)
        if (c == Closeness.SAME && (o.unlocked || h.o?.unlocked == true)) c = Closeness.STATION
        val like = if (c == Closeness.SAME) Det.sqrt(o.facts.m * (h.o?.facts?.m ?: 1.0)) else 1.0
        return k.w * k.closeness[c.ordinal] * like
    }

    /** The closeness [o] earns beside [host] between [from] and [to], times the length of the visit. */
    private fun beside(host: List<Step>, o: Option, from: Double, to: Double): Double {
        var sum = 0.0
        for (h in host) {
            if (h.t == null || h.warmup) continue
            val over = minOf(to, h.end) - maxOf(from, h.start)
            if (over > 0.0) sum += rate(h, o) * over
        }
        return sum
    }

    // ---- The plans ----

    /** A finished plan before it is written down: both timelines with their types and values. */
    private class Draft(val a: Lane, val b: Lane, val score: Double)

    /** One person's part of a [Draft]. */
    private class Lane(val side: TogetherSide, val type: SessionType?, val addOn: SessionType?, val steps: List<Step>, val value: Double) {
        val end: Double get() = steps.lastOrNull()?.end ?: 0.0
    }

    /**
     * Both plan freely (27.4): the best plan over the session types, the same type for both unless none fits both. When both
     * asked for parts, only types without any other part are tried, unless those leave too much of the visit empty.
     */
    fun bothFree(a: TogetherSide, b: TogetherSide, budgetMin: Double): TogetherPlan? {
        val both = SessionType.entries.filter { it in a.needs && it in b.needs }.map { it to it }
        val pairs = both.ifEmpty { SessionType.entries.filter { it in a.needs }.flatMap { x -> SessionType.entries.filter { it in b.needs }.map { x to it } } }
        val limit = budgetMin * 60.0 - warmS
        val endS = budgetMin * 60.0
        var best: Draft? = null
        fun search(types: List<Pair<SessionType, SessionType>>) {
            for ((ta, tb) in types) {
                val pa = person(a, a.needs.getValue(ta), limit)
                val pb = person(b, b.needs.getValue(tb), limit)
                val st = fill(pa, pb, Picks(k.maxEx), Picks(k.maxEx), limit, limit, a.own, b.own)
                if (st.slots.isEmpty()) continue
                val laid = lay(order(st.slots, null, null), pa, pb, warmS, warmS)
                val e = extend(Open(pa, st.a, laid.first, st.va, a.own, warmS, endS), Open(pb, st.b, laid.second, st.vb, b.own, warmS, endS), limit)
                val score = e.a.value + e.b.value + st.close + e.close - short(e.a.value, a.own) - short(e.b.value, b.own) + parts(a, e.a.steps) + parts(b, e.b.steps)
                if (best == null || score > best!!.score + Det.TIE_EPS) best = Draft(Lane(a, ta, null, e.a.steps, e.a.value), Lane(b, tb, null, e.b.steps, e.b.value), score)
            }
        }
        val asked = listOf(a, b).map { it.wish - "CORE" }
        val (first, rest) = if (asked.any { it.isEmpty() }) pairs to emptyList() else {
            val wanted = asked[0] + asked[1]
            pairs.partition { (x, y) -> x.families.all { it in wanted } && y.families.all { it in wanted } }
        }
        search(first)
        if (rest.isNotEmpty() && (best?.let { maxOf(it.a.end, it.b.end) } ?: 0.0) < k.fill * endS) search(rest)
        return best?.let { write(it) }
    }

    /** A person's plan so far, from [start] where a person without any step begins until [end] at the latest. */
    private class Open(val p: Person, val picks: Picks, val steps: List<Step>, val value: Double, val own: Double, val start: Double, val end: Double) {
        val clock: Double get() = maxOf(start, steps.lastOrNull()?.end ?: start)
        val fixed: Fixed get() = Fixed(steps, p.transitionS, maxOf(end, clock))
        fun with(steps: List<Step>, value: Double = this.value): Open = Open(p, picks, steps, value, own, start, end)
    }

    /** Both after [extend], and the closeness minus waiting that it added. */
    private class Extended(val a: Open, val b: Open, val close: Double)

    /** Whoever still has time after the shared part goes on beside the other (27.4), first the one whose timeline ends first. */
    private fun extend(a: Open, b: Open, spanS: Double): Extended {
        /** [x] goes on beside [y]. */
        fun tail(x: Open, y: Open): Extended {
            if (x.end - x.clock < k.minTailS) return Extended(x, y, 0.0)
            val best = along(y.fixed, x.p, x.picks, last(x.steps), x.clock, x.end, spanS).maxWithOrNull(compareBy { it.score - short(it.value, x.own) })!!
            return Extended(x.with(x.steps + best.lay, best.value), y.with(best.host), best.close - best.pen)
        }
        if (a.clock > b.clock) return extend(b, a, spanS).let { Extended(it.b, it.a, it.close) }
        val first = tail(a, b)
        val second = tail(first.b, first.a)
        return Extended(second.b, second.a, first.close + second.close)
    }

    /**
     * One or both keep a challenge session (27.5). The one whose block ends last is the host; the other, the guest, is laid
     * along that block, after their own block when they have one. Then the time that is left is planned for both: the
     * host's add-on together with the rest of the guest's session. Null when there is nothing for the guest to train.
     */
    fun withBlock(a: TogetherSide, b: TogetherSide, budgetMin: Double): TogetherPlan? {
        val ta = timeline(a.block)
        val tb = timeline(b.block)
        val hostIsA = (ta.lastOrNull()?.end ?: 0.0) >= (tb.lastOrNull()?.end ?: 0.0)
        val host = if (hostIsA) a else b
        val guest = if (hostIsA) b else a
        val block = if (hostIsA) ta else tb
        val guestBlock = if (hostIsA) tb else ta
        val endS = budgetMin * 60.0
        val fixed = Fixed(block, host.transitionS, maxOf(endS, block.last().end))
        val spanS = maxOf(1.0, endS - warmS)
        val guestFree = guestBlock.isEmpty()
        val guestStart = if (guestFree) warmS else guestBlock.last().end + warmAddOnS
        val own = if (guestFree) guest.own else 0.0
        val guestNeeds = if (guestFree) guest.needs else guest.addOns

        class Lead(val type: SessionType, val p: Person, val along: Along)
        val leads = ArrayList<Lead>()
        fun worth(l: Along) = l.score - short(l.value, own) + parts(guest, l.lay)
        for ((t, need) in guestNeeds.toSortedMap()) {
            val p = person(guest, need, endS - guestStart)
            val all = along(fixed, p, Picks(k.maxEx), null, guestStart, addOnEnd(guestBlock, need, endS), spanS, spread = host.addOns.isNotEmpty())
            leads += Lead(t, p, all.maxWithOrNull(compareBy { worth(it) })!!)
            // Plans that finish an exercise about when the block ends can go on together with the add-on: the best one with
            // room for one more exercise, for two more, and so on.
            val near = all.filter { it.clock >= it.host.last().end - k.maxWaitS && it.clock <= it.host.last().end + warmAddOnS + k.maxWaitS }
            (1..k.leads).mapNotNull { room -> near.firstOrNull { it.picks.n <= k.maxEx - room } }.distinct().forEach { leads += Lead(t, p, it) }
        }
        if (guestFree && leads.all { it.along.lay.isEmpty() }) return null

        var best: Draft? = null
        fun offer(lead: Lead?, addOn: SessionType?, hostSteps: List<Step>, hostValue: Double, guestSteps: List<Step>, guestValue: Double, score: Double) {
            val h = Lane(host, null, addOn.takeIf { hostSteps.isNotEmpty() }, (lead?.along?.host ?: block) + hostSteps, hostValue)
            val g = Lane(guest, lead?.type.takeIf { guestFree }, lead?.type.takeIf { !guestFree && guestSteps.isNotEmpty() }, guestBlock + guestSteps, guestValue)
            val total = score - short(guestValue, own) + parts(guest, guestSteps) + (if (hostSteps.isEmpty()) 0.0 else parts(host, hostSteps))
            if (best == null || total > best!!.score + Det.TIE_EPS) best = if (hostIsA) Draft(h, g, total) else Draft(g, h, total)
        }
        if (leads.isEmpty()) offer(null, null, emptyList(), 0.0, emptyList(), 0.0, 0.0)
        for (l in leads) offer(l, null, emptyList(), 0.0, l.along.lay, l.along.value, l.along.score)

        val nothing = Picks(k.maxEx)
        // The add-on is searched beside the guest's most promising types only; each search is a small one.
        val types = leads.sortedByDescending { worth(it.along) }.map { it.type }.distinct().take(k.leads)
        for ((t, need) in host.addOns.toSortedMap()) {
            /** From when until when the add-on can last after the block as [steps] have it. */
            fun room(steps: List<Step>): Pair<Double, Double> = steps.last().end + warmAddOnS to addOnEnd(steps, need, endS)
            val (first, last) = room(block)
            if (last - first < k.minTailS) continue
            val h = person(host, need, last - first)
            if (leads.isEmpty()) {
                val lone = along(Fixed(guestBlock, guest.transitionS, endS), h, nothing, null, first, last, spanS).first()
                offer(null, t, lone.lay, lone.value, emptyList(), 0.0, lone.score)
            }
            for (l in leads) {
                if (l.type !in types) continue
                val p = l.p
                val lead = l.along
                val (hostStart, hostStop) = room(lead.host)
                if (hostStop - hostStart < k.minTailS) continue
                val guestStop = addOnEnd(guestBlock, p.need, endS)
                // The host's add-on beside what the guest does anyway, for a guest who has nothing more to share.
                val beside = along(Fixed(lead.lay, p.transitionS, guestStop), h, nothing, null, hostStart, hostStop, spanS).first()
                offer(l, t, beside.lay, beside.value, beside.host, lead.value, lead.score + beside.score)
                val prev = last(lead.lay)
                val begin = maxOf(hostStart, lead.clock)
                val st = fill(h, p, nothing, lead.picks, minOf(hostStop, guestStop) - begin, spanS, 0.0, own)
                if (st.slots.isEmpty()) continue
                val laid = lay(order(st.slots, null, prev), h, p, hostStart, lead.clock, lead.host, lead.lay)
                val e = extend(
                    Open(h, st.a, laid.first, st.va, 0.0, hostStart, hostStop), Open(p, st.b, lead.lay + laid.second, st.vb, own, guestStart, guestStop), spanS,
                )
                val wait = k.wIdle * (begin - lead.clock) / spanS
                offer(l, t, e.a.steps, e.a.value, e.b.steps, e.b.value, e.a.value + e.b.value + st.close + e.close + lead.close - lead.pen - wait)
            }
        }
        return best?.let { write(it) }
    }

    /** When what follows [block] ends at the latest: the visit's end, or the add-on's own capacity (17.6) when that is less. */
    private fun addOnEnd(block: List<Step>, need: Need, endS: Double): Double =
        if (block.isEmpty() || need.minutes == null) endS else minOf(endS, block.last().end + need.minutes * 60.0)

    private fun timeline(block: List<BlockItem>): List<Step> {
        var at = 0.0
        return block.map { i -> Step(null, i, i.slug?.let { bySlug[it] }, i.sets, at, at + i.seconds).also { at += i.seconds } }
    }

    /** The parts a timeline trains: the families of its exercises' main groups. */
    private fun trained(steps: List<Step>): Set<String> = steps.filter { it.o != null }.mapNotNull { it.t?.family }.toSortedSet()

    /**
     * The votes on the parts a session trains (27.4). A wish counts by how many of its parts are trained, and in full only
     * when they get `together.vote_share` of the sets outside core. Without a wish, the parts the person's own week plan has
     * that day count a little.
     */
    private fun parts(side: TogetherSide, steps: List<Step>): Double {
        val sets = TreeMap<String, Int>()
        for (s in steps) if (s.o != null) s.t?.family?.let { sets[it] = (sets[it] ?: 0) + s.sets }
        val main = sets.keys - "CORE"
        if (side.wish.isNotEmpty()) {
            val asked = main.filter { it in side.wish }.sumOf { sets.getValue(it) }
            val all = main.sumOf { sets.getValue(it) }
            val share = if ((side.wish - "CORE").isEmpty() || all == 0) 1.0 else minOf(1.0, asked / (k.voteShare * all))
            return k.wVote * share * side.wish.count { it in sets } / side.wish.size
        }
        if (side.planned.isEmpty()) return 0.0
        return k.wPlanned * (side.planned.count { it in main } - main.count { it !in side.planned })
    }

    // ---- The result (27.6) ----

    private fun write(d: Draft): TogetherPlan {
        val seconds = TreeMap<Closeness, Double>()
        Closeness.entries.forEach { seconds[it] = 0.0 }
        for (x in d.a.steps) for (y in d.b.steps) {
            val over = minOf(x.end, y.end) - maxOf(x.start, y.start)
            if (over > 0.0) seconds[closeness(x, y)] = seconds.getValue(closeness(x, y)) + over
        }
        val end = maxOf(d.a.end, d.b.end)
        return TogetherPlan(lane(d.a, d.b.steps), lane(d.b, d.a.steps), Grid.ratio(d.score), Grid.s(end / 60.0), seconds.mapValuesTo(TreeMap()) { Grid.s(it.value) })
    }

    private fun closeness(x: Step, y: Step): Closeness = if (x.t == null || y.t == null) Closeness.APART else x.t.closeness(y.t)

    private fun lane(h: Lane, other: List<Step>): TogetherLane {
        val steps = h.steps.map { x ->
            var with: Int? = null
            var best = 0.0
            other.forEachIndexed { i, y ->
                val over = minOf(x.end, y.end) - maxOf(x.start, y.start)
                if (over <= 0.0) return@forEachIndexed
                // The step with the most closeness over the time they share; without any, the one that overlaps longest.
                val rank = over * (k.closeness[closeness(x, y).ordinal] + 1e-3)
                if (rank > best) { best = rank; with = i }
            }
            TogetherStep(
                x.item?.slug ?: x.o?.t?.e?.slug, x.sets, Grid.s(x.start), Grid.s(x.end), with?.let { closeness(x, other[it]) } ?: Closeness.APART, with,
                x.item?.key, x.item?.name, x.warmup,
            )
        }
        val sets = TreeMap<String, Double>()
        for (x in h.steps) if (x.o != null) x.t?.primary?.let { sets[it] = (sets[it] ?: 0.0) + x.sets }
        val label = if (sets.isEmpty()) "" else Allocator.label(sets, addon = false)
        val t = trained(h.steps)
        val share = if (h.side.own > 0.0) h.value / h.side.own else 0.0
        return TogetherLane(h.type, h.addOn, label, Grid.ratio(share.coerceIn(0.0, 1.0)), steps, Groups.FAMILIES.keys.filter { it in h.side.wish && it !in t })
    }

    private companion object {
        /** A muscle coefficient that earns set credit (C44), as in ORD-1. */
        const val CREDIT_COEFF = 0.5

        /** The seconds grid a plan's times are on. */
        const val GRID_S = 0.1
        val TUNE_STEPS = listOf(1, -1)
    }
}
