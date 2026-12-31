package dev.fitnessapp.algo.pipeline

import dev.fitnessapp.algo.challenge.materialize.ChallengeTime
import dev.fitnessapp.algo.challenge.materialize.SessionPlan
import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.det.Grid
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.planning.allocator.Allocation
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.planning.together.BlockItem
import dev.fitnessapp.algo.planning.together.Need
import dev.fitnessapp.algo.planning.together.TogetherSide
import dev.fitnessapp.algo.selection.catalog.Catalog
import dev.fitnessapp.algo.selection.catalog.CatalogExercise
import dev.fitnessapp.algo.selection.elig.Elig
import dev.fitnessapp.algo.selection.injury.Injury
import dev.fitnessapp.algo.selection.select.Select
import dev.fitnessapp.algo.selection.select.SelectInput
import dev.fitnessapp.algo.selection.time.TimeModel
import java.util.TreeMap

/**
 * What a phone knows about its own user for one visit (ALGORITHMS_PLANNING 27.2). [requests] are the user's general
 * sessions of every type at the visit's start and length, as for a session alone; [block] is the challenge session when
 * it stays, with [addOns] the add-on requests after it. [known] holds the bundled exercises (the other phone does not
 * know the user's own ones) and [done] the exercises the user has logged before. [wish] and [planned] are families
 * ("LEGS", "PUSH", "PULL", "CORE"): what the user asked for, and what their week plan has that day.
 */
data class SideInput(
    val requests: Map<SessionType, BuildRequest>,
    val known: Set<String>,
    val done: Set<String>,
    val wish: Set<String> = emptySet(),
    val planned: Set<String> = emptySet(),
    val block: List<BlockItem> = emptyList(),
    val addOns: Map<SessionType, BuildRequest> = emptyMap(),
)

/**
 * Makes a person's [TogetherSide] on their own phone (27.2), so that every rule about that person is applied where the
 * facts are. What leaves the phone is the result: which exercises are possible, how well they suit, and what each kind
 * of session still needs; never why.
 */
object TogetherSides {
    fun side(input: SideInput, catalog: Catalog, params: ParamView): TogetherSide {
        val any = input.requests.values.first()
        val wished = Groups.CANONICAL.filter { Groups.familyOf(it) in input.wish }.toSet()
        val asked = if (wished.isEmpty()) input.requests else input.requests.mapValues { topUp(it.value, wished) }
        // Someone whose week is as good as done still agreed to a whole visit (27.2): then every group with a goal is due.
        val fill = params.double("together.fill") * any.budgetMin
        val first = prepare(asked, catalog, params)
        val whole = if (first.values.any { it.allocation.estMinutes >= fill }) first else prepare(asked.mapValues { topUp(it.value, Groups.CANONICAL.toSet()) }, catalog, params)
        val general = lean(whole, input.wish, params)
        val addOns = if (input.block.isEmpty()) emptyMap() else lean(prepare(input.addOns, catalog, params), input.wish, params)

        val norm = maxOf(params.double("together.norm_min"), general.values.maxOfOrNull { potential(it) } ?: 0.0)
        val rules = Rules(input, any, catalog, params)
        // What is planned here: the visit itself, or the add-on after the challenge session that stays.
        val open = if (input.block.isEmpty()) general else addOns
        val pool = TreeMap<String, CatalogExercise>()
        for (n in open.values) for (e in n.input.pool) if (e.slug !in n.input.unlocked && rules.usable(e)) pool[e.slug] = e
        val unlocked = open.mapValues { (_, n) -> n.input.pool.filter { it.slug in n.input.unlocked && rules.usable(it) } }
        val possible = pool.keys + unlocked.values.flatten().map { it.slug }
        val needs = open.mapValues { (t, n) ->
            val mine = unlocked.getValue(t).map { it.slug }.toSortedSet()
            Need(
                target = n.input.target.filterValues { it > 0.0 }.toSortedMap(), unlocked = mine, mult = Grid.ratio(n.input.mult),
                only = if (input.block.isEmpty()) null else n.input.pool.map { it.slug }.filter { it in pool || it in mine }.toSortedSet(), maxSets = n.input.maxSets,
                minutes = if (input.block.isEmpty()) null else Grid.ratio(n.request.budgetMin),
            )
        }
        val ref = open.values.firstOrNull()
        return TogetherSide(
            catalogVersion = catalog.doc.catalogVersion,
            goals = ref?.input?.goals.orEmpty().toSortedMap(), capS = ref?.input?.capS.orEmpty().toSortedMap(), focus = ref?.input?.focus.orEmpty().toSortedSet(),
            pool = pool.keys.toSortedSet(), norm = Grid.ratio(norm), own = Grid.ratio(own(general, norm, input.wish, rules, catalog, params)),
            restRatio = Grid.ratio(params.double("time.rest_ratio")), transitionS = Grid.ratio(params.double("time.transition_s")),
            needs = if (input.block.isEmpty()) needs else emptyMap(), addOns = if (input.block.isEmpty()) emptyMap() else needs,
            suits = (pool.values + unlocked.values.flatten()).distinctBy { it.slug }.associate { it.slug to rules.suits(it) }.filterValues { it != 1.0 }.toSortedMap(),
            // Only what is possible that day: another regular exercise would tell that something keeps it out.
            regular = (any.history + any.anchors).filter { it in possible }.toSortedSet(),
            tags = ref?.request?.forbiddenSessionTags.orEmpty().toSortedSet(), tagRules = ref?.request?.tagRules.orEmpty(),
            wish = input.wish.toSortedSet(), planned = input.planned.toSortedSet(), block = input.block,
        )
    }

