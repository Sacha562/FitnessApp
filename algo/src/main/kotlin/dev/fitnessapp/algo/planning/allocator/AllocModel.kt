package dev.fitnessapp.algo.planning.allocator

import dev.fitnessapp.algo.accounting.setcredit.SetCredit
import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.det.Grid
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.planning.SessionTagRule
import dev.fitnessapp.algo.selection.time.TimeModel
import dev.fitnessapp.algo.targets.GroupTargets
import dev.fitnessapp.algo.targets.Targets
import dev.fitnessapp.algo.targets.WeeklyTargets

/**
 * The arithmetic of [Allocator] (ALGORITHMS_PLANNING 7) over arrays in canonical group order, with the params and the
 * week's targets read once. [Allocator.allocate] runs it once and builds the maps of an [Allocation]; the week planner
 * keeps one model for a whole run (hundreds of thousands of allocations) and reads the arrays.
 *
 * Sums keep the order the spec's maps had (floating-point addition is not associative): [alpha] is the alphabetical
 * order of the group ids, every other loop is canonical. The arrays belong to the model and hold the last [run]'s result.
 */
internal class AllocModel(targets: WeeklyTargets, private val qBase: Double, private val tagRules: List<SessionTagRule>, params: ParamView) {
    private val n = Groups.CANONICAL.size
    private val gts: Array<GroupTargets?> = Array(n) { targets.groups[Groups.CANONICAL[it]] }
    private val curves = Targets.Curves(targets, params)
    private val dose = TimeModel.DoseModel(params)
    private val stimBase = SetCredit.stim(qBase, params)
    private val rExclude = params.double("readiness.r_exclude")
    private val rFull = params.double("readiness.r_full")
    private val minTotals = params.table("allocator.min_total")
    private val pickFloor = params.table("targets.min_touch").getValue("improve")
    private val factor = DoubleArray(n) { gts[it]?.transform?.setFactor ?: 1.0 }
    private val scaled = factor.any { it < 1.0 }
    private val offset = IntArray(n) { gts[it]?.transform?.rirOffset ?: 0 }

    /** The canonical indices in alphabetical order of the group ids. */
    private val alpha: IntArray = (0 until n).sortedBy { Groups.CANONICAL[it] }.toIntArray()

    // The indirect-credit table (7.4): by source its targets, by target its sources (canonical and alphabetical order).
    private val rowTo: Array<IntArray>
    private val inFrom: Array<IntArray>
    private val inK: Array<DoubleArray>
    private val inFromAlpha: Array<IntArray>
    private val inKAlpha: Array<DoubleArray>

    /**
     * What half a set of group s (row) credits to group t, in steps of the RATIO grid. When every value of the table is a
     * whole number of steps ([onGrid]), the credits of half sets are too, and are counted in steps instead of rounded.
     */
    private val steps: Array<IntArray>
    private val onGrid: Boolean

    /** Bit mask of the groups whose credit a set of group i changes: i and its indirect targets. */
    private val touched: IntArray

    private val primary: IntArray
    private val rest: IntArray

    // The projected dose (7.6).
    private val stimIndirect = DoubleArray(n)
    private val fatIndirect = DoubleArray(n)
    private val novelty: DoubleArray
    private val tissueRate: Array<DoubleArray>
    private val sysRate: DoubleArray
    private val sysDivisor = params.double("setcredit.sys_divisor")
    private val stimOf: (Double) -> Double
    private val fatOf: (Double) -> Double

