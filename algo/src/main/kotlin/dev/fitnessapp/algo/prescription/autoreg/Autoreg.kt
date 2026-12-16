package dev.fitnessapp.algo.prescription.autoreg

import dev.fitnessapp.algo.core.det.Det
import dev.fitnessapp.algo.core.det.Grid
import dev.fitnessapp.algo.core.params.DeclaresParams
import dev.fitnessapp.algo.core.params.ParamSpec
import dev.fitnessapp.algo.core.params.ParamType
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.core.registry.ModuleRef
import dev.fitnessapp.algo.core.registry.ModuleRegistry
import dev.fitnessapp.algo.estimation.fatigue.Fatigue
import dev.fitnessapp.algo.estimation.rcm.RepCurve
import dev.fitnessapp.algo.estimation.sse.PreparedSet
import dev.fitnessapp.algo.estimation.sse.Sse
import dev.fitnessapp.algo.prescription.rx.Rx
import dev.fitnessapp.algo.prescription.rx.RxEstimate
import dev.fitnessapp.algo.prescription.rx.RxFlags
import dev.fitnessapp.algo.prescription.rx.RxInput
import dev.fitnessapp.algo.prescription.rx.RxMode
import dev.fitnessapp.algo.prescription.rx.RxOutput
import dev.fitnessapp.algo.prescription.rx.RxSet
import dev.fitnessapp.algo.prescription.rx.SchemeKind

enum class SuggestionKind(val code: String) { LOAD("load"), REPS("reps"), STOP("stop") }

/**
 * What AUTO-1 reads after a logged working set of one exercise and side (B13). [rx] and [plan] are the prescription the
 * sets were logged against (its input and output; after a probe, the follow-up). [logged] are this exercise and side's
 * working sets so far, in order, as SSE-1 prepared them (B6.3: `q_true`, `F`, `n_fresh`). [deltaStart] is
 * `delta_today` when the exercise started; [cardsShown] the cards shown for it this session; [techniqueEvents] the
 * `technique_breakdown` and `torso_rotation` reasons logged in it; [ruleItem] a RULE challenge item (shadow only, B13.5).
 */
data class AutoregInput(
    val rx: RxInput,
    val plan: RxOutput,
    val logged: List<PreparedSet>,
    val deltaStart: Double = 0.0,
    val cardsShown: Int = 0,
    val techniqueEvents: Int = 0,
    val ruleItem: Boolean = false,
    /** D129: the phone refits this item's next set during the rest (B13.7), so a reps-only proposal shows no card. */
    val restRefit: Boolean = false,
)

/**
 * The numbers behind a load decision (B13.3): the next set's predicted RIR at the current load against `q*`.
 * [rirNextObs] is the same prediction from the last logged set's own capacity (D97), null without one.
 */
data class Hysteresis(
    val qStar: Double,
    val rirNextCur: Double,
    val deviation: Double,
    val safetyDrop: Boolean,
    val loadChangeAllowed: Boolean,
    val rirNextObs: Double? = null,
)

/**
 * `autoreg.suggestion` (B13.6 outputs). [deltas] are `Delta_j` per logged set (null without a RIR); [trigger] the UI-06
 * rule that fired (`first_set`, `consecutive`, `reps_short`, `reason`) or null; [kind] null is a Keep; [proposed] the
 * remaining sets with their original set indexes. [card] = shown to the user (never for RULE items).
 */
data class AutoregResult(
    val deltaEx: Double,
    val deltas: List<Double?>,
    val trigger: String?,
    val kind: SuggestionKind?,
    val stopReason: String?,
    val proposed: List<RxSet>,
    val wCur: Double?,
    val wNew: Double?,
    val rirNextCur: Double?,
    val rirNextNew: Double?,
    val hysteresis: Hysteresis?,
    val card: Boolean,
    val trace: List<String>,
)

