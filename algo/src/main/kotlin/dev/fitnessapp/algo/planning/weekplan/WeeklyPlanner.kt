package dev.fitnessapp.algo.planning.weekplan

import dev.fitnessapp.algo.accounting.readiness.Dose
import dev.fitnessapp.algo.accounting.readiness.Readiness
import dev.fitnessapp.algo.accounting.readiness.ReadinessOut
import dev.fitnessapp.algo.challenge.plan.Interval
import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.core.det.Canon
import dev.fitnessapp.algo.core.det.Grid
import dev.fitnessapp.algo.core.det.GridKind
import dev.fitnessapp.algo.core.det.Sha256Hex
import dev.fitnessapp.algo.core.params.DeclaresParams
import dev.fitnessapp.algo.core.params.ParamSpec
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.core.registry.ModuleRef
import dev.fitnessapp.algo.core.registry.ModuleRegistry
import dev.fitnessapp.algo.planning.allocator.AddOnSlot
import dev.fitnessapp.algo.planning.allocator.AllocInput
import dev.fitnessapp.algo.planning.allocator.Allocation
import dev.fitnessapp.algo.planning.allocator.Allocator
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.targets.runs.RunRestDay
import dev.fitnessapp.algo.targets.runs.Runs
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.TreeMap

/** A point where the planner chooses (8.6): a free day, a user-planned gym event, or an add-on slot. */
internal class Point(
    val index: Int,
    val kind: String,
    val date: LocalDate,
    val start: Instant,
    val budgetMin: Double,
    /** null = no session (free days and add-ons); a type for the rest. */
    val options: List<SessionType?>,
    val fixed: FixedItem? = null,
    val addOn: AddOnSpec? = null,
    /** A free day's candidate (start, budget) pairs, every `START_STEP_MIN` (D77); the first is [start] and [budgetMin]. */
    val starts: List<Pair<Instant, Double>> = listOf(start to budgetMin),
) {
    val standalone: Boolean get() = kind != ADDON

    companion object {
        const val FREE = "free"
        const val PLANNED = "planned"
        const val ADDON = "addon"
    }
}

/** One simulated general session or add-on of a plan; the maps are built when they are read. */
internal class SimSession(private val search: PlanSearch, private val step: Step) {
    val point: Point get() = step.point

    /** The start and budget the session got among its point's candidates (D77). */
    val start: Instant get() = step.point.starts[step.start].first
    val budgetMin: Double get() = step.point.starts[step.start].second
    val type: SessionType get() = step.alloc.type
    val alloc: Allocation get() = search.allocation(step.alloc)
    val readiness: ReadinessOut by lazy(LazyThreadSafetyMode.NONE) { search.readinessOut(step.ready) }

    /** The Vhyp accounted before this session (done, committed and the plan's earlier sessions). */
    val vBefore: Map<String, Double> by lazy(LazyThreadSafetyMode.NONE) { search.vMap(step.before.v) }
    val runPenalty: Double get() = step.alloc.runPenalty
}

/**
 * One evaluated plan: the choice per point and J. Its sessions and terms are built when they are read: a run evaluates
 * more than a hundred thousand plans and looks at a few dozen.
 */
internal class Eval(private val search: PlanSearch, val choice: IntArray, val j: Double, private val before: State, private val last: Step?) {
    private val steps: List<Step> by lazy(LazyThreadSafetyMode.NONE) { before.steps() + listOfNotNull(last) }
    val sessions: List<SimSession> by lazy(LazyThreadSafetyMode.NONE) { steps.map { SimSession(search, it) } }
    val terms: Map<String, Double> by lazy(LazyThreadSafetyMode.NONE) { search.terms(before, last) }
    val doses: List<Dose> by lazy(LazyThreadSafetyMode.NONE) { steps.map { search.dose(it) } }
    val vEnd: Map<String, Double> by lazy(LazyThreadSafetyMode.NONE) {
        search.vMap(if (last == null) before.v else DoubleArray(before.v.size) { before.v[it] + last.alloc.vhyp[it] })
    }
}

/** What a session at one point may train (8.6): the group availability, the forbidden groups and tags, and the add-on slot. */
internal class Limits(val available: Map<String, Boolean>, val forbiddenGroups: Set<String>, val forbiddenTags: Set<String>, val addOn: AddOnSlot?)

