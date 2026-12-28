package dev.fitnessapp.algo.planning.weekplan

import dev.fitnessapp.algo.planning.allocator.Allocation
import dev.fitnessapp.algo.planning.today.TodayOptions
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The answers to [GeneratedWeeks] as they are kept in `fixtures/golden/planner/generated-weeks.json`: a few readable
 * fields per week, and a digest of everything the app reads of a plan, Today's options and an allocation. The fields
 * are named one by one, so that a new field in a data class does not change the file.
 */
object PlannerGolden {
    private const val WEEKS = 120
    private const val PLANS = 1500
    private const val ALLOCATIONS = 25

    fun build(): JsonObject = buildJsonObject {
        put("weeks", buildJsonArray { for (n in 0 until WEEKS) add(week(n)) })
        put("allocations", buildJsonObject { for (n in 0 until WEEKS) put(n.toString(), GeneratedWeeks.digest(GeneratedWeeks.allocations(n, ALLOCATIONS).map { text(it) })) })
    }

    private fun week(n: Int): JsonObject {
        val solved = runCatching { GeneratedWeeks.solve(n, PLANS) }
        return buildJsonObject {
            put("week", n)
            solved.onSuccess { (plan, today) ->
                put("j", plan.j.toString())
                put("evaluated", plan.evaluated)
                put("in_band", plan.band.candidatesInBand)
                put("best", plan.top.firstOrNull()?.choices.orEmpty())
                put("today", buildJsonObject { today.options.forEach { put(it.optionId, JsonPrimitive(it.score.toString())) } })
                put("digest", GeneratedWeeks.digest(text(plan) + text(today)))
            }.onFailure { put("error", it.message.orEmpty()) }
        }
    }

    private fun text(a: Allocation): String = listOf(
        a.type, a.addOn, a.label, a.feasible, a.infeasibleReason, a.alloc, a.normal, a.direct, a.credit, a.setFactor, a.rirOffset, a.rirTarget, a.estMinutes,
        a.normalMinutes, a.predictedTags, a.dropped.map { it.group + ":" + it.reason }, a.vhyp, a.dose?.let { listOf(it.id, it.t, it.fat, it.tissue, it.sys) },
    ).joinToString("|")

    private fun text(w: WeekPlan): List<String> = listOf(w.planId, w.recommendedN, w.j, w.terms, w.evaluated, w.kMax, w.kMaxReduced).map { it.toString() } +
        with(w.band) { "$jStar $tieBand $candidatesInBand $tieKeyUsed" } +
        w.top.map { "${it.j} ${it.terms} ${it.choices}" } +
        w.projected.map { (g, p) -> "$g ${p.done} ${p.committed} ${p.plannedGeneral} ${p.end} ${p.target} ${p.targetEffective}" } +
        w.warnings.map { "${it.code} ${it.params}" } +
        w.planDoses.map { "${it.id} ${it.t} ${it.fat} ${it.tissue} ${it.sys}" } +
        w.days.flatMap { d ->
            listOf("${d.date} ${d.status} ${d.restReason?.code} ${d.restReason?.params} ${d.allowedFamilies} ${d.lightPullOnly} ${d.slotStart} ${d.slotBudgetMin}") +
                d.items.map { "${it.key} ${it.kind} ${it.slot} ${it.type} ${it.label} ${it.start} ${it.end} ${it.estMinutes} ${it.direct} ${it.credit} ${it.rirOffset} ${it.vhyp}" + it.reason?.let { r -> " ${r.code} ${r.params}" }.orEmpty() }
        }

    private fun text(t: TodayOptions): List<String> =
        listOf("${t.date} ${t.budgetMin} ${t.budgetSource} ${t.verdict} ${t.primaryOptionId} ${t.weekPlanId}") +
            t.options.map { o ->
                "${o.optionId} ${o.sessionType} ${o.label} ${o.score} ${o.dJ} ${o.estMinutes} ${o.direct} ${o.credit} ${o.addon} ${o.laterTypes} " +
                    o.reasons.joinToString { "${it.code} ${it.cls} ${it.params} ${it.weight}" }
            } +
            t.restReasons.map { "${it.code} ${it.params}" } + t.excluded.map { "${it.subject} ${it.reasonCode} ${it.cls} ${it.params}" } + text(t.weekPlan)
}
