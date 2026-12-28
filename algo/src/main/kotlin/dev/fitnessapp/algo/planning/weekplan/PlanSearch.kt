package dev.fitnessapp.algo.planning.weekplan

import dev.fitnessapp.algo.accounting.readiness.Dose
import dev.fitnessapp.algo.accounting.readiness.PlanDose
import dev.fitnessapp.algo.accounting.readiness.PlanReadiness
import dev.fitnessapp.algo.accounting.readiness.Readiness
import dev.fitnessapp.algo.accounting.readiness.ReadinessModel
import dev.fitnessapp.algo.accounting.readiness.ReadinessOut
import dev.fitnessapp.algo.challenge.contract.ContractWindow
import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.core.det.Grid
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.planning.allocator.AllocModel
import dev.fitnessapp.algo.planning.allocator.Allocation
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.selection.time.TimeModel
import dev.fitnessapp.algo.targets.Targets
import dev.fitnessapp.algo.targets.runs.Runs
import java.time.Instant
import java.time.LocalDate
import java.util.TreeMap

/** What happens when a session is added to a plan: the [Step] it becomes, or the hard rule that forbids it. */
internal sealed interface Outcome

/** A plan that breaks a hard constraint: the reason code (0.6) and the point it failed at. */
internal class Dead(val code: String, val point: Int) : Outcome

/** One session of a plan: its point and choice, the start it got among the point's candidates (D77), and the plan before it. */
internal class Step(val point: Point, val choice: Int, val start: Int, val alloc: Allocated, val ready: Ready, val before: State) : Outcome

/** The plan's sessions up to one point, and everything the later ones and the objective read about them (canonical group order). */
internal class State(
    /** The last session; null for the plan without sessions. */
    val last: Step?,
    val count: Int,
    /** Vhyp accounted so far: done, committed and the plan's sessions. */
    val v: DoubleArray,
    /** Weighted utility per group at [v]. */
    val u: DoubleArray,
    val trained: IntArray,
    /** Starts (ms) of the heavy-lower sessions (H6) and dates (epoch days) of the gap-rule sessions (H1), other weeks' included. */
    val heavy: LongArray,
    val tagged: LongArray,
    val doses: Array<PlanDose?>,
    val runPenalty: Double,
    val lowG: Int,
    val spill: Double,
    val free: Int,
    val addOns: Int,
    /** Bit mask of the week's days with a gym visit. */
    val gymDays: Int,
    val prefix: Prefix,
) : Outcome {
    fun steps(): List<Step> = generateSequence(last) { it.before.last }.toList().asReversed()
}

/**
 * A plan's sessions so far as the later ones see them, which is what readiness and allocations are memoised on. Two plans
 * share a prefix only when every session so far has the same start, sets and dose (D168): the same choices are not
 * enough, because a session's sets also depend on the sessions still to come (`opp_g`).
 */
internal class Prefix(val parent: Prefix?, val last: Allocated?, val seq: Int, times: Int) {
    val ready = arrayOfNulls<Ready>(times)
}

/** Readiness at one start, and the plan whose doses it was computed from. */
internal class Ready(val at: ReadinessModel.At, val of: State, val out: PlanReadiness)

/** One allocation of the search: its inputs, and what the search reads of the result. */
internal class Allocated(
    val point: Point,
    val type: SessionType,
    val start: Int,
    val opp: Long,
    val before: State,
    val ready: Ready,
    val reason: String?,
    val vhyp: DoubleArray,
    val heavy: Boolean,
    /** The session carries a tag of the gap rule (H1). */
    val gapTag: Boolean,
    val runPenalty: Double,
    /** Credit on the skipped groups, in the order of the week's targets. */
    val skipped: DoubleArray?,
    val dose: PlanDose?,
) {
    var full: Allocation? = null

    /** Whether the sessions after this one cannot tell it from [o], another allocation of the same choice (D168). */
    fun sameAs(o: Allocated): Boolean = this === o || (start == o.start && vhyp.contentEquals(o.vhyp) && dose!!.sameAs(o.dose!!))
}

/**
 * The search of `weekplan` (ALGORITHMS_PLANNING 8.6): every plan in lexicographic order of its choices, depth-first, with
 * the work of a shared beginning done once.
 *
 * A session's sets depend on the sessions after it (`opp_g`, the sessions left that train a group), so a beginning has
 * one [State] per combination of later sessions per family. A [Level] holds those of one chosen session while the
 * choices up to it stay the same, which also bounds the memory. The last session of a plan is not kept.
 *
 * All values live in arrays in canonical group order; the maps of an [Allocation] or a [ReadinessOut] are only built for
 * the plans that are looked at afterwards.
 */