/** The day model of 8.4 for one date. */
internal class DayModel(
    val date: LocalDate,
    val status: String,
    val start: Instant? = null,
    val budgetMin: Double? = null,
    val reason: ReasonCode? = null,
    /** Every candidate (start, budget) of a free day (D77), [start] first. */
    val starts: List<Pair<Instant, Double>> = listOfNotNull(start?.let { s -> budgetMin?.let { s to it } }),
)

/**
 * `weekplan@1.0.0` WeeklyPlanner.v1 (ALGORITHMS_PLANNING 8): the recommended schedule of an ISO week. The day model
 * (8.4) finds the free days and their slots; every plan of up to `kMax` general sessions on free days, with a type for
 * each and a family (or none) for each add-on slot, is simulated in time order with the allocator (7) and readiness (4),
 * checked against H1-H8 (8.5) and scored by the objective of 8.6; the C52 tie band and key pick the plan. Exhaustive,
 * so the choice is optimal for the model and explainable; [PlanSearch] does the work plans share only once.
 */
object WeeklyPlanner : DeclaresParams {
    val ref: ModuleRef = ModuleRegistry.ref("weekplan")

    override val paramSpecs: List<ParamSpec> = listOf(
        ParamSpec.number("weekplan.addon_cost", "J per add-on", 0.0, 1.0),
        ParamSpec.integer("weekplan.busy_buffer_min", "min", 0.0, 60.0),
        ParamSpec.integer("weekplan.consec_free", "days", 2.0, 5.0),
        ParamSpec.number("weekplan.consec_w", "J per day", 0.0, 2.0),
        ParamSpec.number("weekplan.freq_bonus", "J per group", 0.0, 0.5),
        ParamSpec.number("weekplan.g_low", "G", 0.4, 0.7),
        ParamSpec.number("weekplan.heavy_lower_fs", "FS", 2.0, 8.0),
        ParamSpec.integer("weekplan.heavy_lower_min_h", "h", 24.0, 72.0),
        ParamSpec.integer("weekplan.k_cap", "sessions", 1.0, 7.0),
        ParamSpec.number("weekplan.lowg_w", "J per session", 0.0, 2.0),
        ParamSpec.integer("weekplan.max_evals", "plans", 100000.0, 10000000.0),
        ParamSpec.integer("weekplan.min_slot_min", "min", 30.0, 60.0),
        ParamSpec.number("weekplan.no_rest_w", "J", 0.0, 1.0),
        ParamSpec.number("weekplan.protect_w", "J per R deficit", 1.0, 20.0),
        ParamSpec.number("weekplan.session_cost", "J per session", 0.0, 1.0),
        ParamSpec.number("weekplan.skip_w", "J per spilled FS/4", 0.0, 1.0),
        ParamSpec.number("weekplan.stability_w", "J per day", 0.0, 0.2),
        ParamSpec.integer("weekplan.start_step_min", "min", 30.0, 240.0),
        ParamSpec.number("weekplan.tie_band", "J", 0.0, 0.2),
    )

    /** The add-on order of the tie key (C52): none < LEGS < PUSH < CORE, then the combined families. */
    internal fun addOnRank(t: SessionType?): Int = when (t) {
        null -> 0
        SessionType.LEGS -> 1
        SessionType.PUSH -> 2
        SessionType.CORE -> 3
        else -> 4 + t.ordinal
    }

    fun plan(input: WeekPlanInput, params: ParamView): WeekPlan = plan(context(input, params))

    /**
     * The planning run of [input] with as many planned gym events trained as possible (D167): all of them when any plan
     * allows it. Otherwise the fewest are left without a session, and among equally many the earliest ones keep theirs.
     * It always finds one: the plan without any session is feasible.
     */
    internal fun context(input: WeekPlanInput, params: ParamView): Context {
        val all = Context(input, params)
        val events = all.points.filter { it.kind == Point.PLANNED && null !in it.options }.map { it.fixed!!.key }
        if (events.isEmpty() || all.firstFeasible() != null) return all
        // The earliest event is the highest bit, so within one size the sets come in the order that keeps the earliest events.
        val sets = (1 until (1 shl events.size)).sortedWith(compareBy({ Integer.bitCount(it) }, { it }))
        for (set in sets) {
            val out = events.filterIndexed { i, _ -> set and (1 shl (events.size - 1 - i)) != 0 }
            val ctx = Context(input, params, out.associateWith { ReasonCode("NOTHING_TO_TRAIN") })
            val plan = ctx.firstFeasible() ?: continue
            return Context(input, params, out.associateWith { key -> whyNot(input, params, out - key, key, plan) })
        }
        error("weekplan: no feasible plan (the empty plan is always feasible)")
    }

