package dev.fitnessapp.algo.planning.weekplan

import dev.fitnessapp.algo.accounting.readiness.Dose
import dev.fitnessapp.algo.challenge.contract.ContractWindow
import dev.fitnessapp.algo.challenge.contract.GapRule
import dev.fitnessapp.algo.challenge.plan.BlockedDay
import dev.fitnessapp.algo.challenge.plan.Interval
import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.core.det.Grid
import dev.fitnessapp.algo.core.det.Sha256Hex
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.planning.SessionTagRule
import dev.fitnessapp.algo.planning.allocator.AddOnSlot
import dev.fitnessapp.algo.planning.allocator.AllocInput
import dev.fitnessapp.algo.planning.allocator.Allocation
import dev.fitnessapp.algo.planning.allocator.Allocator
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.planning.today.TodayInput
import dev.fitnessapp.algo.planning.today.TodayOptions
import dev.fitnessapp.algo.planning.today.TodayRecommender
import dev.fitnessapp.algo.targets.Reentry
import dev.fitnessapp.algo.targets.Targets
import dev.fitnessapp.algo.targets.TargetsInput
import dev.fitnessapp.algo.targets.Transform
import dev.fitnessapp.algo.targets.runs.Run
import dev.fitnessapp.algo.testing.TestParams
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.util.TreeMap

/**
 * Planner weeks made from a number: every kind of input the planner reads (challenge sessions with add-ons, tests, rest
 * and gap days, hard and penalty windows, planned and logged gym sessions, runs, other goals, deload and re-entry weeks,
 * the previous plan, a start in mid-week), in combinations the worked examples do not have. The same number always
 * gives the same week.
 */
object GeneratedWeeks {
    /** A linear congruential generator: `:algo` tests stay reproducible on every runtime. */
    private class Rng(seed: Int) {
        private var s = seed * 6364136223846793005L + 1442695040888963407L
        fun int(n: Int): Int {
            s = s * 6364136223846793005L + 1442695040888963407L
            return ((s ushr 33) % n).toInt()
        }
        fun chance(percent: Int) = int(100) < percent
        fun real(from: Double, to: Double) = from + (to - from) * int(10_001) / 10_000.0
        fun <T> of(l: List<T>): T = l[int(l.size)]
    }

    private val TAG_RULES = listOf(
        SessionTagRule("elbow_flexor_heavy", listOf("biceps"), 3.0, orJointStress = mapOf("elbow_medial" to 2)),
        SessionTagRule("grip_heavy", emptyList(), 2.0, minGripDemand = 2),
        SessionTagRule("pull_heavy", listOf("lats", "upper_back"), 4.0),
    )
    private val GAP_TAGS = listOf("pull_heavy", "grip_heavy", "elbow_flexor_heavy")

