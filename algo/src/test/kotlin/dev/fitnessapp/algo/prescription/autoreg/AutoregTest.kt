package dev.fitnessapp.algo.prescription.autoreg

import dev.fitnessapp.algo.core.det.Det
import dev.fitnessapp.algo.core.det.Grid
import dev.fitnessapp.algo.core.load.LoadMode
import dev.fitnessapp.algo.estimation.EstimationFixtures.FACTS
import dev.fitnessapp.algo.estimation.EstimationFixtures.LEG_PRESS
import dev.fitnessapp.algo.estimation.EstimationFixtures.WPU
import dev.fitnessapp.algo.estimation.EstimationFixtures.set
import dev.fitnessapp.algo.estimation.CurveClass
import dev.fitnessapp.algo.estimation.ExerciseFacts
import dev.fitnessapp.algo.estimation.LoggedSet
import dev.fitnessapp.algo.estimation.rircal.RirCal
import dev.fitnessapp.algo.estimation.sse.Sse
import dev.fitnessapp.algo.prescription.rx.Rx
import dev.fitnessapp.algo.prescription.rx.RxEstimate
import dev.fitnessapp.algo.prescription.rx.RxInput
import dev.fitnessapp.algo.prescription.rx.RxLast
import dev.fitnessapp.algo.prescription.rx.RxMode
import dev.fitnessapp.algo.prescription.rx.RxOutput
import dev.fitnessapp.algo.prescription.rx.Scheme
import dev.fitnessapp.algo.prescription.rx.SchemeKind
import dev.fitnessapp.algo.testing.TestParams
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.TreeMap

/** AUTO-1 (ALGORITHMS.md B13): the worked example, GF-AUTO-01 and 02, triggers, limit, RULE shadow, bounds, transfer. */
class AutoregTest {
    private val params = TestParams.defaults()
    private val bw = 70.7
    private val belt = (0..48).map { bw + it * 1.25 }
    private val stack = (1..60).map { it * 5.0 }

    private fun scheme(kind: SchemeKind, lo: Int, hi: Int, q: Double) =
        Scheme(kind, lo, hi, q, null, null, kind == SchemeKind.FIXED, TreeMap(), emptyList(), emptyList())

    /** 6 x 2 at +27.5 kg (C3.1, B13.6): M 109.94, k 30.63, q* 2, rest 180. */
    private val wpuInput = RxInput(
        exerciseId = WPU.exerciseId, side = "both", isolation = false, highRisk = true, bodyweightOnly = false,
        scheme = scheme(SchemeKind.FIXED, 2, 2, 2.0), sets = 6, restsS = listOf(180.0), loadables = belt, k = 30.63,
        estimate = RxEstimate(Det.ln(109.94), 0.0),
    )

    /** Leg press 3 x 8-10 (C3.3, GF-RX-03): M 158.67 unrounded, k 45, w_last 120. */
    private val legInput = RxInput(
        exerciseId = LEG_PRESS.exerciseId, side = "both", isolation = false, highRisk = false, bodyweightOnly = false,
        scheme = scheme(SchemeKind.RANGE, 8, 10, 2.0), sets = 3, restsS = listOf(150.0), loadables = stack, k = 45.0,
        estimate = RxEstimate(Det.ln(120.0 * (1.0 + 14.5 / 45.0)), 0.0), last = RxLast(120.0, listOf(12), listOf(3.5)),
    )

    private fun run(input: RxInput, plan: RxOutput, sets: List<LoggedSet>, pLL: Double = 0.0016, cards: Int = 0, rule: Boolean = false, technique: Int = 0) =
        Autoreg.evaluate(
            AutoregInput(
                rx = input.copy(estimate = RxEstimate(input.estimate!!.lPred, pLL)), plan = plan,
                logged = Sse.prepare(sets, FACTS, RirCal.initial(params), params).filter { it.set.setKind != "warmup" },
                cardsShown = cards, ruleItem = rule, techniqueEvents = technique,
            ),
            params.fork(),
        )

    private fun wpuSet(n: Int, reps: Int, rir: Double?, w: Double = bw + 27.5, reason: String? = null) =
        set("w$n", "2026-10-27T17:0$n:00Z", w, reps, rir, reasonCode = reason, restBeforeS = if (n > 1) 180.0 else null)