    /**
     * Why the event [key] has no session when only [others] are left out beside it: the code its type fails with in [plan],
     * for an event without a type the code most types fail with (ties by TYPE_ORDER).
     */
    private fun whyNot(input: WeekPlanInput, params: ParamView, others: List<String>, key: String, plan: IntArray): ReasonCode {
        val ctx = Context(input, params, others.associateWith { ReasonCode("NOTHING_TO_TRAIN") })
        val p = ctx.points.first { it.kind == Point.PLANNED && it.fixed!!.key == key }
        val codes = p.options.indices.mapNotNull { c ->
            ctx.simulate(plan.copyOf().also { it[p.index] = c })
            ctx.failure?.first
        }
        val code = codes.groupingBy { it }.eachCount().entries.maxByOrNull { it.value }?.key ?: "NOTHING_TO_TRAIN"
        val window = ctx.hardWindows(p.start, p.budgetMin).filter { it.scope == "all_gym" }.minWithOrNull(compareBy({ it.to }, { it.id }))
        return if (code != "REST_BEFORE" || window == null) ReasonCode(code) else ReasonCode(code, sortedMapOf("slot" to window.slot, "when" to window.to.toString()))
    }

    internal fun plan(ctx: Context): WeekPlan {
        val tieBand = ctx.params.double("weekplan.tie_band")
        val kept = TieBand(tieBand)
        val top = TopPlans()
        var evaluated = 0
        ctx.enumerate { e ->
            evaluated++
            kept.add(e)
            top.add(e)
        }
        val star = kept.star ?: error("weekplan: no feasible plan (the empty plan is always feasible)")
        val band = kept.plans.sortedWith(ctx.tieKey)
        val chosen = band.first()
        val order = compareByDescending<Eval> { round6(it.j) }.then(ctx.tieKey)
        val best = top.plans.sortedWith(order).take(TOP_KEEP)
        val keyUsed = if (band.size < 2) "only" else ctx.tieKeyUsed(band[0], band[1])
        return ctx.output(chosen, Band(Grid.ratio(star.j), tieBand, band.size, keyUsed), best.let { l -> if (chosen in l) l else l + chosen }, evaluated)
    }

    /** The best plan so far (the first of equal J) and the plans within the tie band below it, in the order they came (C52). */
    internal class TieBand(private val width: Double) {
        var star: Eval? = null
            private set

        /** The J (on the 1e-6 grid) a plan needs now to be kept. */
        private var floor = Double.NEGATIVE_INFINITY
        val plans = ArrayList<Eval>()

        fun add(e: Eval) {
            val j = round6(e.j)
            val best = star
            if (best == null || j > round6(best.j)) {
                star = e
                floor = j - width - 1e-9
                plans.removeAll { round6(it.j) < floor }
            }
            if (j >= floor) plans += e
        }
    }

    /** The plans that can still be among the best [TOP_KEEP] (8.11): those whose J is at least the [TOP_KEEP]th highest so far. */
    private class TopPlans {
        private val best = DoubleArray(TOP_KEEP) { Double.NEGATIVE_INFINITY }
        val plans = ArrayList<Eval>()

        fun add(e: Eval) {
            val j = round6(e.j)
            if (j < best[TOP_KEEP - 1]) return
            plans += e
            var i = TOP_KEEP - 1
            while (i > 0 && best[i - 1] < j) { best[i] = best[i - 1]; i-- }
            best[i] = maxOf(best[i], j)
            if (plans.size > TOP_KEEP * 4) plans.removeAll { round6(it.j) < best[TOP_KEEP - 1] }
        }
    }

    /** The day keys of a plan (8.6 stability term): the recommended type, the add-on family, or none, per date. */
    fun dayKeys(plan: WeekPlan): Map<LocalDate, String> {
        val out = TreeMap<LocalDate, String>()
        plan.days.forEach { d ->
            val g = d.items.firstOrNull { it.kind == KIND_RECOMMENDED }
            val a = d.items.firstOrNull { it.kind == KIND_ADDON }
            out[d.date] = when {
                g != null -> "general:${g.type}"
                a != null -> "addon:${a.type}"
                else -> "none"
            }
        }
        return out
    }

