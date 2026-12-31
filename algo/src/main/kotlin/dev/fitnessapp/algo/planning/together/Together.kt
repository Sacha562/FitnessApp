package dev.fitnessapp.algo.planning.together

import dev.fitnessapp.algo.core.params.DeclaresParams
import dev.fitnessapp.algo.core.params.ParamSpec
import dev.fitnessapp.algo.core.params.ParamType
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.core.registry.ModuleRef
import dev.fitnessapp.algo.core.registry.ModuleRegistry
import dev.fitnessapp.algo.selection.catalog.Catalog

/**
 * `together@1.0.0` TOG-1 (ALGORITHMS_PLANNING 27, D171, D172): one plan for two people who train at the same time. Each
 * person's session is worth what SEL-1 says it is worth to them; on top of that the plan earns closeness, best when both
 * do the same exercise, then the same station, then equipment near each other. A challenge session that stays is never
 * changed: the other person's exercises are laid along it.
 *
 * The module only chooses from what each side brings ([TogetherSide]), and each side was made by that person's own phone
 * with every safety rule, preference and challenge limit applied. It can therefore never give someone an exercise their
 * own app would refuse. Pure and deterministic: both phones make the same plan from the same two sides.
 */
object Together : DeclaresParams {
    val ref: ModuleRef = ModuleRegistry.ref("together")

    override val paramSpecs: List<ParamSpec> = listOf(
        ParamSpec.integer("together.along_beam", "plans per minute", 1.0, 30.0),
        ParamSpec.integer("together.along_k", "exercises", 5.0, 60.0),
        ParamSpec.integer("together.along_station_k", "exercises per block item", 0.0, 20.0),
        ParamSpec.table("together.area", "area number (by equipment)", 1.0, 20.0),
        ParamSpec.integer("together.beam_width", "plans", 4.0, 50.0),
        ParamSpec.integer("together.bucket_s", "s", 15.0, 120.0),
        ParamSpec.table("together.closeness", "share of W (by closeness)", 0.0, 1.0),
        ParamSpec.number("together.fill", "ratio of the visit", 0.0, 1.0),
        ParamSpec.number("together.floor", "ratio of the best own session", 0.0, 1.0),
        ParamSpec.integer("together.group_k", "exercises per group", 0.0, 5.0),
        ParamSpec.table("together.k", "pairs (by closeness)", 0.0, 60.0),
        ParamSpec.integer("together.lead_k", "plans per type, and types", 1.0, 8.0),
        ParamSpec.integer("together.max_wait_s", "s", 0.0, 600.0),
        ParamSpec.table("together.min_gain", "ratio of the best single (by search)", 0.0, 1.0),
        ParamSpec.number("together.min_suit", "multiplier", 0.0, 1.0),
        ParamSpec.integer("together.min_tail_s", "s", 60.0, 600.0),
        ParamSpec.number("together.norm_min", "J", 1.0, 20.0),
        ParamSpec("together.plate_equipment", ParamType.ENUM_ARRAY, "equipment keys"),
        ParamSpec.integer("together.setup_ref_s", "s", 0.0, 300.0),
        ParamSpec("together.side_by_side", ParamType.ENUM_ARRAY, "equipment keys"),
        ParamSpec.table("together.swap_s", "s (by change-over)", 0.0, 120.0),
        ParamSpec.number("together.tune_eps", "score", 0.0, 0.1),
        ParamSpec.number("together.unasked", "share of the need", 0.0, 1.0),
        ParamSpec.number("together.vote_share", "share of the sets", 0.1, 1.0),
        ParamSpec.number("together.w", "score at full closeness", 0.0, 10.0),
        ParamSpec.number("together.w_chain", "score per chained exercise", 0.0, 0.5),
        ParamSpec.number("together.w_floor", "score per share below the floor", 0.0, 20.0),
        ParamSpec.number("together.w_idle", "score per share of the visit", 0.0, 2.0),
        ParamSpec.table("together.w_order", "score (by rule)", 0.0, 0.5),
        ParamSpec.number("together.w_planned", "score per part", 0.0, 1.0),
        ParamSpec.number("together.w_vote", "score of a wish", 0.0, 2.0),
    )

    /**
     * The best plan for [a] and [b] in a visit of [budgetMin] minutes, or null when nothing useful can be trained
     * together. [stations] holds the equipment keys of category `station`. Who is named first makes no difference: ties in
     * the search go to the first person, so it always gets the two in the same order.
     */
    fun plan(a: TogetherSide, b: TogetherSide, budgetMin: Double, stations: Set<String>, catalog: Catalog, params: ParamView): TogetherPlan? {
        if (TogetherJson.encode(b).toString() < TogetherJson.encode(a).toString()) return plan(b, a, budgetMin, stations, catalog, params)?.let { it.copy(a = it.b, b = it.a) }
        val search = JointSearch(stations, catalog, params)
        return if (a.block.isEmpty() && b.block.isEmpty()) search.bothFree(a, b, budgetMin) else search.withBlock(a, b, budgetMin)
    }
}
