package dev.fitnessapp.algo.accounting.readiness

import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.core.det.Det
import dev.fitnessapp.algo.core.det.Grid
import dev.fitnessapp.algo.core.params.ParamView
import java.time.Instant

/** A planned session's readiness dose over arrays in canonical group and tissue order (0 for none); [id] breaks ties of equal [t]. */
internal class PlanDose(val id: String, val t: Instant, val fat: DoubleArray, val tissue: DoubleArray, val sys: Double) {
    val ms: Long = t.toEpochMilli()

    fun sameAs(o: PlanDose): Boolean = id == o.id && t == o.t && sys == o.sys && fat.contentEquals(o.fat) && tissue.contentEquals(o.tissue)
}

/** Readiness as the week planner reads it: R per group, G, and the tissues' R when they were asked for. */
internal class PlanReadiness(val r: DoubleArray, val g: Double, val tissueR: DoubleArray?)

/**
 * [Readiness.evaluate] without a check-in, for the week planner: the same few instants over the same [base] doses and
 * many combinations of up to a week's planned sessions. The params, the time constants and the base doses' decayed terms
 * per instant are computed once. The terms are added in [Readiness.evaluate]'s order (time, then id), so the results
 * are bit-identical (`ReadinessModelTest`).
 *
 * [planFrom] is the earliest time a planned session can end; the base doses before it are summed once per instant.
 */
internal class ReadinessModel(base: List<Dose>, private val planFrom: Instant, params: ParamView) {
    private val base = base.sortedWith(compareBy({ it.t }, { it.id }))
    private val groups = Groups.CANONICAL.size
    private val tissues = Groups.TISSUES.size

    /** The channels: the groups, the tissues, then the systemic one. */
    private val channels = groups + tissues + 1
    private val windowH = params.double("readiness.window_h")
    private val sysScale = params.double("readiness.sys_scale")
    private val tissueRef = params.double("readiness.tissue_ref")
    private val fRef: DoubleArray

    /** The distinct time constants, and which one each channel decays with. */
    private val taus: DoubleArray
    private val tauOf: IntArray

    init {
        val f = params.table("readiness.f_ref")
        fRef = DoubleArray(groups) { f.getValue(Groups.CANONICAL[it]) }
        val tauH = params.table("readiness.tau_h")
        val kappa = params.table("readiness.kappa_default")
        val tissueTau = params.double("readiness.tissue_tau_h")
        val sysTau = params.double("readiness.sys_tau_h")
        val all = DoubleArray(channels) { c ->
            when {
                c < groups -> tauH.getValue(Groups.CANONICAL[c]).let { it * kappa.getValue("t" + it.toInt()) }
                c < groups + tissues -> tissueTau
                else -> sysTau
            }
        }
        taus = all.distinct().toDoubleArray()
        tauOf = IntArray(channels) { c -> taus.indexOfFirst { it == all[c] } }
    }

    /** The base doses inside the window at [t]: the sum of those before [planFrom], and the terms of each later one. */
    inner class At(val t: Instant) {
        val ms: Long = t.toEpochMilli()
        val head = DoubleArray(channels)
        val tail = ArrayList<Dose>()
        val tailTerms = ArrayList<DoubleArray>()

        init {
            for (d in base) {
                val h = Week.elapsedHours(d.t, t)
                if (!(h >= 0.0 && h <= windowH)) continue
                val terms = DoubleArray(channels) { c ->
                    val x = when {
                        c < groups -> d.fat[Groups.CANONICAL[c]] ?: 0.0
                        c < groups + tissues -> d.tissue[Groups.TISSUES[c - groups]] ?: 0.0
                        else -> d.sys
                    }
                    if (x == 0.0) 0.0 else x * Det.exp(-h / taus[tauOf[c]])
                }
                if (d.t.isBefore(planFrom)) for (c in 0 until channels) head[c] += terms[c] else { tail += d; tailTerms += terms }
            }
        }
    }

    private val sum = DoubleArray(channels)
    private val decay = DoubleArray(taus.size)
    private var order = arrayOfNulls<PlanDose>(8)

    /** Readiness at [at] over the base doses and the first [count] of [doses]; [withTissues] also fills `tissueR`. */
    fun evaluate(at: At, doses: Array<PlanDose?>, count: Int, withTissues: Boolean): PlanReadiness {
        at.head.copyInto(sum)
        sort(doses, count)
        var j = 0
        for (i in 0 until count) {
            val d = order[i]!!
            while (j < at.tail.size && before(at.tail[j], d)) add(at.tailTerms[j++])
            val h = (at.ms - d.ms) / Week.MS_PER_HOUR
            if (!(h >= 0.0 && h <= windowH)) continue
            for (k in taus.indices) decay[k] = Det.exp(-h / taus[k])
            for (c in 0 until groups) if (d.fat[c] != 0.0) sum[c] += d.fat[c] * decay[tauOf[c]]
            if (withTissues) for (c in 0 until tissues) if (d.tissue[c] != 0.0) sum[groups + c] += d.tissue[c] * decay[tauOf[groups + c]]
            sum[channels - 1] += d.sys * decay[tauOf[channels - 1]]
        }
        while (j < at.tail.size) add(at.tailTerms[j++])
        return PlanReadiness(
            r = DoubleArray(groups) { Grid.ratio((1.0 - sum[it] / fRef[it]).coerceIn(0.0, 1.0)) },
            g = Grid.ratio((1.0 - sysScale * sum[channels - 1]).coerceIn(0.0, 1.0)),
            tissueR = if (withTissues) DoubleArray(tissues) { Grid.ratio((1.0 - sum[groups + it] / tissueRef).coerceIn(0.0, 1.0)) } else null,
        )
    }

    private fun add(terms: DoubleArray) {
        for (c in 0 until channels) sum[c] += terms[c]
    }

    private fun before(a: Dose, b: PlanDose): Boolean = a.t.compareTo(b.t).let { if (it != 0) it < 0 else a.id <= b.id }

    /** [doses] in time order (then id) into [order]; a plan holds a handful, nearly always sorted already. */
    private fun sort(doses: Array<PlanDose?>, count: Int) {
        if (order.size < count) order = arrayOfNulls(count * 2)
        for (i in 0 until count) {
            val d = doses[i]!!
            var k = i
            while (k > 0 && order[k - 1]!!.let { o -> o.t > d.t || (o.t == d.t && o.id > d.id) }) { order[k] = order[k - 1]; k-- }
            order[k] = d
        }
    }
}