    internal fun round6(x: Double): Double = kotlin.math.round(x * 1e6) / 1e6

    const val KIND_RECOMMENDED = "recommended_general"
    const val KIND_ADDON = "addon"
    private const val TOP_KEEP = 20

    /**
     * One planning run: the day model, the decision points and the memoised simulation. [leftOut] are the planned gym
     * events that get no session, by key, with the reason (D167).
     */
    internal class Context(val input: WeekPlanInput, val params: ParamView, val leftOut: Map<String, ReasonCode> = emptyMap()) {
        val zone = input.zone
        val today: LocalDate = Week.localDate(input.now, zone)
        val dates: List<LocalDate> = (0L..6L).map { input.monday.plusDays(it) }
        private val changeover = input.changeoverMin
        private val runDoses = input.runs.map { Runs.dose(it, params) }
        val baseDoses: List<Dose> = (input.doses + runDoses).sortedWith(compareBy({ it.t }, { it.id }))
        val gapDays: Map<LocalDate, List<String>> = TreeMap<LocalDate, List<String>>().also { m ->
            input.blocked.filter { it.scope == "tags" }.forEach { b -> m[b.date] = (m[b.date].orEmpty() + b.tags).distinct().sorted() }
        }
        private val restDays = input.blocked.filter { it.scope == "all_gym" }.associateBy { it.date }
        private val challengeDates: Set<LocalDate> =
            input.fixed.filter { it.kind == FixedItem.KIND_CHALLENGE || it.kind == FixedItem.KIND_TEST || (it.kind == FixedItem.KIND_DONE && it.slot != null) }.map { it.date }.toSet()

        val days: List<DayModel> = dates.map { dayModel(it) }
        val points: List<Point>
        val kMax: Int
        val kMaxReduced: Boolean
        private val freeCount: Int

        init {
            val pts = ArrayList<Point>()
            for (d in days.filter { it.status == "free" }) pts += Point(0, Point.FREE, d.date, d.start!!, d.budgetMin!!, listOf<SessionType?>(null) + SessionType.entries, starts = d.starts)
            for (f in input.fixed.filter { it.kind == FixedItem.KIND_PLANNED_GYM && !it.date.isBefore(today) && it.end.isAfter(input.now) }) {
                val start = if (input.todayOverride?.date == f.date) input.todayOverride.start else maxOf(f.start, input.now)
                val budget = if (input.todayOverride?.date == f.date) input.todayOverride.budgetMin
                else f.budgetMin ?: (Duration.between(f.start, f.end).toMinutes() - changeover)
                // `today` asks for the best week without a session today too (9.4), so its planned event may be left out.
                val types: List<SessionType?> = f.plannedType?.let { listOf(it) } ?: SessionType.entries
                val options = when {
                    input.todayOverride?.date == f.date -> listOf<SessionType?>(null) + types
                    f.key in leftOut -> listOf<SessionType?>(null)
                    else -> types
                }
                pts += Point(0, Point.PLANNED, f.date, start, budget, options, fixed = f)
            }
            for (f in input.fixed.filter { it.addOn != null && it.addOn.start.isAfter(input.now) }) {
                val a = f.addOn!!
                pts += Point(0, Point.ADDON, f.date, a.start, a.capacityMin, listOf<SessionType?>(null) + a.families.map { it.type }, fixed = f, addOn = a)
            }
            pts.sortWith(compareBy<Point>({ it.start }, { it.kind }, { it.fixed?.key ?: "" }))
            points = pts.mapIndexed { i, p -> Point(i, p.kind, p.date, p.start, p.budgetMin, p.options, p.fixed, p.addOn, p.starts) }
            freeCount = points.count { it.kind == Point.FREE }
            val used = visitDates().size
            var k = minOf(input.maxVisits - used, freeCount, params.int("weekplan.k_cap")).coerceAtLeast(0)
            var reduced = false
            val maxEvals = params.int("weekplan.max_evals").toDouble()
            while (k > 0 && count(k) > maxEvals) { k--; reduced = true }
            kMax = k
            kMaxReduced = reduced
        }