    /** Week [n]; [maxPlans] bounds its size by taking visits away. */
    fun week(n: Int, params: ParamView, maxPlans: Int): WeekPlanInput {
        val x = Rng(n)
        val zone = PlannerWeeks.zone
        val monday = x.of(listOf(LocalDate.of(2026, 10, 5), LocalDate.of(2026, 10, 19), LocalDate.of(2026, 12, 28), LocalDate.of(2027, 3, 22)))
        fun at(d: Int, t: LocalTime) = Week.atLocal(monday.plusDays(d.toLong()), t, zone)
        val today = if (x.chance(55)) 0 else x.int(6)
        val now = at(today, LocalTime.of(6 + x.int(15), 5 * x.int(12)))
        val challenge = x.chance(60)

        val fixed = ArrayList<FixedItem>()
        val blocked = ArrayList<BlockedDay>()
        val windows = ArrayList<ContractWindow>()
        val doses = ArrayList<Dose>()
        val used = HashSet<Int>()
        fun fatigue(id: String, t: java.time.Instant, groups: List<String>, top: Double) {
            val fat = TreeMap<String, Double>()
            groups.filter { x.chance(70) }.forEach { fat[it] = Grid.ratio(x.real(0.2, top)) }
            val tissue = TreeMap<String, Double>()
            Groups.TISSUES.filter { x.chance(25) }.forEach { tissue[it] = Grid.ratio(x.real(0.1, top / 3)) }
            doses += Dose(id, t, fat, tissue, Grid.ratio(x.real(0.0, 0.5)))
        }
        for (i in 0 until x.int(9)) fatigue("log:$i", now.minus(Duration.ofMinutes(30L + x.int(14_000))), Groups.CANONICAL, 5.0)

        if (challenge) {
            val slots = listOf("C", "A", "TEST").take(1 + x.int(3))
            for (slot in slots) {
                val d = x.int(7).takeIf { used.add(it) } ?: continue
                val start = at(d, LocalTime.of(17 + x.int(3), 15 * x.int(4)))
                val end = start.plus(Duration.ofMinutes(90))
                val past = end.isBefore(now)
                val kind = if (past) FixedItem.KIND_DONE else if (slot == "TEST") FixedItem.KIND_TEST else FixedItem.KIND_CHALLENGE
                val families = listOf(SessionType.LEGS, SessionType.PUSH, SessionType.CORE).filter { x.chance(75) }.map { t ->
                    val groups = t.families.flatMap { Groups.FAMILIES.getValue(it) }.filter { x.chance(85) }.toSet()
                    AddOnFamily(t, AddOnSlot(t.code, groups, setOf("lats", "biceps", "forearms"), if (x.chance(70)) 4.0 else null, if (x.chance(60)) 2 + x.int(3) else null))
                }.filter { it.slot.allowedGroups.isNotEmpty() }
                val addOn = if (kind == FixedItem.KIND_CHALLENGE && families.isNotEmpty() && x.chance(70)) {
                    AddOnSpec(start.plus(Duration.ofMinutes(50)), (15 + x.int(40)).toDouble(), families, if (x.chance(50)) setOf("elbow_flexor_heavy", "grip_heavy") else emptySet())
                } else null
                fixed += FixedItem("ch-$slot", kind, monday.plusDays(d.toLong()), start, end, "Session $slot", slot = slot, addOn = addOn)
                if (!past) fatigue("ch-$slot", end, Groups.FAMILIES.getValue("PULL"), 6.0)
                val groups = listOf("lats", "biceps", "forearms") + if (x.chance(40)) listOf("upper_back", "quads") else emptyList()
                fun window(id: String, hours: Long, mode: String, scope: String?, rMin: Double?, tissues: Map<String, Double>, after: Boolean) = ContractWindow(
                    "$id$slot", if (after) end else start.minus(Duration.ofHours(hours)), if (after) end.plus(Duration.ofHours(hours)) else start, mode,
                    if (scope == null) groups else emptyList(), emptyList(), if (mode == "hard" && scope == null) listOf("grip_heavy", "elbow_flexor_heavy") else emptyList(),
                    scope, rMin, tissues, id, slot,
                )
                if (x.chance(60)) windows += window("hard", 24, "hard", null, null, emptyMap(), after = x.chance(30))
                if (x.chance(60)) windows += window("soft", 30L + x.int(30), "penalty", null, 0.85, if (x.chance(60)) mapOf("elbow" to 0.9, "grip" to 0.8) else emptyMap(), after = x.chance(30))
                if (slot == "TEST" && x.chance(60)) windows += window("rest", 20, "hard", "all_gym", null, emptyMap(), after = false)
                val before = monday.plusDays(d - 1L)
                if (slot == "TEST" && x.chance(50)) blocked += BlockedDay(before, "all_gym", emptyList(), "rest day before TEST", "restBefore")
                else if (x.chance(60)) listOf(before, before.plusDays(2)).forEach { blocked += BlockedDay(it, "tags", GAP_TAGS, "gap day", "gap") }
            }
        }
        for (i in 0 until x.int(3)) {
            val d = x.int(7).takeIf { used.add(it) } ?: continue
            val start = at(d, LocalTime.of(8 + x.int(12), 15 * x.int(4)))
            val end = start.plus(Duration.ofMinutes(45L + 15 * x.int(5)))
            val planned = end.isAfter(now)
            fixed += FixedItem(
                "gym-$i", if (planned) FixedItem.KIND_PLANNED_GYM else FixedItem.KIND_DONE_GENERAL, monday.plusDays(d.toLong()), start, end, "Gym",
                heavyLowerFs = if (planned) 0.0 else x.real(0.0, 8.0), tags = if (!planned && x.chance(30)) listOf("pull_heavy") else emptyList(),
                plannedType = if (planned && x.chance(50)) x.of(SessionType.entries) else null, budgetMin = if (planned && x.chance(50)) 60.0 else null,
            )
        }
        val prior = if (x.chance(30)) at(-1, LocalTime.of(18, 0)).let { listOf(FixedItem("prior", FixedItem.KIND_DONE_GENERAL, monday.minusDays(1), it, it.plus(Duration.ofHours(1)), "Gym", heavyLowerFs = 6.0, tags = listOf("pull_heavy"))) } else emptyList()
        val runs = (0 until if (x.chance(40)) 1 + x.int(3) else 0).map { i ->
            val start = at(x.int(7), LocalTime.of(7 + x.int(13), 0))
            val min = 20.0 + 10 * x.int(8)
            Run("run-$i", start, start.plus(Duration.ofMinutes(min.toLong())), min, x.of(listOf("easy", "tempo", "intervals", "race")), long = x.chance(20))
        }

        val usual = PlannerWeeks.defaultWindows(monday)
        val free = (0..6).associate { i ->
            val d = monday.plusDays(i.toLong())
            d to when (x.int(10)) {
                0 -> emptyList()
                1 -> listOf(Interval(at(i, LocalTime.of(7, 0)), at(i, LocalTime.of(9, 0))), Interval(at(i, LocalTime.of(17, 0)), at(i, LocalTime.of(22, 0))))
                else -> usual.getValue(d)
            }
        }
        val busy = (0 until x.int(3)).map { val s = at(x.int(7), LocalTime.of(9 + x.int(11), 0)); Interval(s, s.plus(Duration.ofMinutes(30L + 30 * x.int(5)))) }

        val owned = if (challenge) listOf("lats", "biceps", "forearms") else emptyList()
        val done = TreeMap<String, Double>()
        val committed = TreeMap<String, Double>()
        for (g in Groups.CANONICAL) {
            if (today > 0 && x.chance(50)) done[g] = Grid.ratio(x.real(0.0, 11.0))
            if (challenge && x.chance(25)) committed[g] = Grid.ratio(x.real(0.0, 6.0))
        }
        var targets = Targets.compute(
            TargetsInput(
                isoWeek = Week.isoWeek(monday), goals = PlannerWeeks.presets.goals(x.of(listOf("balanced", "balanced", "balanced", "legs_only", "no_legs", "pull_focus"))),
                trainingAge = x.of(listOf(null, "novice", "intermediate", "advanced")), age = if (x.chance(15)) 64 else null, ownedGroups = owned,
                contractActive = challenge, challengeDeloadWeek = challenge && x.chance(30), committed = committed, done = done, trainedDates = emptyMap(),
                today = monday.plusDays(today.toLong()),
            ),
            params,
        )
        if (x.chance(20)) {
            val t = targets.reentryTransform
            targets = targets.copy(groups = targets.groups.mapValues { (_, gt) -> if (x.chance(50)) gt.copy(reentry = Reentry(true, 2), transform = Transform(t.setFactor, t.rirOffset)) else gt })
        }

        val freeDays = (today..6).count { d -> d !in used && free.getValue(monday.plusDays(d.toLong())).isNotEmpty() }
        var others = 1.0
        fixed.forEach { f -> if (f.kind == FixedItem.KIND_PLANNED_GYM && f.plannedType == null) others *= SessionType.entries.size; f.addOn?.let { others *= it.families.size + 1 } }
        var general = 5 - x.int(3)
        while (general > 0 && plans(freeDays, general) * others > maxPlans) general--
        val availability = PlannerWeeks.availability(params)
        return WeekPlanInput(
            isoWeek = Week.isoWeek(monday), monday = monday, zone = zone, now = now, windows = free, busy = busy, fixed = fixed.sortedBy { it.start },
            priorGeneral = prior, blocked = blocked, gapRule = if (challenge) GapRule(1, GAP_TAGS) else null, protectedWindows = windows, ownedGroups = owned.toSet(),
            forbiddenSessionTags = if (challenge && x.chance(15)) setOf("elbow_flexor_heavy") else emptySet(), tagRules = if (challenge) TAG_RULES else emptyList(),
            runs = runs, runningPriority = x.of(listOf("low", "medium", "high").filter { it in params.table("runs.priority_mult") }), targets = targets, done = done, committed = committed,
            sessionsTraining = done.filterValues { it >= 1.0 }.mapValues { 1 }, doses = doses + runs.filter { it.end.isBefore(now) }.map { Dose("done:${it.id}", it.end, mapOf("quads" to 1.5), emptyMap(), 0.2) },
            maxVisits = fixed.map { it.date }.distinct().size + general, defaultSessionMin = x.of(listOf(45.0, 60.0, 75.0, 90.0)), changeoverMin = 5.0,
            availability = GroupAvailability { gapDay, tags, hard ->
                val all = availability.of(gapDay, tags, hard)
                if (gapDay && tags.isNotEmpty()) all.mapValues { (g, ok) -> ok && g !in setOf("upper_back", "upper_traps") } else all
            },
            previous = if (x.chance(40)) (0..6).associate { monday.plusDays(it.toLong()) to x.of(listOf("none", "general:LEGS", "general:UPPER", "general:FULL", "general:PUSH", "addon:LEGS")) } else emptyMap(),
            provisional = x.chance(20), qBase = if (x.chance(20)) 3.0 else 2.0,
        )
    }