internal class PlanSearch(private val ctx: WeeklyPlanner.Context) {
    private val input: WeekPlanInput = ctx.input
    private val params: ParamView = ctx.params
    private val points = ctx.points
    private val n = Groups.CANONICAL.size

    private val model = AllocModel(input.targets, input.qBase, input.tagRules, params)
    private val curves = Targets.Curves(input.targets, params)
    private val gts = Array(n) { input.targets.groups[Groups.CANONICAL[it]] }
    private val skipGroups: IntArray = input.targets.groups.filter { it.value.status == "skip" }.keys.map { Groups.CANONICAL.indexOf(it) }.filter { it >= 0 }.toIntArray()

    private val trainedMin = params.double("setcredit.trained_min_credit")
    private val heavyFs = params.double("weekplan.heavy_lower_fs")
    private val heavyH = params.double("weekplan.heavy_lower_min_h")
    private val rFull = params.double("readiness.r_full")
    private val gLow = params.double("weekplan.g_low")
    private val tieBand = params.double("weekplan.tie_band")
    private val freqBonus = params.double("weekplan.freq_bonus")
    private val protectW = params.double("weekplan.protect_w")
    private val consecW = params.double("weekplan.consec_w")
    private val consecFree = params.int("weekplan.consec_free")
    private val sessionCostW = params.double("weekplan.session_cost")
    private val addOnCostW = params.double("weekplan.addon_cost")
    private val noRestW = params.double("weekplan.no_rest_w")
    private val skipW = params.double("weekplan.skip_w")
    private val lowGW = params.double("weekplan.lowg_w")
    private val stabilityW = params.double("weekplan.stability_w")

    private val lower = indices(listOf("quads", "hamstrings", "glutes"))
    private val legs = indices(Groups.FAMILIES.getValue("LEGS"))

    /** The groups each session type trains, by its ordinal. */
    private val members: Array<IntArray> = Array(SessionType.entries.size) { indices(families(SessionType.entries[it]).flatMap { f -> Groups.FAMILIES.getValue(f) }) }

    /** Sessions per family packed into one number, 16 bits each: what one session of a type adds. */
    private val adds = LongArray(SessionType.entries.size) { t -> families(SessionType.entries[t]).fold(0L) { s, f -> s + (1L shl (LANE * FAMILY_ORDER.indexOf(f))) } }
    private val familyOf = IntArray(n) { FAMILY_ORDER.indexOf(Groups.familyOf(Groups.CANONICAL[it])) }

    private val readiness = ReadinessModel(ctx.baseDoses, points.flatMap { p -> p.starts.map { it.first } + p.start }.minOrNull() ?: input.now, params)

    /** The distinct candidate starts, and each point's candidates as indices into them. */
    private val times: List<ReadinessModel.At>
    private val timeOf: Array<IntArray>

    private val shapes: Array<Array<AllocModel.Shape?>> = Array(points.size) { arrayOfNulls(points[it].options.size * points[it].starts.size) }

    /** H3: whether a hard all-gym window excludes a standalone session at each candidate start. */
    private val excluded: Array<BooleanArray> = Array(points.size) { i ->
        val p = points[i]
        BooleanArray(p.starts.size) { p.standalone && ctx.hardWindows(p.starts[it].first, p.starts[it].second).any { w -> w.scope == "all_gym" } }
    }
    private val epochDay = LongArray(points.size) { points[it].date.toEpochDay() }

    private val firstDay = input.monday.toEpochDay()
    private val dayBits = IntArray(points.size) { dayBit(points[it].date) }
    private val fixedDays: Int = input.fixed.fold(0) { m, f -> m or dayBit(f.date) }

    /** The weekly penalty windows still ahead (8.6), with the readiness instant at their end. */
    private class Penalty(val w: ContractWindow, val at: ReadinessModel.At, val groups: IntArray)
    private val penalties: List<Penalty> = input.protectedWindows.filter { it.mode == "penalty" && it.to.isAfter(input.now) }
        .map { w -> Penalty(w, readiness.At(w.to), indices(w.groups.filter { it in Groups.CANONICAL })) }