    private fun legSet(n: Int, reps: Int, rir: Double?, w: Double = 125.0, lowerBound: Boolean = false, reason: String? = null) =
        set("l$n", "2026-10-27T17:0$n:00Z", w, reps, rir, exercise = LEG_PRESS.exerciseId, loadMode = LoadMode.EXTERNAL,
            lowerBound = lowerBound, reasonCode = reason, restBeforeS = if (n > 1) 150.0 else null)

    @Test
    fun `GF-AUTO-01 the worked example raises delta_ex but shows no card`() {
        val plan = Rx.modelMode(wpuInput, params.fork())
        plan.sets.first().wSys shouldBe 98.2
        val r = run(wpuInput, plan, listOf(wpuSet(1, 2, 4.0)))
        r.deltaEx shouldBe (0.0173 plusOrMinus 0.0002)
        r.deltas.single()!! shouldBe (1.84 plusOrMinus 0.01)
        r.trigger.shouldBeNull()
        r.rirNextCur!! shouldBe (3.14 plusOrMinus 0.01)
        r.card shouldBe false
    }

    @Test
    fun `GF-AUTO-02 a 5+ chip on the leg press proposes reps 10 and 8`() {
        val plan = Rx.modelMode(legInput, params.fork())
        plan.sets.map { it.targetReps } shouldBe listOf(10, 9, 8)
        val r = run(legInput, plan, listOf(legSet(1, 10, 5.0, lowerBound = true)))
        r.trigger shouldBe "first_set"
        r.deltas.single()!! shouldBe (2.38 plusOrMinus 0.01)
        r.deltaEx shouldBe (0.0093 plusOrMinus 0.0002)
        r.rirNextCur!! shouldBe (3.16 plusOrMinus 0.01)
        r.hysteresis!!.loadChangeAllowed shouldBe false
        r.kind shouldBe SuggestionKind.REPS
        r.proposed.map { it.targetReps } shouldBe listOf(10, 8)
        r.proposed.map { it.rirPred } shouldBe listOf(2.16, 2.38)
        r.card shouldBe true
        // D129: with the rest refit setting the reps, the same proposal shows no card.
        val refit = Autoreg.evaluate(
            AutoregInput(legInput.copy(estimate = RxEstimate(legInput.estimate!!.lPred, 0.0016)), plan,
                Sse.prepare(listOf(legSet(1, 10, 5.0, lowerBound = true)), FACTS, RirCal.initial(params), params), restRefit = true),
            params.fork(),
        )
        refit.kind shouldBe SuggestionKind.REPS
        refit.card shouldBe false
        ("autoreg.reps.refit" in refit.trace) shouldBe true
    }

    @Test
    fun `a RULE item updates delta_ex in shadow and never shows a card`() {
        val plan = Rx.modelMode(legInput, params.fork())
        val r = run(legInput, plan, listOf(legSet(1, 10, 5.0, lowerBound = true)), rule = true)
        r.kind shouldBe SuggestionKind.REPS
        r.card shouldBe false
    }

    @Test
    fun `one card per exercise and session`() {
        val plan = Rx.modelMode(legInput, params.fork())
        val r = run(legInput, plan, listOf(legSet(1, 10, 5.0, lowerBound = true)), cards = 1)
        r.kind.shouldBeNull()
        r.card shouldBe false
    }

    @Test
    fun `reps short by two fires and a much harder set drops the load`() {
        val plan = Rx.modelMode(legInput, params.fork())
        val r = run(legInput, plan, listOf(legSet(1, 7, 0.0)))
        r.trigger shouldBe "first_set"
        r.kind shouldBe SuggestionKind.LOAD
        (r.wNew!! < 125.0) shouldBe true
        // Safety drop: the next set at 125 kg would leave less than q* - 1 in reserve, so the -8 % floor does not bind.
        r.hysteresis!!.safetyDrop shouldBe true
    }

    @Test
    fun `a raise stays within +6 % of the planned load and +10 % or one step per suggestion (D147)`() {
        val plan = Rx.modelMode(legInput, params.fork())
        val r = run(legInput, plan, listOf(legSet(1, 10, 8.0), legSet(2, 10, 8.0)), pLL = 0.01)
        r.kind shouldBe SuggestionKind.LOAD
        (r.wNew!! <= 125.0 * 1.06 + 1e-9) shouldBe true
        r.wNew shouldBe 130.0 // one 5 kg step, under both limits
    }