    init {
        val table = Allocator.indirectTable(params)
        val k = Array(n) { DoubleArray(n) }
        val has = Array(n) { BooleanArray(n) }
        for (s in 0 until n) table[Groups.CANONICAL[s]]?.forEach { (t, x) -> val i = Groups.CANONICAL.indexOf(t); k[s][i] = x; has[s][i] = true }
        rowTo = Array(n) { s -> (0 until n).filter { has[s][it] }.toIntArray() }
        inFrom = Array(n) { t -> (0 until n).filter { has[it][t] }.toIntArray() }
        inK = Array(n) { t -> DoubleArray(inFrom[t].size) { k[inFrom[t][it]][t] } }
        inFromAlpha = Array(n) { t -> alpha.filter { has[it][t] }.toIntArray() }
        inKAlpha = Array(n) { t -> DoubleArray(inFromAlpha[t].size) { k[inFromAlpha[t][it]][t] } }
        steps = Array(n) { s -> IntArray(n) { t -> kotlin.math.round((k[s][t] + (if (s == t) 1.0 else 0.0)) * STEPS_PER_HALF).toInt() } }
        onGrid = (0 until n).all { s -> (0 until n).all { t -> kotlin.math.abs((k[s][t] + (if (s == t) 1.0 else 0.0)) * STEPS_PER_HALF - steps[s][t]) < 1e-9 } }
        touched = IntArray(n) { s -> rowTo[s].fold(1 shl s) { m, t -> m or (1 shl t) } }
        val order = params.strings("allocator.primary_order").map { Groups.CANONICAL.indexOf(it) }
        primary = order.toIntArray()
        rest = (0 until n).filter { it !in order }.toIntArray()
        val stims = params.doubles("setcredit.stim_rir")
        val stimAbove = params.double("setcredit.stim_rir_above")
        val fats = params.doubles("setcredit.fat_rir")
        val fatAbove = params.double("setcredit.fat_rir_above")
        stimOf = { q -> SetCredit.table(q, stims, stimAbove) }
        fatOf = { q -> SetCredit.table(q, fats, fatAbove) }
        for (i in 0 until n) { stimIndirect[i] = stimOf(qBase + offset[i]); fatIndirect[i] = fatOf(qBase + offset[i]) }
        val nov = params.table("setcredit.novelty").getValue("over_21d")
        novelty = DoubleArray(n) { if (gts[it]?.reentry?.active == true) nov else 1.0 }
        val tr = params.table("allocator.tissue_rate")
        tissueRate = Array(Groups.TISSUES.size) { t -> DoubleArray(n) { tr["${Groups.CANONICAL[it]}:${Groups.TISSUES[t]}"] ?: 0.0 } }
        val sr = params.table("allocator.sys_rate")
        sysRate = DoubleArray(n) { sr.getValue(Groups.CANONICAL[it]) }
    }

    /**
     * What one kind of session may train, whatever came before it: the type or add-on, the day's availability, the
     * forbidden groups and tags, and the user's own pick (7.10).
     */
    inner class Shape(
        type: SessionType, available: Map<String, Boolean>, forbiddenGroups: Set<String>, forbiddenTags: Set<String>, val addOn: AddOnSlot?, pick: Set<String>,
    ) {
        val picked = BooleanArray(n)
        val picks = pick.isNotEmpty()

        /** The families whose main group the time fit keeps (7.10), as canonical indices. */
        val pickFamilies: List<IntArray> = pick.map { f -> Groups.FAMILIES.getValue(f).map { Groups.CANONICAL.indexOf(it) }.toIntArray() }

        /** The groups that may get sets, and why another member group may not (0.6), by canonical index. */
        val open: IntArray
        val closed: Array<String?> = arrayOfNulls(n)
        val warm = addOn == null
        val minTotal = if (picks) 1e-9 else minTotals.getValue(if (addOn != null) "addon" else "standalone")

        /** The group-count tags the session must not acquire (C11, C12, C33). */
        val caps: List<SessionTagRule> = tagRules.filter { it.tag in forbiddenTags && it.tag in Allocator.TAG_CAPPED && it.countsGroups }

        /** The RIR target of a group that gets direct sets, with the add-on's floor. */
        val q = DoubleArray(n) { val x = qBase + offset[it]; maxOf(x, addOn?.minRir?.toDouble() ?: x) }
        val stimDirect = DoubleArray(n) { stimOf(q[it]) }
        val fatDirect = DoubleArray(n) { fatOf(q[it]) }

        init {
            Allocator.pickedGroups(pick).forEach { picked[Groups.CANONICAL.indexOf(it)] = true }
            val members = LinkedHashSet<String>()
            (addOn?.families ?: type.families).forEach { members += Groups.FAMILIES.getValue(it) }
            if (addOn == null && type != SessionType.CORE) members += Groups.FAMILIES.getValue("CORE")
            for (i in 0 until n) if (picked[i]) members += Groups.CANONICAL[i]
            if (addOn != null) members.retainAll { it in addOn.allowedGroups && it !in addOn.forbidGroups }
            val out = ArrayList<Int>()
            for (i in 0 until n) {
                val g = Groups.CANONICAL[i]
                val gt = gts[i]
                if (g !in members || gt == null || gt.status == "skip") continue
                when {
                    gt.status == "covered" -> closed[i] = "COVERED_BY_CHALLENGE"
                    g in forbiddenGroups && !picked[i] -> closed[i] = "PROTECT_REST"
                    available[g] != true -> closed[i] = "NO_ELIGIBLE_EXERCISE"
                    else -> out += i
                }
            }
            open = out.toIntArray()
        }
    }