    private val root: State

    /** Work done so far; the guard test bounds it, because time depends on the machine. */
    class Work { var plans = 0; var allocations = 0; var readiness = 0 }
    val work = Work()

    init {
        val seen = TreeMap<Instant, Int>()
        val all = ArrayList<ReadinessModel.At>()
        timeOf = Array(points.size) { i -> IntArray(points[i].starts.size) { c -> val t = points[i].starts[c].first; seen.getOrPut(t) { all += readiness.At(t); all.size - 1 } } }
        times = all
        val general = input.priorGeneral + input.fixed.filter { it.general }
        val gapTags = input.gapRule?.appliesToTags.orEmpty()
        val v = DoubleArray(n) { val g = Groups.CANONICAL[it]; (input.done[g] ?: 0.0) + (input.committed[g] ?: 0.0) }
        root = State(
            last = null, count = 0, v = v, u = DoubleArray(n) { curves.weight(it) * curves.of(it, v[it]) },
            trained = IntArray(n) { input.sessionsTraining[Groups.CANONICAL[it]] ?: 0 },
            heavy = general.filter { it.heavyLowerFs >= heavyFs - 1e-9 }.map { it.start.toEpochMilli() }.toLongArray(),
            tagged = general.filter { it.tags.any { t -> t in gapTags } }.map { it.date.toEpochDay() }.toLongArray(),
            doses = emptyArray(), runPenalty = 0.0, lowG = 0, spill = 0.0, free = 0, addOns = 0, gymDays = fixedDays, prefix = Prefix(null, null, 0, times.size),
        )
    }

    private fun families(t: SessionType): List<String> = if (t == SessionType.CORE) t.families else t.families + "CORE"

    private fun indices(groups: List<String>): IntArray = groups.map { Groups.CANONICAL.indexOf(it) }.toIntArray()

    private fun dayBit(d: LocalDate): Int = (d.toEpochDay() - firstDay).let { if (it in 0..6) 1 shl it.toInt() else 0 }

    // ---- Enumeration ----

    /** One chosen session of the plan at hand, with what was worked out under the choices up to it. */
    private inner class Level {
        var point: Point = points[0]
        var choice = 0
        var type = SessionType.LEGS
        /** What this session adds to the family counts; 0 for an add-on, which is no standalone session. */
        var adds = 0L
        /** The family counts of the earlier standalone sessions with this very start. */
        var sameStart = 0L

        /** The state after this session per family counts of the sessions after it, and the allocations behind them. */
        val states = Memo()
        val allocations = Memo()
        val prefixes = ArrayList<Prefix>()

        fun clear() {
            states.clear()
            allocations.clear()
            prefixes.clear()
        }
    }

    private val levels = ArrayList<Level>()
    private var depth = 0
    private var prefixes = 0
    private val choice = IntArray(points.size)

    private fun push(p: Point, c: Int) {
        if (levels.size == depth) levels += Level()
        val l = levels[depth]
        l.clear()
        l.point = p
        l.choice = c
        l.type = p.options[c]!!
        l.adds = if (p.standalone) adds[l.type.ordinal] else 0L
        l.sameStart = 0L
        for (i in 0 until depth) if (levels[i].point.start == p.start) l.sameStart += levels[i].adds
        depth++
    }

    /** Per point and choice, why the plan with only that choice (every other point at its first option) breaks a hard rule. */
    private val witness = TreeMap<Int, Dead>()

    /** Visits every feasible plan with at most `kMax` sessions on free days, in lexicographic order of the choices. */
    fun enumerate(visit: (Eval) -> Unit) = walk { visit(it); true }

    /** The choices of the first feasible plan; null when there is none. */
    fun first(): IntArray? {
        var out: IntArray? = null
        walk { out = it.choice; false }
        return out
    }

    /** [enumerate] for as long as [visit] returns true. */
    private fun walk(visit: (Eval) -> Boolean) {
        depth = 0
        var going = true
        fun rec(i: Int, freeUsed: Int, others: Int, at: Int) {
            if (i == points.size) {
                work.plans++
                val out = leaf()
                if (out is Eval) going = visit(out) else if (others <= 1) witness[at] = out as Dead
                return
            }
            val p = points[i]
            for (c in p.options.indices) {
                val t = p.options[c]
                val used = freeUsed + if (p.kind == Point.FREE && t != null) 1 else 0
                if (used > ctx.kMax) continue
                choice[i] = c
                if (t != null) push(p, c)
                rec(i + 1, used, if (c == 0) others else others + 1, if (c == 0) at else key(i, c))
                if (t != null) depth--
                if (!going) return
            }
            choice[i] = 0
        }
        rec(0, 0, 0, NOTHING_ELSE)
    }