    @Test
    fun `two consecutive short sets at RIR 0 advise a stop`() {
        val plan = Rx.modelMode(legInput, params.fork())
        val r = run(legInput, plan, listOf(legSet(1, 7, 0.0), legSet(2, 6, 0.0)), cards = 0)
        r.kind shouldBe SuggestionKind.STOP
    }

    @Test
    fun `technique events advise a stop`() {
        val plan = Rx.modelMode(legInput, params.fork())
        val r = run(legInput, plan, listOf(legSet(1, 10, 2.0, reason = "technique_breakdown")), technique = 2)
        r.kind shouldBe SuggestionKind.STOP
        r.stopReason shouldBe "technique"
    }

    @Test
    fun `a pain reason never produces a suggestion`() {
        val plan = Rx.modelMode(legInput, params.fork())
        val r = run(legInput, plan, listOf(legSet(1, 7, 0.0, reason = "pain")))
        r.kind.shouldBeNull()
        r.card shouldBe false
    }

    @Test
    fun `the last set leaves nothing to suggest`() {
        val plan = Rx.modelMode(legInput, params.fork())
        val r = run(legInput, plan, listOf(legSet(1, 10, 2.0), legSet(2, 9, 2.0), legSet(3, 8, 5.0)))
        r.kind.shouldBeNull()
        plan.mode shouldBe RxMode.MODEL
    }

    @Test
    fun `delta_today transfers half the mean when two finished exercises agree`() {
        Autoreg.deltaToday(listOf(0.02, 0.04), feelingGood = false, params) shouldBe 0.015
        Autoreg.deltaToday(listOf(0.02, -0.04), feelingGood = false, params) shouldBe 0.0
        Autoreg.deltaToday(listOf(0.02), feelingGood = false, params) shouldBe 0.0
        Autoreg.deltaToday(listOf(0.02), feelingGood = true, params) shouldBe 0.01
    }

    /** Lateral raise of 2026-11-06 (D97): DOUBLE 20 kg x 10 / 10 / 9, 8-10 at q* 1, SSE L 3.3548, k 25.71, rest 108 s. */
    private val lateral = ExerciseFacts("lateral_raise", CurveClass.UPPER_ISOLATION, 0.0, 0.0, sortedMapOf("side_delts" to 1.0))
    private val latInput = RxInput(
        exerciseId = lateral.exerciseId, side = "both", isolation = true, highRisk = false, bodyweightOnly = false,
        scheme = scheme(SchemeKind.RANGE, 8, 10, 1.0), sets = 3, restsS = listOf(108.0),
        loadables = (1..10).map { it * 2.0 } + (6..25).map { it * 4.0 }, k = 25.7109222021,
        estimate = RxEstimate(3.3547712188, 0.00122581126247),
    )
    private val latPlan = Rx.modelMode(latInput, params.fork()).let { m ->
        m.copy(mode = RxMode.DOUBLE, sets = m.sets.mapIndexed { n, s -> s.copy(wSys = 20.0, targetReps = listOf(10, 10, 9)[n]) })
    }

    private fun latSet(n: Int, reps: Int, rir: Double, restS: Double?) =
        set("r$n", "2026-11-06T20:5$n:00Z", 20.0, reps, rir, exercise = lateral.exerciseId, loadMode = LoadMode.EXTERNAL, restBeforeS = restS)

    private fun latRun(vararg sets: LoggedSet) = Autoreg.evaluate(
        AutoregInput(latInput, latPlan, Sse.prepare(sets.toList(), FACTS + (lateral.exerciseId to lateral), RirCal.initial(params), params)),
        params.fork(),
    )

    @Test
    fun `sets easier than predicted never lower the load, even when the model predicts failure next (D97)`() {
        val r = latRun(latSet(1, 10, 3.0, null), latSet(2, 9, 3.0, 54.7))
        r.trigger shouldBe "consecutive"
        r.deltas.last()!! shouldBe (3.82 plusOrMinus 0.01)
        r.rirNextCur!! shouldBe (-0.63 plusOrMinus 0.01) // the model still says the next set at 20 kg fails
        r.hysteresis!!.rirNextObs!! shouldBe (2.55 plusOrMinus 0.01) // the last set's own capacity says it does not
        r.hysteresis!!.safetyDrop shouldBe false
        r.kind.shouldBeNull()
        r.card shouldBe false
        ("autoreg.against_evidence" in r.trace) shouldBe true
    }