/**
 * AUTO-1 with the UI-06 trigger (ALGORITHMS.md B13, C16, C57): after each logged working set, the same-day readiness
 * offset `delta_ex` (a Kalman step of the set's e1RM residual against SSE-1's level), the trigger, and, when it fires,
 * a proposal for the remaining sets from RX-1 re-run at `M_use * exp(delta_ex)` behind the hysteresis and the bounds.
 * Never applied by itself; at most `autoreg.max_suggestions_per_exercise` cards per exercise and session (D10, C16).
 */
object Autoreg : DeclaresParams {
    val ref: ModuleRef = ModuleRegistry.ref("autoreg")

    override val paramSpecs: List<ParamSpec> = listOf(
        ParamSpec.number("autoreg.consec_delta", "RIR", 0.5, 3.0),
        ParamSpec.number("autoreg.delta_max", "ratio", 0.0, 0.15),
        ParamSpec.number("autoreg.delta_min", "ratio", -0.2, 0.0),
        ParamSpec.number("autoreg.fatigue_stop_floor", "ratio", 0.6, 0.95),
        ParamSpec.number("autoreg.first_set_delta", "RIR", 1.0, 4.0),
        ParamSpec.number("autoreg.hysteresis_rir", "RIR", 0.5, 3.0),
        ParamSpec.integer("autoreg.max_suggestions_per_exercise", "cards", 1.0, 3.0),
        ParamSpec.number("autoreg.raise_max_rel", "ratio", 0.01, 0.1),
        ParamSpec.integer("autoreg.raise_min_steps", "steps", 0.0, 2.0),
        ParamSpec.integer("autoreg.raise_max_steps_strength", "steps", 1.0, 3.0),
        ParamSpec.integer("autoreg.reps_short", "reps", 1.0, 5.0),
        ParamSpec.number("autoreg.safety_drop_margin", "RIR", 0.5, 2.0),
        ParamSpec.integer("autoreg.stop_consec_short", "sets", 1.0, 4.0),
        ParamSpec.integer("autoreg.technique_stop_events", "events", 1.0, 4.0),
        ParamSpec.number("autoreg.transfer", "dimensionless", 0.0, 1.0),
        ParamSpec.integer("autoreg.transfer_min_agree", "exercises", 1.0, 4.0),
        ParamSpec("autoreg.trigger_basis", ParamType.ENUM, "enum", enumValues = listOf("model", "raw_vs_aim")),
    )

    private val WORKING = setOf("working", "top", "backoff", "amrap")

    /**
     * `delta_today` for an exercise not yet started (B13.2): `autoreg.transfer` times the mean `delta_ex` of the
     * finished exercises when at least `autoreg.transfer_min_agree` of them agree in sign (one suffices after a
     * `feeling_good` reason), else 0.
     */
    fun deltaToday(finished: List<Double>, feelingGood: Boolean, params: ParamView): Double {
        val need = if (feelingGood) 1 else params.int("autoreg.transfer_min_agree")
        if (finished.size < need) return 0.0
        val sameSign = finished.all { it > 0.0 } || finished.all { it < 0.0 }
        if (!sameSign) return 0.0
        return Grid.ratio(params.double("autoreg.transfer") * finished.sum() / finished.size)
    }