    // ---- The last run's result ----

    /** Null when the session is feasible, else the reason code (0.6). */
    var reason: String? = null
        private set

    /** Why a group was left out before the time fit, by canonical index. */
    val dropped: Array<String?> = arrayOfNulls(n)
    val wanted = DoubleArray(n)
    val beforeFit = BooleanArray(n)
    val normal = DoubleArray(n)
    val direct = DoubleArray(n)

    /** Credited FS on the RATIO grid; -1 for a group without credit. */
    val credit = DoubleArray(n)
    val vhyp = DoubleArray(n)

    /** The estimated length in seconds. */
    var estS: Double = 0.0
        private set

    /** Cuts of the time fit since the model was made (the planner's work counter). */
    var cuts: Int = 0
        private set

    val setFactor: DoubleArray get() = factor
    val rirOffset: IntArray get() = offset

    /**
     * Allocates one session (7.4): [v] is the Vhyp accounted before it, [opp] the sessions left that include each group,
     * [r] the readiness at its start. True when it is feasible; [reason] says why not.
     */
    fun run(shape: Shape, v: DoubleArray, opp: IntArray, r: DoubleArray, budgetMin: Double): Boolean {
        reason = null
        want(shape, v, opp, r)
        if (sumAlpha(wanted) < shape.minTotal) return fail("NOTHING_TO_TRAIN")
        net(shape)

        // 3. Time fit with the dose estimator, on the sets done after step 4's transforms (D79).
        for (i in 0 until n) beforeFit[i] = normal[i] > 0.0
        val budgetS = budgetMin * 60.0
        estS = dose.estDose(direct, shape.warm)
        if (estS > budgetS + 1e-9 && !fit(shape, v, r, budgetS)) return fail("TIME_SHORT")

        // 4. Session transforms (C13, C27, C51) are in [direct] already; the add-on's set cap comes on top.
        val cap = shape.addOn?.maxSets
        if (cap != null) {
            while (sumAlpha(direct) > cap + 1e-9) {
                val i = cheapest(direct) { true }
                if (i < 0) break
                direct[i] = less(direct[i])
            }
            estS = dose.estDose(direct, shape.warm)
        }
        for (i in 0 until n) credit[i] = creditOf(i, direct)
        var total = 0.0
        for (i in alpha) if (credit[i] > 0.0) total += credit[i]
        if (total < shape.minTotal) return fail("NOTHING_TO_TRAIN")
        for (i in 0 until n) {
            val c = credit[i]
            vhyp[i] = if (c < 0.0) 0.0 else Grid.ratio(c * (if (direct[i] > 0.0) shape.stimDirect[i] else stimIndirect[i]) * (0.5 + 0.5 * r[i]))
        }
        return true
    }

    /** The sets each open group wants on its own (7.4 step 0). */
    private fun want(shape: Shape, v: DoubleArray, opp: IntArray, r: DoubleArray) {
        for (i in 0 until n) { dropped[i] = shape.closed[i]; wanted[i] = 0.0 }
        for (i in shape.open) {
            val gt = gts[i]!!
            val remFS = maxOf(0.0, gt.t - v[i]) / stimBase
            val pick = shape.picked[i]
            if (remFS <= 1e-9 && !pick) { dropped[i] = "TARGETS_MET"; continue }
            if (r[i] < rExclude && !pick) { dropped[i] = "RECOVERING"; continue }
            var x = Groups.ceilHalf(remFS / maxOf(1, opp[i])).coerceIn(gt.minTouch, gt.capS)
            if (r[i] < rFull) x = Groups.roundHalf(x * r[i])
            if (pick) x = maxOf(x, pickFloor)
            if (x > 0.0) wanted[i] = x
        }
    }