    @Test
    fun `a safety drop after an easier set needs the last set's own capacity to predict failure too (D97)`() {
        // Set 2: 9 reps with 1 left after 55 s. Still easier than the model (Delta +1.82), but by its own capacity the
        // next 9 at 20 kg leave about 0 in reserve, below q* - 1: the safety drop stands.
        val r = latRun(latSet(1, 10, 3.0, null), latSet(2, 9, 1.0, 54.7))
        r.trigger shouldBe "consecutive"
        (r.deltas.last()!! > 1.0) shouldBe true
        r.hysteresis!!.safetyDrop shouldBe true
        (r.hysteresis!!.rirNextObs!! < 0.0) shouldBe true
        r.kind shouldBe SuggestionKind.LOAD
        (r.wNew!! < 20.0) shouldBe true
    }

    /** Lateral raise of 2026-11-18 (D121): DOUBLE advanced 20 -> 24 kg (no 22) with targets 6 / 4 under 8-10; M_use 29.07. */
    private val lat18Input = latInput.copy(sets = 2, estimate = RxEstimate(Det.ln(29.07), 0.00122581126247))
    private val lat18Plan = Rx.modelMode(lat18Input, params.fork()).let { m ->
        m.copy(mode = RxMode.DOUBLE, sets = m.sets.mapIndexed { n, s -> s.copy(wSys = 24.0, targetReps = listOf(6, 4)[n]) })
    }

    private fun lat18Run(w: Double, reps: Int, rir: Double) = Autoreg.evaluate(
        AutoregInput(lat18Input, lat18Plan, Sse.prepare(listOf(set("r1", "2026-11-18T19:25:00Z", w, reps, rir, exercise = lateral.exerciseId,
            loadMode = LoadMode.EXTERNAL)), FACTS + (lateral.exerciseId to lateral), RirCal.initial(params), params)),
        params.fork(),
    )

    @Test
    fun `a set on plan never advises a fatigue stop, even below r_lo after a big double step (D121)`() {
        // 24 kg x 6 at RIR 1 is exactly the plan. Before D121: stop, because no load >= 0.85 x 24 kg reaches r_lo 8.
        val r = lat18Run(24.0, 6, 1.0)
        r.kind shouldBe null
    }

    @Test
    fun `a lighter set that beats the plan never advises a fatigue stop (D121)`() {
        // 20 kg x 10 at RIR 2, under the planned 24 kg: the floor follows the lighter load and the set's own capacity.
        val r = lat18Run(20.0, 10, 2.0)
        r.stopReason.shouldBeNull()
        (r.kind != SuggestionKind.STOP) shouldBe true
    }

    @Test
    fun `a set short of its plan with no load left in range still advises a fatigue stop (D121)`() {
        val r = lat18Run(24.0, 3, 0.0)
        r.kind shouldBe SuggestionKind.STOP
        r.stopReason shouldBe "fatigue"
    }

    /** Face pull of 2026-11-20 (D121): DOUBLE 30 lb x 15 / 13, 12-20 at q* 2, rest 30 s, M_use 17.42 (the model lags). */
    private val facePull = ExerciseFacts("face_pull", CurveClass.UPPER_ISOLATION, 0.0, 0.0, sortedMapOf("rear_delts" to 1.0))
    private val fpInput = RxInput(
        exerciseId = facePull.exerciseId, side = "both", isolation = true, highRisk = false, bodyweightOnly = false,
        scheme = scheme(SchemeKind.RANGE, 12, 20, 2.0), sets = 2, restsS = listOf(30.0),
        loadables = (1..40).map { Grid.kg(it * 5 * 0.45359237) }, k = 28.2313932796,
        estimate = RxEstimate(Det.ln(17.42), 0.0016),
    )
    private val fpPlan = Rx.modelMode(fpInput, params.fork()).let { m ->
        m.copy(mode = RxMode.DOUBLE, sets = m.sets.mapIndexed { n, s -> s.copy(wSys = 13.61, targetReps = listOf(15, 13)[n]) })
    }