    private fun plans(days: Int, k: Int): Double {
        var n = 0.0
        var c = 1.0
        for (i in 0..minOf(k, days)) { n += c; c = c * (days - i) / (i + 1) * SessionType.entries.size }
        return n
    }

    /**
     * The params of week [n]: mostly the defaults; every fourth week has a calibrated rest ratio, whose seconds are not
     * whole, and every eighth an indirect-credit share that is no whole number of RATIO steps per half set.
     */
    fun params(n: Int): ParamView {
        val base = TestParams.defaults()
        if (n % 4 != 3) return base
        val changed = TreeMap<String, JsonElement>(base.values())
        changed["time.rest_ratio"] = JsonPrimitive(listOf(0.85, 0.95, 1.05, 1.15)[n / 4 % 4])
        if (n % 8 == 7) changed["allocator.indirect"] = JsonObject(base.values().getValue("allocator.indirect").jsonObject + ("hamstrings:glutes" to JsonArray(listOf(JsonPrimitive(0.5), JsonPrimitive(0.3333)))))
        return ParamView(JsonObject(changed))
    }

    /** Everything the planner and the Today recommender say about week [n]. */
    fun solve(n: Int, maxPlans: Int): Pair<WeekPlan, TodayOptions> {
        val params = params(n)
        val input = week(n, params, maxPlans)
        val chip = listOf(null, null, 45.0, 30.0)[n % 4]
        return WeeklyPlanner.plan(input, params) to TodayRecommender.recommend(TodayInput(input, chipMin = chip), params)
    }