    private fun key(point: Int, c: Int): Int = if (c == 0) NOTHING_ELSE else point * MAX_OPTIONS + c

    /** The outcome of one plan on its own. */
    fun simulate(choices: IntArray): Any {
        depth = 0
        choices.copyInto(choice)
        for (p in points) if (p.options[choice[p.index]] != null) push(p, choice[p.index])
        return leaf().also { depth = 0; choice.fill(0) }
    }

    /** Why the plan with only [c] at [point] is infeasible, as the enumeration found it; null when it is feasible. */
    fun failure(point: Int, c: Int): Dead? =
        witness[key(point, c)] ?: simulate(IntArray(points.size).also { it[point] = c }) as? Dead

    /** The plan of the current levels: an [Eval], or [Dead]. */
    private fun leaf(): Any {
        if (depth == 0) return Eval(this, choice.copyOf(), score(root, null), root, null)
        val l = levels[depth - 1]
        val before = state(depth - 2, l.adds)
        if (before !is State) return before
        // The key of a last standalone session tells that no other follows, so it names one plan and needs no memo.
        val step = step(before, l, 0L, memo = l.adds == 0L)
        if (step !is Step) return step
        return Eval(this, choice.copyOf(), score(before, step), before, step)
    }

    /** The state after the session of level [i] when the sessions after it add up to [later]. */
    private fun state(i: Int, later: Long): Outcome {
        if (i < 0) return root
        val l = levels[i]
        (l.states.get(later, 0L) as Outcome?)?.let { return it }
        val before = state(i - 1, later + l.adds)
        val out = if (before is State) step(before, l, later, memo = true).let { if (it is Step) after(it, l) else it } else before
        l.states.put(later, 0L, out)
        return out
    }

    // ---- One session ----

    /**
     * The session of [l] after [s]. D77: the candidate starts in time order; a later start is tried only while the earlier
     * ones break a hard rule or leave a member group below R_FULL, and it is taken only when its session gain beats the
     * best so far by more than the tie band.
     */
    private fun step(s: State, l: Level, later: Long, memo: Boolean): Outcome {
        val p = l.point
        val opp = atLeastOne(l.adds + l.sameStart + later)
        val mine = members[l.type.ordinal]
        var pick: Allocated? = null
        var pickGain = Double.NaN
        var why: String? = null
        for (c in p.starts.indices) {
            if (pick != null && !recovering(pick.ready, mine)) break
            val ready = ready(s, timeOf[p.index][c])
            val a = if (memo) {
                val k = (s.prefix.seq.toLong() shl 16) or c.toLong()
                l.allocations.get(opp, k) as Allocated? ?: allocate(s, l, c, opp, ready, dose = true).also { l.allocations.put(opp, k, it) }
            } else allocate(s, l, c, opp, ready, dose = penalties.isNotEmpty())
            val broken = when {
                excluded[p.index][c] -> "REST_BEFORE"
                a.reason != null -> a.reason
                a.heavy && tooClose(s.heavy, ready.at.ms) -> "HEAVY_LOWER_GAP"
                else -> null
            }
            if (broken != null) { if (why == null) why = broken; continue }
            if (pick == null) { pick = a; continue }
            if (pickGain.isNaN()) pickGain = gain(pick, s)
            val g = gain(a, s)
            if (g > pickGain + tieBand + 1e-9) { pick = a; pickGain = g }
        }
        if (pick == null) return Dead(why!!, p.index)
        // H1 pairwise: general sessions with a gap-rule tag keep `minGapDays` apart (the date does not depend on the start).
        if (pick.gapTag) {
            val gap = input.gapRule!!.days
            for (d in s.tagged) if (kotlin.math.abs(epochDay[p.index] - d) <= gap) return Dead("GAP_DAY", p.index)
        }
        return Step(p, l.choice, pick.start, pick, pick.ready, s)
    }

    /** Family counts with every count at least 1 (`opp_g` of 8.6). */
    private fun atLeastOne(counts: Long): Long {
        var x = counts
        for (f in FAMILY_ORDER.indices) if ((x ushr (LANE * f)) and LANE_MASK == 0L) x += 1L shl (LANE * f)
        return x
    }