    fun evaluate(i: AutoregInput, params: ParamView): AutoregResult {
        val trace = ArrayList<String>()
        val k = i.rx.k
        val kc = Fatigue.constants(params)
        val lPred = i.rx.estimate?.lPred ?: i.rx.transferM?.let { Det.ln(it) }
        val pLL = i.rx.estimate?.pLL ?: params.double("sse.transfer_sd").let { it * it }
        val mUse = i.plan.mUse
        val sdDay = params.double("sse.sd_day")
        val raw = params.string("autoreg.trigger_basis") == "raw_vs_aim"

        // B13.2: delta_ex after every working set, shown or not; Delta_j against the model-predicted RIR (C57).
        var delta = i.deltaStart
        val deltas = ArrayList<Double?>()
        var fRx = i.rx.f1
        for ((j, p) in i.logged.withIndex()) {
            val w = p.set.wSys
            val q = p.q?.qTrue
            val capRx = if (w != null && mUse != null && k > 0.0) RepCurve.cap(w, mUse, k) * (1.0 - fRx) else null
            val rirPred = capRx?.let { it - p.set.reps }
            deltas += when {
                raw -> p.set.rirReported?.let { it - i.plan.scheme.qStar }
                q != null && rirPred != null -> Grid.rep(q - rirPred)
                else -> null
            }
            if (capRx != null) fRx = Fatigue.step(fRx, p.set.reps.toDouble(), capRx, plannedRest(i, j + 1), kc)
            if (p.skipCode == null && lPred != null && w != null && k > 0.0) {
                val nFresh = p.nFresh!!
                val eps = Sse.z(w, nFresh, k) - lPred
                val sd = Sse.obsSd(nFresh, p.q!!.sigmaQ, p.fatigueF, k, params)
                val s2 = sd * sd * p.estimatorClass.m + sdDay * sdDay
                val ks = pLL / (pLL + s2)
                delta = (delta + ks * (eps - delta)).coerceIn(params.double("autoreg.delta_min"), params.double("autoreg.delta_max"))
            }
        }
        val deltaEx = Grid.ratio(delta)
        val keep = AutoregResult(deltaEx, deltas, null, null, null, emptyList(), null, null, null, null, null, false, trace)

        val last = i.logged.lastOrNull() ?: return keep
        val j = i.logged.size
        val remaining = i.plan.sets.filter { it.setIndex > j }
        val probeSet = j == 1 && "rx.probe.followup" in i.plan.trace
        val eligible = (i.plan.mode == RxMode.MODEL || i.plan.mode == RxMode.DOUBLE) && !i.plan.probe && !probeSet &&
            last.set.setKind in WORKING && last.set.reasonCode != "pain" && remaining.isNotEmpty() &&
            i.cardsShown < params.int("autoreg.max_suggestions_per_exercise") && mUse != null
        if (!eligible) return keep.copy(trace = trace + "autoreg.ineligible")

        val s = i.plan.scheme
        val target = i.plan.sets.firstOrNull { it.setIndex == j }?.targetReps
        val dj = deltas.last()
        val dPrev = deltas.getOrNull(j - 2)
        val trigger = when {
            j == 1 && dj != null && kotlin.math.abs(dj) >= params.double("autoreg.first_set_delta") -> "first_set"
            j >= 2 && dj != null && dPrev != null && kotlin.math.sign(dj) == kotlin.math.sign(dPrev) && dj != 0.0 &&
                kotlin.math.abs(dj) >= params.double("autoreg.consec_delta") && kotlin.math.abs(dPrev) >= params.double("autoreg.consec_delta") -> "consecutive"
            target != null && last.set.reps <= target - params.int("autoreg.reps_short") -> "reps_short"
            last.set.reasonCode == "too_easy" || last.set.reasonCode == "too_hard" -> "reason"
            else -> null
        }

        // The next set from the actual fatigue state (B7.3 recursion on the observed n_eff).
        val fNext = last.q?.let { Fatigue.step(last.fatigueF, last.repsDone, it.nEff, plannedRest(i, j), kc) } ?: fRx
        val mNew = mUse!! * Det.exp(deltaEx)
        val next = remaining.first()
        val wCur = next.wSys ?: last.set.wSys ?: return keep.copy(trigger = trigger)
        val wPlan = i.plan.sets.firstNotNullOfOrNull { it.wSys } ?: wCur
        val targets = remaining.map { it.targetReps ?: s.rHi }
        val rirCur = predicted(wCur, mNew, k, targets, fNext, remaining, kc)

        // B13.4: stop advice (one card, counts toward the limit).
        val shortAtFailure = i.logged.takeLast(params.int("autoreg.stop_consec_short")).let { tail ->
            tail.size == params.int("autoreg.stop_consec_short") && tail.all { it.set.reps < s.rLo && it.set.rirReported == 0.0 }
        }
        // D121: the fatigue stop needs the last set itself to fall short of its plan (fewer reps than its target, or a
        // calibrated RIR below max(0, q* - 1)); the capacity is the last set's own (M_obs, B13.7) when it has one; the
        // reps to reach are the lower of r_lo and the remaining planned targets; the load floor is relative to the
        // lighter of the next set's planned load and the last set's load (D157: not the first set's, so a planned
        // back-off load is always a candidate).
        val qMin = maxOf(0.0, s.qStar - 1.0)
        val lastQ = last.q?.qTrue ?: last.set.rirReported
        val belowPlan = last.set.reps < (target ?: s.rLo) || (lastQ != null && lastQ < qMin - EPS)
        val mStop = last.set.wSys?.let { wl -> last.nFresh?.takeIf { it > 0.0 }?.let { wl * (1.0 + (it - 1.0) / k) } } ?: mNew
        val rMin = minOf(s.rLo, targets.min())
        val floor = params.double("autoreg.fatigue_stop_floor") * minOf(wCur, last.set.wSys ?: wCur)
        val noLoadReaches = i.rx.loadables.filter { it >= floor - EPS }.none { w ->
            val cap = RepCurve.cap(w, mStop, k) * (1.0 - fNext)
            Rx.roundHalfDown(cap - qMin) >= rMin
        }
        if (noLoadReaches && !belowPlan) trace += "autoreg.stop.fatigue_on_plan"
        val fatigueStop = noLoadReaches && belowPlan
        val stop = when {
            fatigueStop -> "fatigue"
            shortAtFailure -> "short_at_failure"
            i.techniqueEvents >= params.int("autoreg.technique_stop_events") -> "technique"
            else -> null
        }
        if (stop != null) {
            trace += "autoreg.stop.$stop"
            return AutoregResult(deltaEx, deltas, trigger, SuggestionKind.STOP, stop, emptyList(), wCur, null, Grid.rep(rirCur.first()), null,
                null, !i.ruleItem, trace)
        }
        if (trigger == null) return keep.copy(rirNextCur = Grid.rep(rirCur.first()))
        trace += "autoreg.trigger.$trigger"

        // D97: the direction the trigger's evidence points (+1 the sets were easier than the model, -1 harder). A
        // proposal never moves against it; a safety drop after easier sets also needs the last set's own capacity
        // (B13.7's fresh-equivalent reps at its load) to predict the next set below q* - margin.
        val evidence = when (trigger) {
            "first_set", "consecutive" -> kotlin.math.sign(dj!!)
            "reps_short" -> -1.0
            else -> if (last.set.reasonCode == "too_easy") 1.0 else -1.0
        }
        val margin = params.double("autoreg.safety_drop_margin")
        val wLast = last.set.wSys
        val nFreshLast = last.nFresh
        val mObs = if (wLast != null && nFreshLast != null && nFreshLast > 0.0) wLast * (1.0 + (nFreshLast - 1.0) / k) else null
        val rirObs = mObs?.let { predicted(wCur, it, k, targets, fNext, remaining, kc).first() }
        val dev = rirCur.first() - s.qStar
        // D147: when easier sets leave the model's next set above q* + the hysteresis (a raise is on the table), the
        // proposal plans from the last set's own capacity if it is above the model's; a back-off set raised from it goes
        // at most back to the heaviest load lifted for this item and side in the session. Lowering and safety drops stay D97's.
        val fromLast = evidence > 0.0 && dev >= params.double("autoreg.hysteresis_rir") && mObs != null && mObs > mNew + EPS
        val mProp = if (fromLast) mObs!! else mNew
        if (fromLast) trace += "autoreg.capacity.last_set"
        val liftedMax = i.logged.filter { it.set.setKind in WORKING }.mapNotNull { it.set.wSys }.maxOrNull()

        // B13.3: re-run RX-1 for the remaining sets at M_use * exp(delta_ex) (D147: or the last set's capacity) and the
        // actual F state.
        val rerunInput = i.rx.copy(
            sets = remaining.size, f1 = fNext, estimate = RxEstimate(Det.ln(mProp), 0.0), transferM = null, last = null,
            flags = RxFlags(), restsS = remaining.map { it.restS ?: i.rx.restsS.last() },
        )
        val rerun = Rx.modelMode(rerunInput, params)
        val modelDanger = rirCur.first() < s.qStar - margin
        val safety = modelDanger && (evidence < 0.0 || rirObs == null || rirObs < s.qStar - margin)
        if (modelDanger && !safety) trace += "autoreg.safety.observed_ok"
        val allowed = safety || kotlin.math.abs(dev) >= params.double("autoreg.hysteresis_rir")
        val hyst = Hysteresis(s.qStar, Grid.rep(rirCur.first()), Grid.rep(dev), safety, allowed, rirObs?.let { Grid.rep(it) })
        val strength = s.kind == SchemeKind.FIXED || s.strength
        var wNew = wCur
        if (allowed) {
            val wRerun = rerun.sets.first().wSys!!
            var hi = wPlan * (1.0 + params.double("autoreg.delta_max"))
            hi = minOf(hi, if (strength) harder(i.rx.loadables, wCur, params.int("autoreg.raise_max_steps_strength")) ?: wCur else raiseCap(i.rx.loadables, wCur, params))
            // D147: a back-off set raised from the last set's capacity goes back up at most to today's heaviest load.
            if (fromLast && liftedMax != null && wCur < liftedMax - EPS) hi = minOf(hi, liftedMax)
            val lo = if (safety) Double.NEGATIVE_INFINITY else wPlan * (1.0 + params.double("autoreg.delta_min"))
            wNew = when {
                wRerun > wCur + EPS -> i.rx.loadables.filter { it > wCur + EPS && it <= minOf(wRerun, hi) + EPS }.maxOrNull() ?: wCur
                wRerun < wCur - EPS -> i.rx.loadables.filter { it < wCur - EPS && it >= maxOf(wRerun, lo) - EPS }.minOrNull() ?: wCur
                else -> wCur
            }
            if (!safety && evidence * (wNew - wCur) < -EPS) {
                wNew = wCur
                trace += "autoreg.against_evidence"
            } else if (wNew == wCur) {
                trace += "autoreg.load.bounded"
            }
        } else {
            trace += "autoreg.hysteresis.keep_load"
        }
        if (kotlin.math.abs(wNew - wCur) > EPS) {
            val atNew = Rx.modelMode(rerunInput.copy(loadables = listOf(wNew)), params)
            val sets = remaining.mapIndexed { n, r -> r.copy(targetReps = atNew.sets[n].targetReps, wSys = Grid.kg(wNew), rirPred = atNew.sets[n].rirPred) }
            val rirNew = predicted(wNew, mProp, k, sets.map { it.targetReps ?: s.rHi }, fNext, remaining, kc)
            trace += if (wNew > wCur) "autoreg.load.up" else if (safety) "autoreg.load.safety_drop" else "autoreg.load.down"
            return AutoregResult(deltaEx, deltas, trigger, SuggestionKind.LOAD, null, sets.withPred(rirNew), wCur, Grid.kg(wNew),
                Grid.rep(rirCur.first()), Grid.rep(rirNew.first()), hyst, !i.ruleItem, trace)
        }
        if (s.kind != SchemeKind.RANGE) return keep.copy(trigger = trigger, rirNextCur = Grid.rep(rirCur.first()), hysteresis = hyst, trace = trace + "autoreg.keep")

        // RANGE without a load change (D69): each remaining set takes the reps inside the range whose predicted RIR is
        // closest to q*, set by set (a set's reps change the fatigue of the next), when that gains at least MIN_GAIN;
        // never fewer reps after easier sets, never more after harder ones (D97).
        val reps = targets.toMutableList()
        var changed = false
        var held = false
        for (n in reps.indices) {
            val rir = { r: Int -> predicted(wCur, mNew, k, reps.toMutableList().also { it[n] = r }, fNext, remaining, kc)[n] }
            val lo = if (evidence > 0.0) maxOf(s.rLo, reps[n]) else s.rLo
            val hi = if (evidence < 0.0) minOf(s.rHi, reps[n]) else s.rHi
            if (bestReps(reps[n], s.rLo, s.rHi, s.qStar, rir).let { it < lo || it > hi }) held = true
            val best = bestReps(reps[n], lo, hi, s.qStar, rir)
            if (best != reps[n]) {
                reps[n] = best
                changed = true
            }
        }
        if (held && "autoreg.against_evidence" !in trace) trace += "autoreg.against_evidence"
        if (!changed) return keep.copy(trigger = trigger, rirNextCur = Grid.rep(rirCur.first()), hysteresis = hyst, trace = trace + "autoreg.keep")
        val rirNew = predicted(wCur, mNew, k, reps, fNext, remaining, kc)
        trace += "autoreg.reps"
        if (i.restRefit) trace += "autoreg.reps.refit"
        val sets = remaining.mapIndexed { n, r -> r.copy(targetReps = reps[n], wSys = Grid.kg(wCur)) }
        return AutoregResult(deltaEx, deltas, trigger, SuggestionKind.REPS, null, sets.withPred(rirNew), wCur, Grid.kg(wCur),
            Grid.rep(rirCur.first()), Grid.rep(rirNew.first()), hyst, !i.ruleItem && !i.restRefit, trace)
    }