        /** The dates that already hold a gym visit: logged sessions, fixed challenge sessions and tests, planned gym events. */
        fun visitDates(): Set<LocalDate> = input.fixed.map { it.date }.toSortedSet()

        private fun count(k: Int): Double {
            var other = 1.0
            points.filter { it.kind != Point.FREE }.forEach { other *= it.options.size }
            var n = 0.0
            var types = 1.0
            for (i in 0..k) {
                n += choose(freeCount, i) * types
                types *= SessionType.entries.size
            }
            return n * other
        }

        private fun choose(n: Int, k: Int): Double {
            var r = 1.0
            for (i in 0 until k) r = r * (n - i) / (i + 1)
            return r
        }

        private fun dayModel(d: LocalDate): DayModel {
            if (d.isBefore(today)) return DayModel(d, "past", reason = ReasonCode("PAST_DAY"))
            if (input.fixed.any { it.date == d }) return DayModel(d, "fixed")
            restDays[d]?.let { b ->
                val slot = b.reason.substringAfterLast(' ')
                val next = input.fixed.filter { it.slot == slot && it.date.isAfter(d) }.minByOrNull { it.start }
                return DayModel(d, "blocked", reason = ReasonCode("REST_BEFORE", sortedMapOf("slot" to slot, "rule_id" to b.ruleId, "when" to (next?.start?.toString() ?: ""))))
            }
            val buffer = Duration.ofMinutes(params.int("weekplan.busy_buffer_min").toLong())
            var segs = input.windows[d].orEmpty().sortedBy { it.start }
            if (segs.isEmpty()) return DayModel(d, "no_slot", reason = ReasonCode("NO_SLOT", sortedMapOf("reason" to "outside_availability")))
            for (b in input.busy.sortedWith(compareBy({ it.start }, { it.end }))) segs = subtract(segs, Interval(b.start.minus(buffer), b.end.plus(buffer)))
            if (d == today) segs = subtract(segs, Interval(Instant.MIN, input.now))
            val need = params.int("weekplan.min_slot_min") + changeover
            val o = input.todayOverride?.takeIf { it.date == d }
            val seg = segs.firstOrNull { minutes(it) >= need - 1e-9 }
                ?: return if (o?.anyTime == true) DayModel(d, "free", o.start, o.budgetMin)
                else DayModel(d, "no_slot", reason = ReasonCode("NO_SLOT", sortedMapOf("reason" to if (d == today) "late" else "busy")))
            if (o != null) return DayModel(d, "free", o.start, o.budgetMin)
            // D77: a start every START_STEP_MIN in every free stretch that still fits a session; the earliest is the default.
            val step = Duration.ofMinutes(params.int("weekplan.start_step_min").toLong())
            val starts = ArrayList<Pair<Instant, Double>>()
            for (s in segs.filter { minutes(it) >= need - 1e-9 }) {
                var t = if (d == today) maxOf(s.start, ceil5(input.now)) else s.start
                while (minutes(Interval(t, s.end)) >= need - 1e-9) {
                    starts += t to minOf(input.defaultSessionMin, minutes(Interval(t, s.end)) - changeover)
                    t = t.plus(step)
                }
            }
            if (starts.isEmpty()) return DayModel(d, "no_slot", reason = ReasonCode("NO_SLOT", sortedMapOf("reason" to if (d == today) "late" else "busy")))
            return DayModel(d, "free", starts[0].first, starts[0].second, starts = starts)
        }

        private fun ceil5(t: Instant): Instant {
            val m = 5 * 60_000L
            val e = t.toEpochMilli()
            return Instant.ofEpochMilli(((e + m - 1) / m) * m)
        }

        private fun minutes(i: Interval): Double = Duration.between(i.start, i.end).toMillis() / 60_000.0

        private fun subtract(segs: List<Interval>, cut: Interval): List<Interval> = segs.flatMap { s ->
            if (!s.overlaps(cut)) listOf(s) else listOfNotNull(
                Interval(s.start, cut.start).takeIf { it.start.isBefore(it.end) },
                Interval(cut.end, s.end).takeIf { it.start.isBefore(it.end) },
            )
        }

        // ---- Enumeration (8.6) ----

        val search: PlanSearch by lazy(LazyThreadSafetyMode.NONE) { PlanSearch(this) }

        /** Visits every feasible plan, in lexicographic order of the choices per point. */
        fun enumerate(visit: (Eval) -> Unit) = search.enumerate(visit)

