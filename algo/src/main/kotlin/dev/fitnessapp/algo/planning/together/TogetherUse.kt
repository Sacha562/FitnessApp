package dev.fitnessapp.algo.planning.together

import dev.fitnessapp.algo.accounting.setcredit.CreditSet
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.selection.catalog.Catalog
import dev.fitnessapp.algo.selection.catalog.CatalogExercise
import dev.fitnessapp.algo.selection.pref.PrefTier
import dev.fitnessapp.algo.selection.substitute.SubInput
import dev.fitnessapp.algo.selection.substitute.Substitute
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

    /**
     * What to offer someone whose friend swapped the exercise both had, [SubInput.from], for [to]: the friend's new exercise
     * when this person may do it, else SUB-1's best substitute on the same station as the friend, else nothing. An exercise
     * they dislike is never offered (D171), and neither is one that is in their session already.
     */
    fun follow(to: String, input: SubInput, places: Places, catalog: Catalog, params: ParamView): CatalogExercise? {
        fun wanted(tier: PrefTier?) = tier != PrefTier.NEVER && tier != PrefTier.DISLIKE
        val same = input.pool.firstOrNull { it.slug == to && it.slug !in input.inSession && it.slug != input.from.slug && wanted(input.prefs[it.slug]?.tier) }
        if (same != null) return same
        val beside = Substitute.scored(input, catalog, params).firstOrNull { wanted(it.tier) && places.closeness(it.slug, to) == Closeness.STATION }
        return beside?.let { catalog.exercise(it.slug) }
    }

    private val HOLDS = setOf("isometric", "hang")
}