    /** A member group of the session is below R_FULL at this start, so a later start may do better. */
    private fun recovering(ready: Ready, groups: IntArray): Boolean {
        for (i in groups) if (ready.out.r[i] < rFull - 1e-9) return true
        return false
    }

    /** H6: heavy-lower sessions at least HEAVY_LOWER_MIN_H apart. */
    private fun tooClose(heavy: LongArray, start: Long): Boolean {
        for (t in heavy) if (kotlin.math.abs((start - t) / Week.MS_PER_HOUR) < heavyH - 1e-9) return true
        return false
    }

    /** The session's utility gain minus its run penalty. */
    private fun gain(a: Allocated, s: State): Double {
        var gain = -a.runPenalty
        for (i in 0 until n) if (a.vhyp[i] != 0.0 && gts[i] != null) gain += curves.weight(i) * (curves.of(i, s.v[i] + a.vhyp[i]) - curves.of(i, s.v[i]))
        return gain
    }

    private fun ready(s: State, time: Int): Ready = s.prefix.ready[time] ?: run {
        work.readiness++
        Ready(times[time], s, readiness.evaluate(times[time], s.doses, s.count, withTissues = false)).also { s.prefix.ready[time] = it }
    }

    private val opps = IntArray(n)

    private fun allocate(s: State, l: Level, c: Int, opp: Long, ready: Ready, dose: Boolean): Allocated {
        work.allocations++
        val p = l.point
        val (start, budget) = p.starts[c]
        val at = l.choice * p.starts.size + c
        val shape = shapes[p.index][at] ?: ctx.limits(p, l.type, start, budget).let { model.Shape(l.type, it.available, it.forbiddenGroups, it.forbiddenTags, it.addOn, emptySet()) }
            .also { shapes[p.index][at] = it }
        for (i in 0 until n) opps[i] = ((opp ushr (LANE * familyOf[i])) and LANE_MASK).toInt()
        if (!model.run(shape, s.v, opps, ready.out.r, budget)) {
            return Allocated(p, l.type, c, opp, s, ready, model.reason, NONE, heavy = false, gapTag = false, runPenalty = 0.0, skipped = null, dose = null)
        }
        var lowerFs = 0.0
        for (i in lower) if (model.credit[i] > 0.0) lowerFs += model.credit[i]
        var penalty = 0.0
        if (input.runs.isNotEmpty()) {
            var legFs = 0.0
            for (i in legs) legFs += model.direct[i]
            penalty = Runs.penalty(start, start.plusMillis((TimeModel.minutes(model.estS) * 60_000.0).toLong()), legFs, input.runs, input.runningPriority, params).value
        }
        val gap = input.gapRule?.let { g -> input.tagRules.any { it.tag in g.appliesToTags && model.reached(it) } } ?: false
        return Allocated(
            p, l.type, c, opp, s, ready, null, model.vhyp.copyOf(), lowerFs >= heavyFs - 1e-9, gap, penalty,
            if (skipGroups.isEmpty()) null else DoubleArray(skipGroups.size) { maxOf(0.0, model.credit[skipGroups[it]]) },
            if (dose) PlanDose(doseId(p, l.choice), start.plusMillis(model.doseMs()), model.fat(shape), model.tissue(shape), model.sys()) else null,
        )
    }

    private fun doseId(p: Point, c: Int): String = "plan:${p.index}:$c"

    /** The state after [x], the session of level [l]. */
    private fun after(x: Step, l: Level): State {
        val s = x.before
        val a = x.alloc
        val v = s.v.copyOf()
        val u = s.u.copyOf()
        val trained = s.trained.copyOf()
        for (i in 0 until n) {
            if (a.vhyp[i] != 0.0) {
                v[i] += a.vhyp[i]
                u[i] = curves.weight(i) * curves.of(i, v[i])
            }
            if (a.vhyp[i] >= trainedMin) trained[i]++
        }
        val prefix = l.prefixes.firstOrNull { it.parent === s.prefix && it.last!!.sameAs(a) } ?: Prefix(s.prefix, a, ++prefixes, times.size).also { l.prefixes += it }
        return State(
            x, s.count + 1, v, u, trained, if (a.heavy) s.heavy + x.ready.at.ms else s.heavy, if (a.gapTag) s.tagged + epochDay[x.point.index] else s.tagged,
            s.doses + a.dose, s.runPenalty + a.runPenalty, s.lowG + lowG(x), spill(s, a), s.free + free(x), s.addOns + addOn(x), s.gymDays or gymDay(x), prefix,
        )
    }