    @Test
    fun `face pull 15 at RIR 3 against a lagging model is no fatigue stop (D121)`() {
        val r = Autoreg.evaluate(
            AutoregInput(fpInput, fpPlan, Sse.prepare(listOf(set("f1", "2026-11-20T10:10:00Z", 13.61, 15, 3.0, exercise = facePull.exerciseId,
                loadMode = LoadMode.EXTERNAL)), FACTS + (facePull.exerciseId to facePull), RirCal.initial(params), params)),
            params.fork(),
        )
        (r.deltas.single()!! > 5.0) shouldBe true // far easier than the model
        r.stopReason.shouldBeNull()
    }

    /**
     * Reverse wrist curl of 2026-12-11 (D157): DOUBLE 2 x 6 kg x 16 then a back-off 2 x 5 kg x 13, 12-20 at q* 3, rest
     * 30 s, M_use 19.51, k 26.56; dumbbell pairs in 2 kg steps of the total.
     */
    private val wristCurl = ExerciseFacts("reverse_wrist_curl", CurveClass.UPPER_ISOLATION, 0.0, 0.0, sortedMapOf("forearms" to 1.0))
    private val wcInput = RxInput(
        exerciseId = wristCurl.exerciseId, side = "both", isolation = true, highRisk = false, bodyweightOnly = false,
        scheme = scheme(SchemeKind.RANGE, 12, 20, 3.0), sets = 2, restsS = listOf(30.0),
        loadables = (1..10).map { it * 2.0 } + (6..25).map { it * 4.0 }, k = 26.5646987125,
        estimate = RxEstimate(Det.ln(19.51), 0.00314671199843),
    )
    private val wcPlan = Rx.modelMode(wcInput, params.fork()).let { m ->
        m.copy(mode = RxMode.DOUBLE, sets = m.sets.mapIndexed { n, s -> s.copy(wSys = listOf(12.0, 10.0)[n], targetReps = listOf(16, 13)[n]) })
    }

    private fun wcRun(w: Double, reps: Int, rir: Double) = Autoreg.evaluate(
        AutoregInput(wcInput, wcPlan, Sse.prepare(listOf(set("w1", "2026-12-11T12:23:04Z", w, reps, rir, exercise = wristCurl.exerciseId,
            loadMode = LoadMode.EXTERNAL)), FACTS + (wristCurl.exerciseId to wristCurl), RirCal.initial(params), params)),
        params.fork(),
    )

    @Test
    fun `the planned back-off load counts for the fatigue stop floor (D157)`() {
        // 12 kg x 16 at RIR 1, as the model expected. Before D157 the floor was 0.85 x 12 kg = 10.2 kg, so the planned
        // 10 kg back-off was never tried and no load from 12 kg up reaches 12 reps: a fatigue stop.
        val r = wcRun(12.0, 16, 1.0)
        r.stopReason.shouldBeNull()
        (r.kind != SuggestionKind.STOP) shouldBe true
    }

    @Test
    fun `a set far short of its plan still advises a fatigue stop with the back-off load in the floor (D157)`() {
        // 12 kg x 9 at RIR 0: even the planned 10 kg leaves well under 12 reps.
        val r = wcRun(12.0, 9, 0.0)
        r.kind shouldBe SuggestionKind.STOP
        r.stopReason shouldBe "fatigue"
    }

    private fun prepared(sets: List<LoggedSet>) = Sse.prepare(sets, FACTS, RirCal.initial(params), params).filter { it.set.setKind != "warmup" }

    private fun restInput(vararg sets: LoggedSet, rule: Boolean = false) = AutoregInput(
        legInput.copy(estimate = RxEstimate(legInput.estimate!!.lPred, 0.0016)), Rx.modelMode(legInput, params.fork()), prepared(sets.toList()),
        ruleItem = rule,
    )

    @Test
    fun `a stronger set than planned lifts the next target after the planned rest (D69)`() {
        // Plan 10 / 9 / 8 at 125 kg; set 1 shows 12 reps with 3 in reserve, more than the model's 13.1 capacity.
        val next = Autoreg.restTarget(restInput(legSet(1, 12, 3.0)), 150.0, params.fork())!!
        next.setIndex shouldBe 2
        next.targetReps shouldBe 10 // the top of the 8-10 range
        next.rirPred shouldBe 3.06
        Autoreg.restTarget(restInput(legSet(1, 12, 3.0)), 60.0, params.fork()).shouldBeNull() // a short rest keeps 9
    }