    /** The items of a challenge session as the block that stays (27.5): TIME-1's seconds at the owner's pace. */
    fun block(plan: SessionPlan, catalog: Catalog, params: ParamView): List<BlockItem> {
        val items = plan.items.associateBy { it.key }
        return ChallengeTime.items(plan, catalog).map { t ->
            val item = items.getValue(t.key)
            val slug = item.catalogSlug?.takeIf { catalog.exercise(it) != null }
            BlockItem(
                t.key, slug, if (slug == null) item.name["en"] ?: item.name.values.firstOrNull() else null, t.sets, TimeModel.exerciseSeconds(t, params),
                workS = Grid.s(TimeModel.work(t, params)), restS = Grid.s(t.restS * params.double("time.rest_ratio")), warmup = item.role == "warmup",
            )
        }
    }

    private class Prepared(val allocation: Allocation, val input: SelectInput, val request: BuildRequest)

    /** The types that can train something, with what SEL-1 would read for each. */
    private fun prepare(requests: Map<SessionType, BuildRequest>, catalog: Catalog, params: ParamView): Map<SessionType, Prepared> {
        val out = TreeMap<SessionType, Prepared>()
        for (t in SessionType.entries) {
            val r = requests[t] ?: continue
            val (alloc, input) = Building.selectInput(r, catalog, params)
            input.getOrNull()?.let { out[t] = Prepared(alloc, it, r) }
        }
        return out
    }

    /** What a session could be worth at most: its needed sets at the weights of their goals. */
    private fun potential(n: Prepared): Double = n.input.target.entries.sumOf { (g, c) -> (n.request.targets.groups[g]?.w ?: 0.0) * c }

    /**
     * [needs] leaning to the wish (27.2): of the need in parts this person did not ask for, only the share
     * `together.unasked` counts. Core goes with every session. Without a wish, or when nothing in the wished parts can be
     * trained, everything counts in full.
     */
    private fun lean(needs: Map<SessionType, Prepared>, wish: Set<String>, params: ParamView): Map<SessionType, Prepared> {
        val asked = wish - "CORE"
        if (asked.isEmpty() || needs.values.none { n -> n.input.target.any { (g, t) -> t > 0.0 && Groups.familyOf(g) in asked } }) return needs
        val share = params.double("together.unasked")
        return needs.mapValues { (_, n) ->
            val target = n.input.target.mapValues { (g, t) -> if (Groups.familyOf(g).let { it in asked || it == "CORE" }) t else Grid.ratio(share * t) }
            Prepared(n.allocation, n.input.copy(target = target), n.request)
        }
    }