    /** Steps 1 and 2 of 7.4 from [wanted]: the session's sets before the time fit, and the sets done of them. */
    private fun net(shape: Shape) {
        // 1. Expected indirect credit: primaries first, then the rest in canonical order.
        normal.fill(0.0)
        for (i in primary) net(i)
        for (i in rest) net(i)
        // 2. Tag caps (C11, C12, C33): the session must not acquire a forbidden group-count tag.
        for (rule in shape.caps) capTag(rule)
        for (i in 0 until n) direct[i] = done(i, normal[i])
    }

    private fun fail(code: String): Boolean {
        reason = code
        return false
    }

    /** Fatigue per group of the last run's projected dose (7.6), 0 for a group without credit. */
    fun fat(shape: Shape): DoubleArray = DoubleArray(n) { i ->
        val c = credit[i]
        if (c < 0.0) 0.0 else Grid.ratio(c * (if (direct[i] > 0.0) shape.fatDirect[i] else fatIndirect[i]) * novelty[i])
    }

    /** Fatigue per tissue channel of the last run's projected dose, 0 for none. */
    fun tissue(shape: Shape): DoubleArray = DoubleArray(tissueRate.size) { t ->
        val rate = tissueRate[t]
        var s = 0.0
        for (i in alpha) if (direct[i] > 0.0) s += direct[i] * rate[i] * shape.fatDirect[i]
        if (s > 0.0) Grid.ratio(s) else 0.0
    }

    /** The systemic load of the last run's projected dose. */
    fun sys(): Double {
        var s = 0.0
        for (i in alpha) if (direct[i] > 0.0) s += direct[i] * sysRate[i]
        return Grid.ratio(s / sysDivisor)
    }

    /** The dose's end, in milliseconds after the session's start. */
    fun doseMs(): Long = kotlin.math.round(estS * 1000.0).toLong()

    /** Whether the last run's credit reaches [rule] (0.3). */
    fun reached(rule: SessionTagRule): Boolean = rule.countsGroups && creditOver(rule, credit) >= rule.minHardSets - 1e-9

    /** The first group of [family] in the allocator's order that has sets before the time fit (7.10), or -1. */
    private fun mainGroup(family: IntArray): Int {
        for (i in primary) if (normal[i] > 0.0 && i in family) return i
        for (i in rest) if (normal[i] > 0.0 && i in family) return i
        return -1
    }

    private fun sumAlpha(x: DoubleArray): Double {
        var s = 0.0
        for (i in alpha) if (x[i] > 0.0) s += x[i]
        return s
    }

    private fun net(i: Int) {
        if (wanted[i] <= 0.0) return
        val from = inFromAlpha[i]
        val k = inKAlpha[i]
        var ind = 0.0
        for (j in from.indices) ind += normal[from[j]] * k[j]
        normal[i] = maxOf(0.0, Groups.ceilHalf(wanted[i] - ind))
    }

    /** `credit = direct + indirect(direct)` of group [i] from the half sets [d] on the RATIO grid; -1 without credit. */
    private fun creditOf(i: Int, d: DoubleArray): Double {
        val from = inFrom[i]
        if (from.isEmpty()) return if (d[i] > 0.0) d[i] else -1.0
        val k = inK[i]
        var ind = 0.0
        for (j in from.indices) { val x = d[from[j]]; if (x > 0.0) ind += k[j] * x }
        val v = d[i] + ind
        return if (v > 0.0) Grid.ratio(v) else -1.0
    }

    private fun creditOver(rule: SessionTagRule, c: DoubleArray): Double {
        var s = 0.0
        for (g in rule.groups) { val i = Groups.CANONICAL.indexOf(g); if (i >= 0 && c[i] > 0.0) s += c[i] }
        return s
    }