        /** The choices of the first feasible plan, or null when there is none; it leaves the memos of [search] alone. */
        fun firstFeasible(): IntArray? = PlanSearch(this).first()

        /** Simulates one plan in time order on its own; null when a hard constraint fails or an allocation is infeasible ([failure]). */
        fun simulate(choice: IntArray): Eval? {
            val out = search.simulate(choice)
            failure = (out as? Dead)?.let { it.code to it.point }
            return out as? Eval
        }

        /** Why the last [simulate] returned null: the reason code (0.6) and the point it failed at. */
        var failure: Pair<String, Int>? = null
            private set

        fun hardWindows(start: Instant, budgetMin: Double) = input.protectedWindows.filter {
            it.mode == "hard" && it.from.isBefore(start.plusMillis((budgetMin * 60_000.0).toLong())) && start.isBefore(it.to)
        }

        fun limits(p: Point, type: SessionType, start: Instant, budgetMin: Double): Limits {
            val hard = hardWindows(start, budgetMin).filter { it.scope != "all_gym" }
            val a = p.addOn
            val slot = a?.families?.first { it.type == type }?.slot
            return Limits(
                available = if (slot != null) Groups.CANONICAL.associateWith { it in slot.allowedGroups }
                else input.availability.of(p.date !in challengeDates, gapDays[p.date].orEmpty(), hard.map { it.id }.sorted()),
                forbiddenGroups = (input.ownedGroups + hard.flatMap { it.groups } + slot?.forbidGroups.orEmpty()).toSortedSet(),
                forbiddenTags = (gapDays[p.date].orEmpty() + hard.flatMap { it.sessionTags } + input.forbiddenSessionTags + a?.forbiddenSessionTags.orEmpty()).toSortedSet(),
                addOn = slot,
            )
        }

        fun allocate(p: Point, type: SessionType, vBefore: Map<String, Double>, opp: Map<String, Int>, readiness: Map<String, Double>, start: Instant, budgetMin: Double): Allocation {
            val l = limits(p, type, start, budgetMin)
            return Allocator.allocate(
                AllocInput(
                    type = type, start = start, budgetMin = budgetMin, vBefore = vBefore, opp = opp, readiness = readiness, targets = input.targets,
                    available = l.available, forbiddenGroups = l.forbiddenGroups, forbiddenSessionTags = l.forbiddenTags, tagRules = input.tagRules,
                    addOn = l.addOn, qBase = input.qBase, doseId = "plan:${p.index}",
                ),
                params,
            )
        }

        // ---- Tie key (C52) ----

        private fun firstStart(e: Eval): Instant? = e.sessions.firstOrNull { it.point.kind == Point.FREE }?.start
        private fun general(e: Eval) = e.sessions.filter { it.point.standalone }
        private fun addOnTuple(e: Eval): List<Int> = points.filter { it.kind == Point.ADDON }.map { addOnRank(it.options[e.choice[it.index]]) }

        val tieKey: Comparator<Eval> = Comparator { a, b -> tieCompare(a, b).first }

        fun tieKeyUsed(a: Eval, b: Eval): String = tieCompare(a, b).second

        private fun tieCompare(a: Eval, b: Eval): Pair<Int, String> {
            val fa = firstStart(a)
            val fb = firstStart(b)
            val c1 = when {
                fa == null && fb == null -> 0
                fa == null -> 1
                fb == null -> -1
                else -> fa.compareTo(fb)
            }
            if (c1 != 0) return c1 to "earlier_session"
            val c2 = a.sessions.count { it.point.kind == Point.FREE }.compareTo(b.sessions.count { it.point.kind == Point.FREE })
            if (c2 != 0) return c2 to "fewer_sessions"
            val c3 = round6(b.j).compareTo(round6(a.j))
            if (c3 != 0) return c3 to "higher_j"
            val c4 = lex(general(a).map { it.point.date.toEpochDay().toInt() }, general(b).map { it.point.date.toEpochDay().toInt() })
            if (c4 != 0) return c4 to "dates"
            val c5 = lex(general(a).map { it.type.ordinal }, general(b).map { it.type.ordinal })
            if (c5 != 0) return c5 to "type_order"
            return lex(addOnTuple(a), addOnTuple(b)) to "addon"
        }