    /**
     * The next set's target from the last set and the rest taken so far (B13.7, D69): at the next set's planned load, the
     * reps inside the range whose predicted RIR is closest to q*. The capacity comes from the last logged set itself
     * (its fresh-equivalent reps `n_fresh` at its load, B6.3, through the rep curve), carried by FAT-1 over [restS]
     * seconds of actual rest; without a usable last set, from `M_use * exp(delta_ex)`. When even `r_lo` at the planned load is
     * predicted below `q* - autoreg.safety_drop_margin`, the heaviest lighter loadable where it is not (D129; never heavier). Null when the
     * target stays (no gain of at least MIN_GAIN) or the item is not a general RANGE prescription with a planned load.
     */
    fun restTarget(i: AutoregInput, restS: Double, params: ParamView): RxSet? {
        val s = i.plan.scheme
        if (i.ruleItem || s.kind != SchemeKind.RANGE || (i.plan.mode != RxMode.MODEL && i.plan.mode != RxMode.DOUBLE)) return null
        val last = i.logged.lastOrNull() ?: return null
        if (last.set.setKind !in WORKING || last.set.reasonCode == "pain") return null
        val q = last.q ?: return null
        val j = i.logged.size
        val next = i.plan.sets.firstOrNull { it.setIndex == j + 1 } ?: return null
        val w = next.wSys ?: return null
        val mUse = i.plan.mUse ?: return null
        val k = i.rx.k
        if (k <= 0.0) return null
        val wLast = last.set.wSys
        val nFresh = last.nFresh
        val m = if (wLast != null && nFresh != null && nFresh > 0.0) wLast * (1.0 + (nFresh - 1.0) / k)
        else mUse * Det.exp(evaluate(i.copy(cardsShown = Int.MAX_VALUE), params).deltaEx)
        val f = Fatigue.step(last.fatigueF, last.repsDone, q.nEff, restS, Fatigue.constants(params))
        val capAt = { wl: Double -> RepCurve.cap(wl, m, k) * (1.0 - f) }
        val cap = capAt(w)
        // D129: when even r_lo at the planned load is predicted below q* - autoreg.safety_drop_margin (AUTO-1's safety
        // drop line), the heaviest lighter loadable where it is not, with the reps in the range closest to q* there.
        val margin = params.double("autoreg.safety_drop_margin")
        val reaches = { wl: Double -> capAt(wl) - s.rLo >= s.qStar - margin - 1e-9 }
        // A set planned lighter than the session's top load (RX-1's back-off) goes back up, at most to that top load,
        // when the last set shows r_lo there at q* itself (the margin is the hysteresis between going down and up).
        val wTop = i.plan.sets.mapNotNull { it.wSys }.maxOrNull() ?: w
        val heavier = if (w < wTop - EPS) {
            i.rx.loadables.filter { it > w + EPS && it <= wTop + EPS }.sortedDescending().firstOrNull { capAt(it) - s.rLo >= s.qStar - 1e-9 }
        } else null
        val moved = heavier ?: if (!reaches(w)) i.rx.loadables.filter { it < w - EPS }.sortedDescending().firstOrNull(reaches) else null
        if (moved != null) {
            val c = capAt(moved)
            val reps = (s.rLo..s.rHi).minWith(compareBy<Int> { Grid.rep(kotlin.math.abs(c - it - s.qStar)) }.thenBy { it })
            return next.copy(targetReps = reps, wSys = Grid.kg(moved), rirPred = Grid.rep(c - reps))
        }
        val current = next.targetReps ?: s.rHi
        val best = bestReps(current, s.rLo, s.rHi, s.qStar) { r -> cap - r }
        return if (best == current) null else next.copy(targetReps = best, rirPred = Grid.rep(cap - best))
    }