    /** The group with sets in [x] that weighs least (then the most sets, then canonical order), or -1. */
    private inline fun cheapest(x: DoubleArray, from: (Int) -> Boolean): Int {
        var best = -1
        for (i in 0 until n) {
            if (x[i] <= 0.0 || !from(i)) continue
            if (best < 0 || gts[i]!!.w < gts[best]!!.w || (gts[i]!!.w == gts[best]!!.w && x[i] > x[best])) best = i
        }
        return best
    }

    private fun less(x: Double): Double = (x - 0.5).let { if (it <= 1e-9) 0.0 else it }

    private fun capTag(rule: SessionTagRule) {
        val groups = rule.groups.map { Groups.CANONICAL.indexOf(it) }
        while (true) {
            for (i in 0 until n) credit[i] = creditOf(i, normal)
            if (creditOver(rule, credit) <= rule.minHardSets - 1.0 + 1e-9) return
            // The rule groups and the groups that credit them indirectly (a gap day leaves the rule groups without direct
            // sets; the reverse pec deck's upper-back credit is what reaches the cap).
            val i = cheapest(normal) { g -> g in groups || rowTo[g].any { it in groups } }
            if (i < 0) return
            normal[i] = less(normal[i])
        }
    }

    /** The sets done of [x] planned sets of group [i]: never below one set under a deload or re-entry factor. */
    private fun done(i: Int, x: Double): Double = if (x > 0.0 && factor[i] < 1.0) maxOf(1.0, Groups.roundHalf(x * factor[i])) else x

    // ---- The time fit (7.4 step 3) ----

    private val v0 = DoubleArray(n)
    private val quality = DoubleArray(n)
    private val u0 = DoubleArray(n)

    /** The credit of [direct] in steps of the RATIO grid, when it is [onGrid]. */
    private val units = IntArray(n)

    /** The groups with sets, in canonical order. */
    private val active = IntArray(n)

    /** Each group's weighted utility gain at the current sets. */
    private val gain = DoubleArray(n)

    /** Per group, the cut that is considered next: its sets, its sets done, the seconds it saves and the utility it costs. */
    private val cutTo = DoubleArray(n)
    private val cutDone = DoubleArray(n)
    private val cutTime = DoubleArray(n)
    private val cutCost = DoubleArray(n)

    private fun gainOf(i: Int, c: Double): Double =
        if (c < 0.0 || !curves.scored[i]) 0.0 else curves.weight(i) * (curves.of(i, v0[i] + c * stimBase * quality[i]) - u0[i])

    /** The utility of [direct] (7.4), summed in canonical order. */
    private fun utility(): Double {
        var u = 0.0
        for (i in 0 until n) u += gainOf(i, creditOf(i, direct))
        return u
    }

    /** The credit of group [t] with the cut of group [i] made in [direct]. */
    private fun creditAfter(t: Int, i: Int): Double {
        if (!onGrid) return withCut(i) { creditOf(t, direct) }
        val u = units[t] - steps[i][t] * halves(direct[i] - cutDone[i])
        return if (u > 0) u / STEPS else -1.0
    }

    private fun halves(sets: Double): Int = (sets * 2.0).toInt()