    /**
     * Single allocations of week [n]'s targets with any type, state and budget, also the ones the planner does not ask
     * for: the user's own mix (7.10) and add-ons with a set cap.
     */
    fun allocations(n: Int, count: Int): List<Allocation> {
        val params = params(n)
        val week = week(n, params, 100)
        val x = Rng(n + 1_000_000)
        return (0 until count).map {
            val pick = if (x.chance(35)) Groups.FAMILIES.keys.filter { x.chance(50) }.toSet() else emptySet()
            val addOn = if (pick.isEmpty() && x.chance(25)) AddOnSlot(
                x.of(listOf("LEGS", "PUSH", "CORE")), Groups.CANONICAL.filter { x.chance(60) }.toSet(), setOf("lats", "biceps"), if (x.chance(50)) x.real(1.0, 8.0) else null, if (x.chance(50)) 3 else null,
            ) else null
            Allocator.allocate(
                AllocInput(
                    type = if (pick.isEmpty()) x.of(SessionType.entries) else SessionType.ofFamilies(pick), start = week.now, budgetMin = 5.0 * (3 + x.int(20)),
                    vBefore = Groups.CANONICAL.filter { x.chance(60) }.associateWith { Grid.ratio(x.real(0.0, 12.0)) },
                    opp = Groups.CANONICAL.associateWith { 1 + x.int(3) },
                    readiness = Groups.CANONICAL.filter { x.chance(60) }.associateWith { Grid.ratio(x.real(0.2, 1.0)) },
                    targets = week.targets, available = Groups.CANONICAL.associateWith { x.chance(93) },
                    forbiddenGroups = Groups.CANONICAL.filter { x.chance(8) }.toSet(),
                    forbiddenSessionTags = if (x.chance(30)) setOf("pull_heavy", "elbow_flexor_heavy") else emptySet(), tagRules = TAG_RULES,
                    addOn = addOn, qBase = week.qBase, pick = pick,
                ),
                params,
            )
        }
    }

    fun digest(text: List<String>): String = Sha256Hex.ofUtf8(text.joinToString("\n")).take(24)
}