    /**
     * The reps in [lo]..[hi] whose predicted RIR ([rir]) is closest to [qStar] (ties: closer to [current], then fewer),
     * kept at [current] unless that moves the prediction toward [qStar] by at least MIN_GAIN (B13.3).
     */
    private fun bestReps(current: Int, lo: Int, hi: Int, qStar: Double, rir: (Int) -> Double): Int {
        val dist = { r: Int -> kotlin.math.abs(rir(r) - qStar) }
        val best = (lo..hi).minWithOrNull(compareBy<Int> { Grid.rep(dist(it)) }.thenBy { kotlin.math.abs(it - current) }.thenBy { it }) ?: return current
        return if (dist(current) - dist(best) >= MIN_GAIN - 1e-9) best else current
    }

    /** Predicted RIR per remaining set at load [w] with the prescription recursion from [f1] (B7.2). */
    private fun predicted(w: Double, m: Double, k: Double, reps: List<Int>, f1: Double, sets: List<RxSet>, kc: Fatigue.Constants): List<Double> {
        val capFresh = RepCurve.cap(w, m, k)
        val out = ArrayList<Double>()
        var f = f1
        reps.forEachIndexed { n, r ->
            val cap = capFresh * (1.0 - f)
            out += cap - r
            if (n < reps.size - 1) f = Fatigue.step(f, r.toDouble(), cap, sets[n].restS ?: 0.0, kc)
        }
        return out
    }