    private fun lowG(x: Step): Int = if (x.point.standalone && x.ready.out.g < gLow) 1 else 0
    private fun free(x: Step): Int = if (x.point.kind == Point.FREE) 1 else 0
    private fun addOn(x: Step): Int = if (x.point.standalone) 0 else 1
    private fun gymDay(x: Step): Int = if (x.point.standalone) dayBits[x.point.index] else 0

    private fun spill(s: State, a: Allocated): Double {
        var spill = s.spill
        a.skipped?.forEach { spill += it }
        return spill
    }

    // ---- The objective (8.6) ----

    /** J of the plan [s] plus its last session [x]; [terms] receives the terms when they are asked for. */
    private fun score(s: State, x: Step?, terms: TreeMap<String, Double>? = null): Double {
        val add = x?.alloc?.vhyp ?: NONE
        var util = 0.0
        var freq = 0.0
        for (i in 0 until n) {
            val gt = gts[i] ?: continue
            util += if (add[i] == 0.0) s.u[i] else curves.weight(i) * curves.of(i, s.v[i] + add[i])
            if (gt.status == "improve" && s.trained[i] + (if (x != null && add[i] >= trainedMin) 1 else 0) >= gt.freqTarget) freq += gt.w
        }
        freq *= freqBonus
        val protect = if (penalties.isEmpty() || x == null) 0.0 else protection(s, x) * protectW
        // Consecutive gym days and the week without a rest day.
        val days = if (x == null) s.gymDays else s.gymDays or gymDay(x)
        var run = 0
        var maxRun = 0
        for (d in 0..6) { run = if (days and (1 shl d) != 0) run + 1 else 0; maxRun = maxOf(maxRun, run) }
        val consec = consecW * maxOf(0, maxRun - consecFree)
        val sessionCost = sessionCostW * (s.free + if (x == null) 0 else free(x))
        val addOnCost = addOnCostW * (s.addOns + if (x == null) 0 else addOn(x))
        val noRest = if (days == ALL_DAYS) noRestW else 0.0
        val skip = skipW * (if (x == null) s.spill else spill(s, x.alloc)) / 4.0
        val low = lowGW * (s.lowG + if (x == null) 0 else lowG(x))
        val runPen = if (x == null) s.runPenalty else s.runPenalty + x.alloc.runPenalty
        val stability = stabilityW * (if (input.previous.isEmpty()) 0 else stableDays(s, x))
        val j = util + freq - protect - runPen - consec - sessionCost - addOnCost - noRest - skip - low + stability
        if (terms != null) {
            terms["addons"] = -addOnCost; terms["consecutive"] = -consec; terms["freq"] = freq; terms["low_g"] = -low; terms["no_rest"] = -noRest
            terms["protect"] = -protect; terms["runs"] = -runPen; terms["sessions"] = -sessionCost; terms["skip"] = -skip; terms["stability"] = stability
            terms["utility"] = util
            terms.replaceAll { _, t -> Grid.ratio(t) }
        }
        return WeeklyPlanner.round6(j)
    }

    /** Protection: the marginal deficit the plan's sessions inside a penalty window cause at its reference time. */
    private fun protection(s: State, x: Step): Double {
        var protect = 0.0
        val steps = s.steps() + x
        val all = arrayOfNulls<PlanDose>(steps.size)
        val outside = arrayOfNulls<PlanDose>(steps.size)
        for (p in penalties) {
            var kept = 0
            for ((i, y) in steps.withIndex()) {
                all[i] = y.alloc.dose
                val t = y.ready.at.t
                if (t.isBefore(p.w.from) || !t.isBefore(p.w.to)) outside[kept++] = y.alloc.dose
            }
            if (kept == steps.size) continue
            work.readiness += 2
            val with = readiness.evaluate(p.at, all, steps.size, withTissues = true)
            val without = readiness.evaluate(p.at, outside, kept, withTissues = true)
            val rMin = p.w.rMin ?: 0.0
            for (i in p.groups) protect += maxOf(0.0, rMin - with.r[i]) - maxOf(0.0, rMin - without.r[i])
            for ((k, min) in p.w.tissueRMin.toSortedMap()) protect += maxOf(0.0, min - tissue(with, k)) - maxOf(0.0, min - tissue(without, k))
        }
        return protect
    }