    @Test
    fun `a short rest lowers the next target and the planned rest keeps it (D69)`() {
        val logged = legSet(1, 10, 2.0)
        // D129: after 60 s even 8 at 125 kg leaves 0.86 in reserve, below q* 2 - 1: the next lighter stack step instead.
        Autoreg.restTarget(restInput(logged), 60.0, params.fork())!!.let { it.wSys shouldBe 120.0; it.targetReps shouldBe 9 }
        Autoreg.restTarget(restInput(logged), 150.0, params.fork()).shouldBeNull()
    }

    @Test
    fun `the third set follows the second set and the actual rest, a RULE item never (D69)`() {
        Autoreg.restTarget(restInput(legSet(1, 10, 2.0), legSet(2, 10, 3.0)), 300.0, params.fork())!!.let {
            it.setIndex shouldBe 3
            it.targetReps shouldBe 10
            it.rirPred shouldBe 2.9
        }
        Autoreg.restTarget(restInput(legSet(1, 12, 3.0), rule = true), 150.0, params.fork()).shouldBeNull()
    }


    /** Lateral raise of 2026-11-24 (D129): DOUBLE 24 kg x 7 / 10 / 10 / 10 (the mixed-load step), 8-10 at q* 1, M_use 29.19. */
    private val lat24Input = latInput.copy(sets = 4, estimate = RxEstimate(Det.ln(29.19), 0.00122581126247))
    private val lat24Plan = Rx.modelMode(lat24Input, params.fork()).let { m ->
        m.copy(mode = RxMode.DOUBLE, sets = m.sets.mapIndexed { n, s -> s.copy(wSys = 24.0, targetReps = listOf(7, 10, 10, 10)[n]) })
    }

    private fun lat24(vararg sets: Triple<Double, Int, Double>) = AutoregInput(
        lat24Input, lat24Plan,
        Sse.prepare(sets.mapIndexed { n, (w, reps, rir) ->
            set("t$n", "2026-11-24T20:3${2 + 4 * n}:00Z", w, reps, rir, exercise = lateral.exerciseId, loadMode = LoadMode.EXTERNAL,
                restBeforeS = if (n > 0) 165.0 else null)
        }, FACTS + (lateral.exerciseId to lateral), RirCal.initial(params), params),
    )

    @Test
    fun `below the range the next set moves to the lighter load that reaches r_lo, without a card (D129)`() {
        // 24 kg x 7 at RIR 0: at 24 kg even 8 reps would end 2.6 below the aim after the planned rest.
        val next = Autoreg.restTarget(lat24(Triple(24.0, 7, 0.0)), 108.0, params.fork())!!
        next.setIndex shouldBe 2
        next.wSys shouldBe 20.0
        (next.targetReps!! in 8..10) shouldBe true
        next.rirPred!! shouldBe (1.0 plusOrMinus 0.5)
        // The evaluation after the set still shows no card: the drop is the refit's, not a suggestion.
        Autoreg.evaluate(lat24(Triple(24.0, 7, 0.0)), params.fork()).card shouldBe false
    }

    @Test
    fun `a set that leaves the range reachable keeps the planned load (D129)`() {
        // 24 kg x 9 at RIR 3 shows far more capacity: 8 or more at 24 kg still reach the aim, so the load stays.
        val next = Autoreg.restTarget(lat24(Triple(24.0, 9, 3.0)), 180.0, params.fork())
        (next == null || next.wSys == 24.0) shouldBe true
    }