        private fun lex(a: List<Int>, b: List<Int>): Int {
            for (i in 0 until minOf(a.size, b.size)) if (a[i] != b[i]) return a[i].compareTo(b[i])
            return a.size.compareTo(b.size)
        }

        // ---- Output (8.3, 8.7) ----

        fun output(chosen: Eval, band: Band, top: List<Eval>, evaluated: Int): WeekPlan {
            val byDate = chosen.sessions.groupBy { it.point.date }
            val visitDates = (visitDates() + chosen.sessions.filter { it.point.standalone }.map { it.point.date }).toSortedSet()
            val doneDates = input.fixed.filter { it.kind == FixedItem.KIND_DONE || it.kind == FixedItem.KIND_DONE_GENERAL }.map { it.date }.toSortedSet()
            val fixedDates = input.fixed.filter { it.kind != FixedItem.KIND_DONE && it.kind != FixedItem.KIND_DONE_GENERAL }.map { it.date }.filter { it !in doneDates }.toSortedSet()
            val recommended = chosen.sessions.count { it.point.kind == Point.FREE }
            val planDays = days.map { dm ->
                val items = ArrayList<PlanItem>()
                for (f in input.fixed.filter { it.date == dm.date }.sortedWith(compareBy({ it.start }, { it.key }))) {
                    val sim = byDate[dm.date]?.firstOrNull { it.point.fixed === f && it.point.kind == Point.PLANNED }
                    items += PlanItem(
                        f.key, f.kind, f.slot, sim?.type?.code ?: f.plannedType?.code, sim?.alloc?.label ?: f.label, f.start, f.end,
                        sim?.alloc?.estMinutes ?: Duration.between(f.start, f.end).toMinutes().toDouble(), sim?.alloc?.direct.orEmpty(),
                        sim?.alloc?.credit.orEmpty(), sim?.alloc?.rirOffset.orEmpty(),
                        writePolicy = when (f.kind) { FixedItem.KIND_CHALLENGE, FixedItem.KIND_TEST -> "auto"; else -> "never" }, source = "fixed",
                        vhyp = sim?.alloc?.vhyp.orEmpty(), reason = if (sim == null) leftOut[f.key] else null,
                    )
                    byDate[dm.date]?.firstOrNull { it.point.fixed === f && it.point.kind == Point.ADDON }?.let { s ->
                        items += item(s, KIND_ADDON, "in_parent_description", "${f.key}:addon")
                    }
                }
                byDate[dm.date]?.filter { it.point.kind == Point.FREE }?.forEach { s -> items += item(s, KIND_RECOMMENDED, "on_plan_it", "gen:${dm.date}") }
                val gym = items.isNotEmpty()
                val reason = if (gym) null else dm.reason ?: when {
                    visitDates.size >= input.maxVisits -> ReasonCode("MAX_VISITS", sortedMapOf("used" to visitDates.size.toString(), "max" to input.maxVisits.toString()))
                    recovering(dm, chosen) != null -> recovering(dm, chosen)
                    else -> ReasonCode("NOT_NEEDED")
                }
                val fams = if (dm.status == "free" && !gym) allowed(dm) else null
                PlanDay(
                    dm.date, dm.status, items, reason, fams?.first, fams?.second ?: false, dm.start, dm.budgetMin,
                )
            }
            val projected = TreeMap<String, Projected>()
            for (g in Groups.CANONICAL) {
                val gt = input.targets.groups[g] ?: continue
                val planned = chosen.sessions.sumOf { it.alloc.vhyp[g] ?: 0.0 }
                projected[g] = Projected(
                    Grid.ratio(input.done[g] ?: 0.0), Grid.ratio(input.committed[g] ?: 0.0), Grid.ratio(planned), Grid.ratio(chosen.vEnd[g] ?: 0.0),
                    gt.t, gt.targetEffective,
                )
            }
            val warnings = ArrayList<ReasonCode>()
            val runRest = input.blocked.filter { it.scope == "all_gym" }.map { RunRestDay(it.date, it.reason.substringAfterLast(' ')) }
            Runs.restDayWarnings(input.runs, runRest, zone).forEach { warnings += ReasonCode(it.code, sortedMapOf("run_id" to it.runId, "slot" to it.slot)) }
            val fixedVisits = visitDates().size
            if (fixedVisits > input.maxVisits) warnings += ReasonCode("MAX_VISITS", sortedMapOf("used" to fixedVisits.toString(), "max" to input.maxVisits.toString()))
            val plan = WeekPlan(
                isoWeek = input.isoWeek, planId = "", provisional = input.provisional, days = planDays,
                visits = Visits(doneDates.size, fixedDates.size, recommended, input.maxVisits), recommendedN = visitDates.size, projected = projected,
                j = Grid.ratio(chosen.j), terms = chosen.terms, band = band, warnings = warnings,
                top = top.map { PlanSummary(Grid.ratio(it.j), it.terms, describe(it)) }, evaluated = evaluated, kMax = kMax, kMaxReduced = kMaxReduced,
                planDoses = chosen.doses,
            )
            return plan.copy(planId = Sha256Hex.ofUtf8(canonical(plan)).take(16))
        }