    /**
     * Drops the cheapest utility per minute until the session fits [budgetS]; false when nothing more can be dropped.
     * A cut's cost per minute is compared on the 1e-6 grid. The cost is the difference of two sums over all groups, but a
     * cut changes few of them, so it is first taken from those terms alone; that is within 1e-3 of a grid step, and only
     * a value that close to a rounding boundary is computed again from the full sums. The time is treated the same way.
     */
    private fun fit(shape: Shape, v: DoubleArray, r: DoubleArray, budgetS: Double): Boolean {
        for (i in 0 until n) {
            v0[i] = v[i]
            quality[i] = 0.5 + 0.5 * r[i]
            u0[i] = curves.of(i, v[i])
        }
        if (onGrid) {
            units.fill(0)
            for (i in 0 until n) if (direct[i] > 0.0) { val h = halves(direct[i]); units[i] += steps[i][i] * h; for (t in rowTo[i]) units[t] += steps[i][t] * h }
        }
        for (i in 0 until n) gain[i] = gainOf(i, creditOf(i, direct))
        var keep = 0
        for (f in shape.pickFamilies) mainGroup(f).let { if (it >= 0) keep = keep or (1 shl it) }
        var m = 0
        for (i in 0 until n) if (normal[i] > 0.0) { active[m++] = i; prepare(i) }
        var raw = dose.rawSum(direct, shape.warm)
        while (estS > budgetS + 1e-9) {
            var best = -1
            var bestRatio = Double.MAX_VALUE
            var bestEst = 0.0
            for (a in 0 until m) {
                val i = active[a]
                if (cutTo[i] <= 0.0 && keep and (1 shl i) != 0) continue
                val est = estAfter(i, raw + cutTime[i], shape.warm)
                val dm = (estS - est) / 60.0
                if (dm <= 1e-9) continue
                val ratio = perMinute(i, dm)
                if (ratio < bestRatio) { bestRatio = ratio; best = i; bestEst = est }
            }
            if (best < 0) return shape.picks
            cuts++
            gain[best] = gainOf(best, creditAfter(best, best))
            for (t in rowTo[best]) gain[t] = gainOf(t, creditAfter(t, best))
            if (onGrid) {
                val h = halves(direct[best] - cutDone[best])
                units[best] -= steps[best][best] * h
                for (t in rowTo[best]) units[t] -= steps[best][t] * h
            }
            normal[best] = cutTo[best]
            direct[best] = cutDone[best]
            raw += cutTime[best]
            estS = bestEst
            var kept = 0
            for (a in 0 until m) {
                val i = active[a]
                if (normal[i] <= 0.0) continue
                active[kept++] = i
                if (touched[best] and touched[i] != 0) prepare(i)
            }
            m = kept
        }
        return true
    }

    /** The next cut of group [i]: half a set (more until the sets done change), or all of it below the minimum touch. */
    private fun prepare(i: Int) {
        var x = normal[i] - 0.5
        while (x > 1e-9 && done(i, x) == direct[i]) x -= 0.5
        if (x <= 1e-9) x = 0.0
        val c = if (onGrid && !scaled) (units[i] - steps[i][i] * halves(normal[i] - x)) / STEPS
        else {
            val was = normal[i]
            normal[i] = x
            creditOf(i, normal).also { normal[i] = was }
        }
        if ((if (c < 0.0) 0.0 else c) < gts[i]!!.minTouch - 1e-9) x = 0.0
        cutTo[i] = x
        cutDone[i] = done(i, x)
        cutTime[i] = dose.term(i, cutDone[i]) - dose.term(i, direct[i])
        var cost = gain[i] - gainOf(i, creditAfter(i, i))
        for (t in rowTo[i]) cost += gain[t] - gainOf(t, creditAfter(t, i))
        cutCost[i] = cost
    }

    /** The estimated seconds after group [i]'s cut, where [raw] is that sum up to rounding errors. */
    private fun estAfter(i: Int, raw: Double, warm: Boolean): Double {
        val y = raw * 10.0
        val f = kotlin.math.floor(y)
        val frac = y - f
        if (kotlin.math.abs(frac - 0.5) > SAFE) return (if (frac < 0.5) f else f + 1.0) / 10.0
        return withCut(i) { dose.estDose(direct, warm) }
    }

    /** The utility group [i]'s cut costs per minute, on the 1e-6 grid. */
    private fun perMinute(i: Int, dm: Double): Double {
        val y = cutCost[i] / dm * 1e6
        val f = kotlin.math.floor(y)
        if (kotlin.math.abs(y - f - 0.5) > SAFE) return kotlin.math.round(y) / 1e6
        return Allocator.round6((utility() - withCut(i) { utility() }) / dm)
    }

    private inline fun <T> withCut(i: Int, f: () -> T): T {
        val had = direct[i]
        direct[i] = cutDone[i]
        val x = f()
        direct[i] = had
        return x
    }

    private companion object {
        /** Steps of the RATIO grid per set, and per half set. */
        const val STEPS = 1e4
        const val STEPS_PER_HALF = 5e3

        /** How close to a rounding boundary an approximated value is computed again exactly, in grid steps. */
        const val SAFE = 1e-3
    }
}
