package dev.fitnessapp.algo.planning.allocator

import dev.fitnessapp.algo.accounting.readiness.Dose
import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.det.Grid
import dev.fitnessapp.algo.core.params.DeclaresParams
import dev.fitnessapp.algo.core.params.ParamSpec
import dev.fitnessapp.algo.core.params.ParamType
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.core.registry.ModuleRef
import dev.fitnessapp.algo.core.registry.ModuleRegistry
import dev.fitnessapp.algo.planning.SessionTagRule
import dev.fitnessapp.algo.selection.time.TimeModel
import dev.fitnessapp.algo.targets.GroupTargets
import dev.fitnessapp.algo.targets.Reentry
import dev.fitnessapp.algo.targets.Transform
import dev.fitnessapp.algo.targets.WeeklyTargets
import java.time.Instant
import java.util.TreeMap

/** The candidate session types of ALGORITHMS_PLANNING 0.3, in the fixed tie order. */
enum class SessionType(val code: String, val families: List<String>) {
    LEGS("LEGS", listOf("LEGS")),
    PUSH("PUSH", listOf("PUSH")),
    PULL("PULL", listOf("PULL")),
    PUSH_LEGS("PUSH+LEGS", listOf("PUSH", "LEGS")),
    PULL_LEGS("PULL+LEGS", listOf("PULL", "LEGS")),
    UPPER("UPPER", listOf("PUSH", "PULL")),
    FULL("FULL", listOf("PUSH", "PULL", "LEGS")),
    CORE("CORE", listOf("CORE"));

    companion object {
        fun of(code: String): SessionType = requireNotNull(entries.firstOrNull { it.code == code }) { "unknown session type $code" }

        /** The type of a user's own mix of [families] (D166): core counts only alone, since every other type carries it. */
        fun ofFamilies(families: Set<String>): SessionType {
            val main = (families - "CORE").ifEmpty { setOf("CORE") }
            return requireNotNull(entries.firstOrNull { it.families.toSet() == main }) { "unknown families $families" }
        }
    }
}

/**
 * An add-on block after a challenge session (C34, the contract's `addOnSlot`): its family (LEGS, PUSH or CORE, or two
 * joined by `+` such as `PUSH+LEGS` when the user picks a combined add-on, D62), the groups its allowed patterns can
 * train directly ([allowedGroups], from `Elig.groupAvailability` with the slot filter), the forbidden groups, the set
 * cap and the RIR floor.
 */
data class AddOnSlot(
    val family: String,
    val allowedGroups: Set<String>,
    val forbidGroups: Set<String> = emptySet(),
    val maxSets: Double? = null,
    val minRir: Int? = null,
) {
    val families: List<String> get() = family.split('+')
}

/**
 * The inputs of one allocation (7.2). [vBefore] is the Vhyp accounted before this session (done, committed challenge
 * coverage and earlier sessions of the plan); [opp] the standalone general sessions of the plan from this one on whose
 * type includes the group; [readiness] `R_g` at [start]; [available] ELIG-1's group availability under the day's
 * constraints; [forbiddenGroups] the hard-window groups and the covered groups; [forbiddenSessionTags] the gap rule,
 * hard-window session tags and the safety state's forbidden session tags. [pick] holds the families the user chose
 * themself for a custom session (D166; [type] is then `SessionType.ofFamilies(pick)`), empty for every other session.
 */
data class AllocInput(
    val type: SessionType,
    val start: Instant,
    val budgetMin: Double,
    val vBefore: Map<String, Double>,
    val opp: Map<String, Int>,
    val readiness: Map<String, Double>,
    val targets: WeeklyTargets,
    val available: Map<String, Boolean>,
    val forbiddenGroups: Set<String> = emptySet(),
    val forbiddenSessionTags: Set<String> = emptySet(),
    val tagRules: List<SessionTagRule> = emptyList(),
    val addOn: AddOnSlot? = null,
    val qBase: Double = 2.0,
    /** The id of the projected readiness dose (7.6). */
    val doseId: String = "alloc",
    val pick: Set<String> = emptySet(),
)

/** A group the allocator left out, with its reason code (0.6). */
data class Dropped(val group: String, val reason: String)

/** `Allocation` of 7.3. Maps are keyed in canonical order and hold only non-zero entries. */
data class Allocation(
    val type: SessionType,
    val addOn: Boolean,
    val label: String,
    val feasible: Boolean,
    val infeasibleReason: String?,
    val alloc: Map<String, Double>,
    val normal: Map<String, Double>,
    val direct: Map<String, Double>,
    val credit: Map<String, Double>,
    val setFactor: Map<String, Double>,
    val rirOffset: Map<String, Int>,
    /** The add-on's RIR floor applied on top of the transforms: `max(q_base + offset, slot.minRir)` per group. */
    val rirTarget: Map<String, Double>,
    val estMinutes: Double,
    val normalMinutes: Double,
    val predictedTags: List<String>,
    val dropped: List<Dropped>,
    /** The projected Vhyp per group (7.6), what the planner adds to `Vbefore` of later sessions. */
    val vhyp: Map<String, Double>,
    val dose: Dose?,
)