        private fun item(s: SimSession, kind: String, policy: String, key: String): PlanItem {
            val end = s.start.plusMillis((s.alloc.estMinutes * 60_000.0).toLong())
            return PlanItem(
                key, kind, s.point.fixed?.slot, s.type.code, s.alloc.label, s.start, end, s.alloc.estMinutes, s.alloc.direct, s.alloc.credit,
                s.alloc.rirOffset, policy, "weekplan", s.alloc.vhyp,
            )
        }

        /** `RECOVERING` (8.7): every family's best group is below its readiness target at the day's start. */
        private fun recovering(dm: DayModel, chosen: Eval): ReasonCode? {
            val start = dm.start ?: return null
            val r = Readiness.evaluate(baseDoses + chosen.doses, start, null, null, params)
            val next = TreeMap<String, String>()
            for (f in listOf("LEGS", "PUSH", "PULL", "CORE")) {
                val groups = Groups.FAMILIES.getValue(f).filter { val gt = input.targets.groups[it]; gt != null && (gt.status == "improve" || gt.status == "maintain") }
                if (groups.isEmpty()) continue
                val target = { g: String -> params.double(if (input.targets.groups.getValue(g).status == "improve") "readiness.r_target_improve" else "readiness.r_target_maintain") }
                if (groups.any { (r.r[it] ?: 1.0) >= target(it) }) return null
                next[f.lowercase()] = groups.minOf { Readiness.nextReady(it, target(it), baseDoses + chosen.doses, start, null, params) }.toString()
            }
            return if (next.isEmpty()) null else ReasonCode("RECOVERING", next)
        }

        /** `allowedFamilies` of a free day (8.7): the families with an available, allowed group; light pull on a gap day (C50). */
        private fun allowed(dm: DayModel): Pair<List<String>, Boolean>? {
            val start = dm.start ?: return null
            val hard = hardWindows(start, dm.budgetMin ?: 0.0).filter { it.scope != "all_gym" }
            val gap = dm.date !in challengeDates
            val avail = input.availability.of(gap, gapDays[dm.date].orEmpty(), hard.map { it.id }.sorted())
            val forbidden = input.ownedGroups + hard.flatMap { it.groups }
            val fams = listOf("LEGS", "PUSH", "PULL", "CORE").filter { f ->
                Groups.FAMILIES.getValue(f).any { g ->
                    val st = input.targets.groups[g]?.status
                    avail[g] == true && g !in forbidden && (st == "improve" || st == "maintain")
                }
            }
            // C50: on a gap day pull is light pull only; it is a flag, not one of the allowed families ("legs / push / core; light pull").
            val light = "PULL" in fams && gapDays[dm.date] != null
            return if (fams.size == 4 && !light) null else (if (light) fams - "PULL" else fams) to light
        }

        private fun describe(e: Eval): String = points.joinToString(" ") { p ->
            val t = p.options[e.choice[p.index]]
            "${p.date}/${p.kind}=${t?.code ?: "-"}"
        }

        private fun canonical(p: WeekPlan): String = buildString {
            append(p.isoWeek).append('|').append(p.provisional).append('|').append(Canon.esNumber(p.j, GridKind.RATIO))
            p.days.forEach { d ->
                append('|').append(d.date).append(':').append(d.status).append(':').append(d.restReason?.code ?: "")
                d.items.forEach { i -> append(',').append(i.kind).append('/').append(i.type ?: i.slot ?: "").append('@').append(i.start) }
            }
        }
    }
}