    /** `tissueR` of 4.3, with the composite `elbow`; 1 for an unknown channel. */
    private fun tissue(r: PlanReadiness, k: String): Double {
        if (k == "elbow") return minOf(tissue(r, "elbow_medial"), tissue(r, "elbow_lateral"))
        val i = Groups.TISSUES.indexOf(k)
        return if (i < 0) 1.0 else r.tissueR!![i]
    }

    /** The days from today whose recommended item is the previous plan's (the stability term). */
    private fun stableDays(s: State, x: Step?): Int {
        val steps = if (x == null) s.steps() else s.steps() + x
        var stable = 0
        for (d in ctx.dates) {
            if (d.isBefore(ctx.today)) continue
            val before = input.previous[d] ?: continue
            val general = steps.lastOrNull { it.point.kind == Point.FREE && it.point.date == d }
            val y = general ?: steps.firstOrNull { !it.point.standalone && it.point.date == d }
            val now = if (y == null) "none" else (if (general != null) "general:" else "addon:") + y.alloc.type.code
            if (now == before) stable++
        }
        return stable
    }

    // ---- The plans that are kept ----

    fun terms(s: State, x: Step?): Map<String, Double> = TreeMap<String, Double>().also { score(s, x, it) }

    fun vMap(v: DoubleArray): Map<String, Double> = Groups.CANONICAL.indices.associateTo(TreeMap()) { Groups.CANONICAL[it] to v[it] }

    /** The allocator's full answer for [a], from the inputs the search used. */
    fun allocation(a: Allocated): Allocation = a.full ?: run {
        val (start, budget) = a.point.starts[a.start]
        val opp = Groups.CANONICAL.indices.associateTo(TreeMap()) { Groups.CANONICAL[it] to ((a.opp ushr (LANE * familyOf[it])) and LANE_MASK).toInt() }
        ctx.allocate(a.point, a.type, vMap(a.before.v), opp, vMap(a.ready.out.r), start, budget).also { a.full = it }
    }

    fun dose(x: Step): Dose = allocation(x.alloc).dose!!.copy(id = doseId(x.point, x.choice))

    fun readinessOut(r: Ready): ReadinessOut = Readiness.evaluate(ctx.baseDoses + r.of.steps().map { dose(it) }, r.at.t, null, null, params)

    /** A small open-addressing map from two numbers; it is cleared thousands of times per run, so it keeps its arrays. */
    private class Memo {
        private var a = LongArray(16)
        private var b = LongArray(16)
        private var values = arrayOfNulls<Any>(16)
        private var size = 0

        private fun slot(x: Long, y: Long): Int {
            val h = (x * 31 + y) * -0x61c8864680b583ebL
            var i = (h ushr 32).toInt() and (values.size - 1)
            while (values[i] != null && (a[i] != x || b[i] != y)) i = (i + 1) and (values.size - 1)
            return i
        }

        fun get(x: Long, y: Long): Any? = if (size == 0) null else values[slot(x, y)]

        fun put(x: Long, y: Long, v: Any) {
            if (size * 2 >= values.size) grow()
            val i = slot(x, y)
            if (values[i] == null) size++
            a[i] = x
            b[i] = y
            values[i] = v
        }

        private fun grow() {
            val (oa, ob, ov) = Triple(a, b, values)
            a = LongArray(ov.size * 2)
            b = LongArray(ov.size * 2)
            values = arrayOfNulls(ov.size * 2)
            for (i in ov.indices) ov[i]?.let { val s = slot(oa[i], ob[i]); a[s] = oa[i]; b[s] = ob[i]; values[s] = it }
        }

        fun clear() {
            if (size > 0) values.fill(null)
            size = 0
        }
    }

    private companion object {
        val FAMILY_ORDER = listOf("PUSH", "PULL", "LEGS", "CORE")
        const val LANE = 16
        const val LANE_MASK = 0xFFFFL
        const val ALL_DAYS = 0x7F
        const val MAX_OPTIONS = 1024
        /** [witness]'s key of the plan with every point at its first option. */
        const val NOTHING_ELSE = -1
        val NONE = DoubleArray(Groups.CANONICAL.size)
    }
}