    @Test
    fun `a back-off set goes back up to the top load when the last set shows the range there, never above it (D129)`() {
        // Plan 24 kg x 7, then back-off sets at 16 kg; 20 kg x 11 at RIR 2 shows 8 at 20 kg with more than q* in reserve.
        val plan = lat24Plan.copy(sets = lat24Plan.sets.mapIndexed { n, s -> if (n == 0) s else s.copy(wSys = 16.0, targetReps = 10) })
        val logged = Sse.prepare(listOf(set("u1", "2026-11-24T20:32:51Z", 24.0, 7, 0.0, exercise = lateral.exerciseId, loadMode = LoadMode.EXTERNAL),
            set("u2", "2026-11-24T20:36:29Z", 20.0, 11, 2.0, exercise = lateral.exerciseId, loadMode = LoadMode.EXTERNAL, restBeforeS = 164.4)),
            FACTS + (lateral.exerciseId to lateral), RirCal.initial(params), params)
        val next = Autoreg.restTarget(AutoregInput(lat24Input, plan, logged), 168.5, params.fork())!!
        next.setIndex shouldBe 3
        next.wSys shouldBe 20.0
        (next.targetReps!! in 8..10) shouldBe true
    }

    // D147: the user's face pull of 9 December (an OAP delegate:rx item): planned 35 lb x 17, then the D129 back-off
    // 25 lb x 13 (M_use 22.2 kg); set 1 went 35 lb x 17 at RIR 2.
    private val facePullDec = ExerciseFacts("face_pull_cable", CurveClass.UPPER_ISOLATION, 0.0, 0.0, sortedMapOf("rear_delts" to 1.0))
    private val lbStack = (1..44).map { Math.round(it * 5 * 0.45359237 * 100.0) / 100.0 }
    private val facePullInput = RxInput(
        exerciseId = facePullDec.exerciseId, side = "both", isolation = true, highRisk = false, bodyweightOnly = false,
        scheme = scheme(SchemeKind.RANGE, 12, 20, 2.0), sets = 2, restsS = listOf(30.0, 30.0), loadables = lbStack,
        k = 29.7954642391, estimate = RxEstimate(3.1213, 0.00178),
    )

    private fun facePull9Dec(p: dev.fitnessapp.algo.core.params.ParamView, reps: Int = 17, rir: Double = 2.0): AutoregResult {
        val base = Rx.modelMode(facePullInput, p.fork())
        val plan = base.copy(
            mode = RxMode.DOUBLE,
            sets = listOf(base.sets[0].copy(targetReps = 17, wSys = 15.88), base.sets[1].copy(targetReps = 13, wSys = 11.34)),
        )
        val cal = RirCal.initial(p).copy(b = 0.757093059084)
        val s1 = set("f1", "2026-12-09T17:08:05Z", 15.88, reps, rir, exercise = facePullDec.exerciseId, loadMode = LoadMode.EXTERNAL)
        val logged = Sse.prepare(listOf(s1), sortedMapOf(facePullDec.exerciseId to facePullDec), cal, p)
        return Autoreg.evaluate(AutoregInput(facePullInput, plan, logged), p.fork())
    }

    @Test
    fun `after a much easier set the card plans from that set and climbs one pin (D147)`() {
        val r = facePull9Dec(params)
        r.trigger shouldBe "first_set"
        r.deltas.single()!! shouldBe (6.89 plusOrMinus 0.01)
        r.kind shouldBe SuggestionKind.LOAD
        r.wCur shouldBe 11.34
        r.wNew shouldBe 13.61
        r.proposed.single().targetReps shouldBe 16
        ("autoreg.capacity.last_set" in r.trace) shouldBe true
        ("autoreg.load.up" in r.trace) shouldBe true
        // The proposal's predicted RIR comes from the same capacity, near the aim (not the model's -2.5).
        r.rirNextNew!! shouldBe (2.0 plusOrMinus 1.0)
    }

    @Test
    fun `with 1_0_9's raise limit the last set's capacity alone keeps the back-off load (D147)`() {
        // 5 % and no step floor: the 30 lb pin (+20 %) is out of reach, so the card only raises the reps.
        val r = facePull9Dec(params.withNumbers(mapOf("autoreg.raise_max_rel" to 0.05, "autoreg.raise_min_steps" to 0.0)))
        r.kind shouldBe SuggestionKind.REPS
        r.wNew shouldBe 11.34
        ("autoreg.load.bounded" in r.trace) shouldBe true
    }

    @Test
    fun `a raise from the last set never goes above the heaviest load lifted today (D147)`() {
        val r = facePull9Dec(params.withNumbers(mapOf("autoreg.raise_min_steps" to 2.0)), reps = 20, rir = 5.0)
        r.kind shouldBe SuggestionKind.LOAD
        (r.wNew!! <= 15.88) shouldBe true
    }
}