    /**
     * [r] with each of [groups] that has a goal still due for at least its minimum touch (`targets.min_touch`) within its
     * weekly maximum. Only the week's count moves: covered, protected, recovering and unavailable groups stay out, because
     * the allocator checks those apart from the target.
     */
    private fun topUp(r: BuildRequest, groups: Set<String>): BuildRequest = r.copy(
        vBefore = r.vBefore.mapValues { (g, v) ->
            val gt = r.targets.groups[g]
            if (g !in groups || gt == null || gt.status !in GOALS || v + gt.minTouch > gt.mrv) v else minOf(v, maxOf(0.0, gt.t - gt.minTouch))
        },
        opp = r.opp.mapValues { (g, n) -> if (g in groups) 1 else n },
    )

    /**
     * The value of this person's best session alone, on the shared scale: the builds of the most promising types, among
     * those that train nothing but the wish when there are any.
     */
    private fun own(needs: Map<SessionType, Prepared>, norm: Double, wish: Set<String>, rules: Rules, catalog: Catalog, params: ParamView): Double {
        val main = wish - "CORE"
        val fit = needs.values.filter { n -> main.isNotEmpty() && n.request.type.families.all { it in main } }
        return fit.ifEmpty { needs.values.toList() }.sortedWith(compareByDescending<Prepared> { potential(it) }.thenBy { it.request.type.ordinal })
            .take(params.int("together.lead_k")).maxOfOrNull { n ->
                val input = n.input.copy(pool = n.input.pool.filter { rules.usable(it) })
                val bySlug = input.pool.associateBy { it.slug }
                val built = Select.select(input, catalog, params).exercises
                Select.Search(input, catalog, params).j(built.map { Select.Pick(bySlug.getValue(it.slug), it.sets) }) / norm
            }?.coerceAtLeast(0.0) ?: 0.0
    }

    /** The rules of 27.2 about one person's exercises. */
    private class Rules(private val input: SideInput, private val r: BuildRequest, private val catalog: Catalog, private val params: ParamView) {
        private val joint = JointRules(input.known, input.done, r.readiness, r.forbiddenGroups, catalog, params)
        private val minSuit = params.double("together.min_suit")
        private val block = input.block.filterNot { it.warmup }.mapNotNull { it.slug }.toSet()

        /** What a joint plan may use: what [JointRules] allow, but not again what the challenge session trains. */
        fun usable(e: CatalogExercise): Boolean = e.slug !in block && joint.allow(e)

        /** PREF-1's multiplier, lowered by SEL-1's penalty for a joint with mild pain (18.2): one number without a reason. */
        fun suits(e: CatalogExercise): Double = Grid.ratio((r.prefM[e.slug] ?: 1.0) * maxOf(minSuit, 1.0 - Injury.jointPenaltyPerSet(e, r.elig.jointFlags, params)))
    }

    private val GOALS = setOf("improve", "maintain")
}

/**
 * What somebody may do for the sake of a friend, beyond ELIG-1 (27.2). Alone, SEL-1 has no reason to pick the exercises left
 * out here; doing the same as the friend would be one. So: no direct work on a muscle that is still recovering by [readiness],
 * none on one the challenge covers or protects ([kept]), and nothing with the bodyweight that is a compound or takes all of
 * it unless it is among the exercises [done] before, because it cannot be made lighter. And an exercise that is not among
 * the [known] ones, which every phone has, cannot be in a plan that both phones read.
 */
class JointRules(
    private val known: Set<String>, private val done: Set<String>, readiness: Map<String, Double>, private val kept: Set<String>, private val catalog: Catalog, params: ParamView,
) {
    private val direct = params.double("elig.avail_coeff")
    private val tired = params.double("readiness.r_exclude").let { min -> Groups.CANONICAL.filter { (readiness[it] ?: 1.0) < min } }

    fun allow(e: CatalogExercise): Boolean =
        e.slug in known && (e.slug in done || e.loadMode !in OWN_WEIGHT || e.mechanics != "compound" && e.bwFraction < 1.0) &&
            tired.none { catalog.groupCoeff(e, it) >= direct } && Elig.primaryGroup(e, catalog) !in kept

    private companion object {
        val OWN_WEIGHT = setOf("bodyweight", "bodyweight_plus_external")
    }
}