/**
 * `allocator@1.2.0` SessionDoseAllocator.v1 (ALGORITHMS_PLANNING 7): how many fractional sets each group of one
 * candidate session gets, from the remaining weekly targets, readiness, the per-session caps, the day's windows and
 * gap-rule tag limits, the time budget (TIME-1's dose estimator) and this week's transforms. Cheap by design: no
 * exercise is chosen here (SEL-1 does that with [Allocation.credit] as its targets).
 *
 * A user's own mix ([AllocInput.pick], 7.10, D166) trains every picked family: each group of it that [pickTargets] keeps
 * gets at least the minimum touch of an improve group, whatever its weekly target, its recovery or the challenge's
 * coverage say, and the time fit keeps the main group of every picked family. Without a pick nothing changes.
 */
object Allocator : DeclaresParams {
    val ref: ModuleRef = ModuleRegistry.ref("allocator")

    override val paramSpecs: List<ParamSpec> = listOf(
        ParamSpec.table("allocator.indirect", "[ratio, share] (by source:target group)", 0.0, 1.0),
        ParamSpec.table("allocator.min_total", "FS (by session kind)", 1.0, 5.0),
        ParamSpec("allocator.primary_order", ParamType.ENUM_ARRAY, "group ids", enumValues = Groups.CANONICAL),
        ParamSpec.table("allocator.sys_rate", "systemic weight per direct FS (by group)", 0.0, 1.5),
        ParamSpec.table("allocator.tissue_rate", "tissue weight per direct FS (by group:tissue)", 0.0, 1.0),
    )

    internal val TAG_CAPPED = setOf("pull_heavy", "elbow_flexor_heavy")

    /** The indirect-credit table (7.4): source -> list of (target, ratio · share), sources and targets in canonical order. */
    fun indirectTable(params: ParamView): Map<String, List<Pair<String, Double>>> {
        val t = params.tableArrays("allocator.indirect")
        val out = TreeMap<String, List<Pair<String, Double>>>()
        for (src in Groups.CANONICAL) {
            val row = Groups.CANONICAL.mapNotNull { tgt -> t["$src:$tgt"]?.let { tgt to it[0] * it[1] } }
            if (row.isNotEmpty()) out[src] = row
        }
        return out
    }

    /** The groups of the picked families, in canonical order. */
    fun pickedGroups(pick: Set<String>): List<String> =
        if (pick.isEmpty()) emptyList() else Groups.CANONICAL.filter { Groups.familyOf(it) in pick }

    /**
     * This week's targets as a user's own mix reads them (7.10, D166): a group the challenge covers counts by its goal,
     * and a family without any goal is trained as maintain (the user asked for it); a skip group next to groups with a
     * goal stays out. Lifted groups have no weekly target of their own (`t` 0), so they get the minimum touch.
     */
    fun pickTargets(targets: WeeklyTargets, pick: Set<String>, params: ParamView): WeeklyTargets {
        if (pick.isEmpty()) return targets
        fun wanted(goal: String?) = goal == "improve" || goal == "maintain"
        val out = LinkedHashMap(targets.groups)
        for (g in pickedGroups(pick)) {
            val gt = targets.groups[g]
            val familyWanted = Groups.FAMILIES.getValue(Groups.familyOf(g)).any { wanted(targets.groups[it]?.goal) }
            val goal = if (wanted(gt?.goal)) gt!!.goal else if (familyWanted) "skip" else "maintain"
            if (gt != null && gt.status == goal) continue
            if (goal == "skip") {
                if (gt != null) out[g] = gt.copy(status = "skip")
                continue
            }
            val focus = gt?.focus ?: false
            val reentry = gt?.reentry ?: Reentry(false, 0)
            val deload = targets.deload
            val again = targets.reentryTransform
            out[g] = GroupTargets(
                goal = goal, focus = focus, status = goal, t = 0.0, targetEffective = 0.0, mrv = params.table("targets.mrv").getValue(g),
                capS = params.table("targets.cap_s").getValue(goal), minTouch = params.table("targets.min_touch").getValue(goal), freqTarget = 0,
                w = params.table("targets.w").getValue(if (focus && goal == "improve") "focus" else goal), coveredByChallenge = false, metByChallenge = false,
                conflictNote = null, reentry = reentry,
                transform = when {
                    deload.active && reentry.active -> Transform(minOf(deload.setFactor, again.setFactor), maxOf(deload.rirOffset, again.rirOffset))
                    deload.active -> Transform(deload.setFactor, deload.rirOffset)
                    reentry.active -> again
                    else -> null
                },
                intensityCheck = null, intensitySetId = null,
            )
        }
        return targets.copy(groups = out)
    }

