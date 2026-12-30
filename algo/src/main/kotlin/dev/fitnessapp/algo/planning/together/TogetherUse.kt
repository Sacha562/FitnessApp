package dev.fitnessapp.algo.planning.together

import dev.fitnessapp.algo.accounting.setcredit.CreditSet
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.selection.catalog.Catalog
import java.time.Instant

/**
 * What a phone does with a joint plan for its own user (ALGORITHMS_PLANNING 27.9): it checks the plan before it is used,
 * because the other phone may have made it, and counts it in the user's week.
 */
object TogetherUse {
    /** Whether [lane] is a session that [side], the person's own current side, allows in a visit of [budgetMin] minutes. */
    fun fits(lane: TogetherLane, side: TogetherSide, budgetMin: Double, stations: Set<String>, catalog: Catalog, params: ParamView): Boolean =
        JointSearch(stations, catalog, params).allows(lane, side, budgetMin)

    /**
     * The working sets of [lane] as SetCredit inputs of the planned session [sessionId], which starts at [start]. The
     * items of a challenge session that stays are left out, because the challenge counts those itself (`Coverage`). Sets
     * are planned at the allocator's effort [qBase], and a hold counts as SEL-1 counts one: long and near its limit.
     */
    fun plannedSets(sessionId: String, lane: TogetherLane, start: Instant, catalog: Catalog, params: ParamView, qBase: Double = 2.0): List<CreditSet> =
        lane.steps.flatMapIndexed { i, s ->
            val e = s.slug?.takeIf { s.key == null }?.let { catalog.exercise(it) } ?: return@flatMapIndexed emptyList()
            val hold = e.contraction in HOLDS
            (1..s.sets).map { n ->
                CreditSet(
                    id = "$sessionId/$i/$n", sessionId = sessionId, exerciseSlug = e.slug, side = "both", setKind = "working", completed = true,
                    ts = start.plusMillis(Math.round(s.startS * 1000.0)), durationS = if (hold) params.double("setcredit.hold_min_s") else null,
                    felt = if (hold) "hard" else null, plannedRir = if (hold) null else qBase,
                )
            }
        }

    private val HOLDS = setOf("isometric", "hang")
}