    private fun List<RxSet>.withPred(rir: List<Double>): List<RxSet> = mapIndexed { n, s -> s.copy(rirPred = Grid.rep(rir[n])) }

    /** The planned rest after set [setIndex] (1-based) of this exercise and side. */
    private fun plannedRest(i: AutoregInput, setIndex: Int): Double =
        i.plan.sets.firstOrNull { it.setIndex == setIndex }?.restS ?: i.rx.restsS.getOrElse(setIndex - 1) { i.rx.restsS.last() }

    /** The loadable [steps] steps above [w] (B13.3: strength raises at most `nextHarder`). */
    /**
     * The highest load a non-strength raise may reach from [w] (B13.3): `w * (1 + autoreg.raise_max_rel)`, and at least
     * `autoreg.raise_min_steps` loadable steps above [w] when the steps are coarser (D147; params before 1.0.10 have no
     * such key: no step floor).
     */
    private fun raiseCap(loadables: List<Double>, w: Double, params: ParamView): Double {
        val rel = w * (1.0 + params.double("autoreg.raise_max_rel"))
        val steps = if (params.has("autoreg.raise_min_steps")) params.int("autoreg.raise_min_steps") else 0
        val step = if (steps > 0) harder(loadables, w, steps) else null
        return maxOf(rel, step ?: rel)
    }

    private fun harder(loadables: List<Double>, w: Double, steps: Int): Double? =
        loadables.filter { it > w + EPS }.sorted().getOrNull(steps - 1) ?: loadables.filter { it > w + EPS }.maxOrNull()

    private const val EPS = 0.005

    /** B13.3's fixed design constant: a rep change must move the predicted RIR toward q* by at least half a rep. */
    private const val MIN_GAIN = 0.5
}