    /** One allocation; [AllocModel] does the arithmetic of 7.4 and 7.6. */
    fun allocate(request: AllocInput, params: ParamView): Allocation {
        val input = if (request.pick.isEmpty()) request else request.copy(targets = pickTargets(request.targets, request.pick, params))
        val model = AllocModel(input.targets, input.qBase, input.tagRules, params)
        val shape = model.Shape(input.type, input.available, input.forbiddenGroups, input.forbiddenSessionTags, input.addOn, input.pick)
        val n = Groups.CANONICAL.size
        val v = DoubleArray(n) { input.vBefore[Groups.CANONICAL[it]] ?: 0.0 }
        val opp = IntArray(n) { input.opp[Groups.CANONICAL[it]] ?: 1 }
        val r = DoubleArray(n) { input.readiness[Groups.CANONICAL[it]] ?: 1.0 }
        val addon = input.addOn != null
        val feasible = model.run(shape, v, opp, r, input.budgetMin)
        val dropped = ArrayList<Dropped>()
        for (i in 0 until n) model.dropped[i]?.let { dropped += Dropped(Groups.CANONICAL[i], it) }
        val wanted = keyed { if (model.wanted[it] > 0.0) Grid.ratio(model.wanted[it]) else null }
        if (model.reason != "TIME_SHORT") {
            keyed { if (model.beforeFit[it] && model.normal[it] <= 0.0) 0.0 else null }.keys.forEach { dropped += Dropped(it, "TIME_SHORT") }
        }
        if (!feasible) return Allocation(
            input.type, addon, label(emptyMap(), addon), false, model.reason, wanted, emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap(),
            0.0, 0.0, emptyList(), dropped, emptyMap(), null,
        )
        val direct = keyed { if (model.direct[it] > 0.0) model.direct[it] else null }
        val fat = model.fat(shape)
        val tissue = model.tissue(shape)
        val tissues = TreeMap<String, Double>()
        Groups.TISSUES.forEachIndexed { i, k -> if (tissue[i] > 0.0) tissues[k] = tissue[i] }
        return Allocation(
            input.type, addon, label(direct, addon, core = "CORE" in input.pick), true, null, wanted,
            normal = grid(keyed { if (model.normal[it] > 0.0) model.normal[it] else null }),
            direct = grid(direct),
            credit = keyed { if (model.credit[it] >= 0.0) model.credit[it] else null },
            setFactor = keyed { if (model.normal[it] > 0.0) model.setFactor[it] else null },
            rirOffset = keyed { if (model.normal[it] > 0.0) model.rirOffset[it] else null },
            rirTarget = keyed { if (model.direct[it] > 0.0) shape.q[it] else null },
            estMinutes = TimeModel.minutes(model.estS), normalMinutes = TimeModel.minutes(TimeModel.DoseModel(params).estDose(model.normal, !addon)),
            predictedTags = input.tagRules.filter { model.reached(it) }.map { it.tag }, dropped = dropped,
            vhyp = keyed { if (model.credit[it] >= 0.0) model.vhyp[it] else null },
            dose = Dose(input.doseId, input.start.plusMillis(model.doseMs()), keyed { if (model.credit[it] >= 0.0) fat[it] else null }, tissues, model.sys()),
        )
    }

    /** A map over the groups for which [f] (by canonical index) has a value. */
    private fun <T : Any> keyed(f: (Int) -> T?): TreeMap<String, T> {
        val out = TreeMap<String, T>()
        for (i in Groups.CANONICAL.indices) f(i)?.let { out[Groups.CANONICAL[i]] = it }
        return out
    }

    /** The session label of 7.5 from the groups that receive direct FS; [core] also names core the user picked (D166). */
    fun label(direct: Map<String, Double>, addon: Boolean, core: Boolean = false): String {
        val groups = direct.filterValues { it > 0.0 }.keys
        val words = ArrayList<String>()
        if (groups.any { it in Groups.FAMILIES.getValue("LEGS") }) words += "legs"
        if (groups.any { it in Groups.FAMILIES.getValue("PUSH") }) words += "push"
        val pull = groups.filter { it in Groups.FAMILIES.getValue("PULL") }.toSet()
        if (pull.isNotEmpty()) words += when {
            pull.all { it == "rear_delts" } -> "rear delts"
            pull.all { it == "rear_delts" || it == "upper_back" } -> "upper back"
            else -> "pull"
        }
        if (if (core) groups.any { it in Groups.FAMILIES.getValue("CORE") } else words.isEmpty() && groups.isNotEmpty()) words += "core"
        val text = words.joinToString(" + ").replaceFirstChar { it.uppercaseChar() }
        return if (addon) "$text add-on" else text
    }

    private fun grid(m: Map<String, Double>): Map<String, Double> = m.filterValues { it > 0.0 }.mapValuesTo(TreeMap()) { Grid.ratio(it.value) }

    internal fun round6(x: Double): Double = kotlin.math.round(x * 1e6) / 1e6
}
