package dev.fitnessapp.sim.together

import dev.fitnessapp.algo.accounting.readiness.Dose
import dev.fitnessapp.algo.accounting.readiness.Readiness
import dev.fitnessapp.algo.accounting.setcredit.CreditSet
import dev.fitnessapp.algo.accounting.setcredit.CreditedSet
import dev.fitnessapp.algo.accounting.setcredit.SetCredit
import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.core.det.Grid
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.pipeline.BuildRequest
import dev.fitnessapp.algo.planning.SessionTagRule
import dev.fitnessapp.algo.planning.allocator.AddOnSlot
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.pipeline.SideInput
import dev.fitnessapp.algo.pipeline.TogetherSides
import dev.fitnessapp.algo.planning.together.BlockItem
import dev.fitnessapp.algo.planning.together.Closeness
import dev.fitnessapp.algo.planning.together.Together
import dev.fitnessapp.algo.planning.together.TogetherJson
import dev.fitnessapp.algo.planning.together.TogetherLane
import dev.fitnessapp.algo.planning.together.TogetherPlan
import dev.fitnessapp.algo.planning.together.TogetherSide
import dev.fitnessapp.algo.selection.catalog.Catalog
import dev.fitnessapp.algo.selection.catalog.CatalogDoc
import dev.fitnessapp.algo.selection.catalog.Taxonomy
import dev.fitnessapp.algo.selection.elig.AddOnFilter
import dev.fitnessapp.algo.selection.elig.Elig
import dev.fitnessapp.algo.selection.elig.EligContext
import dev.fitnessapp.algo.selection.pref.Pref
import dev.fitnessapp.algo.selection.pref.PrefRow
import dev.fitnessapp.algo.selection.pref.PrefTier
import dev.fitnessapp.algo.selection.time.TimeItem
import dev.fitnessapp.algo.selection.time.TimeModel
import dev.fitnessapp.algo.selection.time.WarmupKind
import dev.fitnessapp.algo.targets.GroupGoal
import dev.fitnessapp.algo.targets.Targets
import dev.fitnessapp.algo.targets.TargetsInput
import dev.fitnessapp.sim.challenge.SimResources
import dev.fitnessapp.sim.sessions.SessionsCli
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.TreeMap

/**
 * `sim together <people.json> <history.txt> [json] [a=<parts>] [b=<parts>] [extra=<min>] [<param>=<number>]`: replays
 * visits two people made at the same time, plans each of them together with TOG-1 (ALGORITHMS_PLANNING 27) and prints the
 * plan beside what they did. On a day the first person had a challenge session it also plans the visit with that session
 * kept. `json` prints the plans as JSON; `a=LEGS` and `b=PUSH+PULL` are wishes for the day; `extra=30` makes the visits
 * longer, which leaves time after a challenge session; `together.w=2` tries another value of a param.
 *
 * `people.json` has the goals, preferences, training age, stations and challenge-owned groups of `a` and `b`, and in
 * `add_on` the limits of the work after a challenge session as in the challenge's `addOnSlots`;
 * `history.txt` has one line per session, `<person>|<MM-DD HH:MM>|<slot or ->|<items>` with the items as
 * `<slug>:<sets>[s]@<rir|->[d<seconds>]#<from>-<to>[!]` (s = done per side, minutes from the start, ! = challenge item).
 * Both files hold personal training data and never belong in the repository.
 */
object TogetherCli {
    private val ZONE: ZoneId = ZoneId.of("Europe/Amsterdam")

    private data class Item(val slug: String, val sets: Int, val sided: Boolean, val rir: Double?, val dur: Double?, val from: Double, val to: Double, val challenge: Boolean)

    private data class Visit(val who: Int, val at: Instant, val slot: String?, val items: List<Item>)

    private fun parse(line: String): Visit {
        val (n, at, slot, items) = line.split("|")
        val (d, t) = at.split(" ")
        val rx = Regex("""^([a-z0-9_]+):(\d+)(s?)@([0-9.]+|-)(?:d([0-9.]+))?#(-?\d+)-(-?\d+)(!?)$""")
        return Visit(
            n.toInt(), Week.atLocal(LocalDate.parse("2026-$d"), LocalTime.parse(t), ZONE), slot.takeIf { it != "-" },
            items.trim().split(" ").map { x ->
                val m = requireNotNull(rx.matchEntire(x)) { x }.groupValues
                Item(m[1], m[2].toInt(), m[3] == "s", m[4].toDoubleOrNull(), m[5].toDoubleOrNull(), m[6].toDouble(), m[7].toDouble(), m[8] == "!")
            },
        )
    }

    fun run(args: List<String>): Int {
        val people = Json.parseToJsonElement(File(args[0]).readText()).jsonObject
        val visits = File(args[1]).readLines().filter { it.isNotBlank() }.map { parse(it) }
        val tried = args.filter { it.startsWith("together.") }.associate { it.substringBefore('=') to it.substringAfter('=').toDouble() }
        val params = ParamView.fromParamsFile(SimResources.text(SessionsCli.LATEST_PARAMS)).withNumbers(tried)
        val taxonomy = Taxonomy.parse(SimResources.text("reference/muscle_groups.json"), SimResources.text("reference/muscle_regions.json"))
        val catalog = Catalog(CatalogDoc.parse(SimResources.text(SimResources.CATALOG_FILE)), taxonomy, regionWeight = params.double("substitute.region_weight"))
        val stations = Json.parseToJsonElement(SimResources.text("reference/equipment_types.json")).jsonObject.getValue("rows").jsonArray.map { it.jsonObject }
            .filter { it["category"]?.jsonPrimitive?.content == "station" }.map { it.getValue("key").jsonPrimitive.content }.toSortedSet()
        val first = visits.filter { it.who == 1 }
        val second = visits.filter { it.who == 2 }
        val pairs = first.flatMap { a -> second.filter { b -> kotlin.math.abs(a.at.epochSecond - b.at.epochSecond) < 3600 }.map { a to it } }
        val extra = args.firstOrNull { it.startsWith("extra=") }?.substringAfter('=')?.toDouble() ?: 0.0
        fun wish(who: String) = args.firstOrNull { it.startsWith("$who=") }?.substringAfter('=')?.split("+")?.toSortedSet().orEmpty()
        for ((a, b) in pairs) {
            val date = Week.localDate(a.at, ZONE)
            println("\n==================== $date ${a.slot?.let { "slot $it" } ?: "general"}")
            val budget = Math.round(a.items.maxOf { it.to } / 5.0) * 5.0 + 5.0 + extra
            val pa = person(people.getValue("a").jsonObject, first, a.at, budget, catalog, params, stations).copy(wish = wish("a"))
            val pb = person(people.getValue("b").jsonObject, second, a.at, budget, catalog, params, stations).copy(wish = wish("b"), planned = families(b, catalog))
            val sides = listOf(pa, pb).map { roundTrip(TogetherSides.side(it, catalog, params)) }
            println("own: A ${"%.2f".format(sides[0].own)} (norm ${"%.1f".format(sides[0].norm)})  B ${"%.2f".format(sides[1].own)} (norm ${"%.1f".format(sides[1].norm)})  planned B ${pb.planned}")
            if (a.slot != null) {
                val block = fixed(a, params)
                val left = kotlin.math.floor(budget - block.sumOf { it.seconds } / 60.0 - 5.0)
                val addOns = if (left < params.double("time.min_addon_min")) emptyMap() else addOns(people.getValue("a").jsonObject, pa.requests, left, catalog, params)
                val host = roundTrip(TogetherSides.side(pa.copy(block = block, addOns = addOns), catalog, params))
                println("BLOCK budget $budget")
                run(host, sides[1], budget, stations, catalog, params, "json" in args)
            }
            println("FREE budget $budget")
            run(sides[0], sides[1], budget, stations, catalog, params, "json" in args)
        }
        return 0
    }

    private fun run(a: TogetherSide, b: TogetherSide, budget: Double, stations: Set<String>, catalog: Catalog, params: ParamView, json: Boolean) {
        val t0 = System.nanoTime()
        val plan = Together.plan(a, b, budget, stations, catalog, params)
        val ms = (System.nanoTime() - t0) / 1e6
        if (plan == null) {
            println("   no plan (${"%.0f".format(ms)} ms)")
            return
        }
        check(TogetherJson.plan(TogetherJson.encode(plan)) == plan) { "the plan does not survive its JSON" }
        println("   ${plan.a.type?.code ?: "block"}${plan.a.addOn?.let { " + ${it.code}" } ?: ""} / ${plan.b.type?.code ?: "block"}${plan.b.addOn?.let { " + ${it.code}" } ?: ""}" +
            "  score ${"%.2f".format(plan.score)}  keeps A ${Math.round(100 * plan.a.value)} B ${Math.round(100 * plan.b.value)}  ${shares(plan)}  ${"%.0f".format(plan.minutes)} min  (${"%.0f".format(ms)} ms)" +
            "  A ${plan.a.label}${left(plan.a)} ${parts(plan.a, catalog)}  B ${plan.b.label}${left(plan.b)} ${parts(plan.b, catalog)}")
        show(plan, a, b, catalog)
        if (json) println(TogetherJson.encode(plan))
    }

    /** How the time of a person's own exercises divides over the parts. */
    private fun parts(l: TogetherLane, catalog: Catalog): String {
        val time = TreeMap<String, Double>()
        for (s in l.steps) if (s.key == null) Elig.primaryGroup(catalog.exercise(s.slug!!)!!, catalog)?.let { time.merge(Groups.familyOf(it), s.endS - s.startS, Double::plus) }
        val all = time.values.sum().coerceAtLeast(1.0)
        return time.entries.joinToString(" ", "(", ")") { "${it.key} ${Math.round(it.value / all * 100)}%" }
    }

    private fun left(l: TogetherLane) = if (l.leftOut.isEmpty()) "" else " without ${l.leftOut}"

    /** What both phones really plan from: the side as the other one receives it. */
    private fun roundTrip(s: TogetherSide): TogetherSide = TogetherJson.side(Json.parseToJsonElement(TogetherJson.encode(s).toString()).jsonObject).also {
        check(it == s) { "the side does not survive its JSON" }
    }

    /** The parts of a real session, as a stand-in for the week plan's word on that day. */
    private fun families(v: Visit, catalog: Catalog): Set<String> = v.items.mapNotNull { x -> catalog.exercise(x.slug)?.let { Elig.primaryGroup(it, catalog) } }
        .groupBy { Groups.familyOf(it) }.filter { it.key != "CORE" && it.value.size >= 2 }.keys.toSortedSet()

    private fun shares(p: TogetherPlan): String {
        val all = p.seconds.values.sum().coerceAtLeast(1.0)
        return Closeness.entries.joinToString("  ") { "${it.code} ${Math.round(p.seconds.getValue(it) / all * 100)}%" }
    }

    /** Both timelines in order of time, with how well each exercise suits that person when that is not 1. */
    private fun show(p: TogetherPlan, a: TogetherSide, b: TogetherSide, catalog: Catalog) {
        val rows = ArrayList<Pair<Double, String>>()
        for ((side, lane, col) in listOf(Triple(a, p.a, "A"), Triple(b, p.b, "B"))) for (s in lane.steps) {
            val name = s.slug?.let { catalog.exercise(it)?.nameEn ?: it } ?: s.name ?: "-"
            val suits = side.suits[s.slug]?.let { " %.2f".format(it) } ?: ""
            val text = "%3d-%3d  %d x %-34s %s%s".format((s.startS / 60).toInt(), (s.endS / 60).toInt(), s.sets, name, s.closeness.code, suits)
            rows += (s.startS + if (col == "B") 0.5 else 0.0) to "     $col ${if (col == "B") " ".repeat(62) else ""}$text"
        }
        rows.sortedBy { it.first }.forEach { println(it.second) }
    }

    /** The add-on requests after a challenge session, under the limits of `add_on` in the people file (none without it). */
    private fun addOns(p: JsonObject, requests: Map<SessionType, BuildRequest>, minutes: Double, catalog: Catalog, params: ParamView): Map<SessionType, BuildRequest> {
        val slot = p["add_on"]?.jsonObject ?: return emptyMap()
        fun strings(key: String) = slot[key]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
        return listOf(SessionType.LEGS, SessionType.PUSH, SessionType.PUSH_LEGS, SessionType.CORE).associateWith { t ->
            val r = requests.getValue(t)
            val elig = r.elig.copy(addOn = AddOnFilter(strings("allowPatterns"), slot.getValue("maxGripDemand").jsonPrimitive.int, strings("forbidGroups"), t.families.flatMap { Groups.FAMILIES.getValue(it) }))
            val allowed = Elig.groupAvailability(catalog, elig, params).filterValues { it }.keys
            r.copy(
                budgetMin = minutes, warmup = WarmupKind.ADDON, elig = elig, tagRules = SessionTagRule.parse(slot.getValue("sessionTagRules").jsonObject),
                forbiddenSessionTags = strings("forbidSessionTags").toSet(),
                addOn = AddOnSlot(t.families.joinToString("+"), allowed, strings("forbidGroups").toSet(), slot.getValue("maxSets").jsonPrimitive.double, slot.getValue("minRir").jsonPrimitive.int),
            )
        }
    }

    /**
     * The logged challenge session as the block that stays, at its real times. The history does not say how long a set took:
     * TIME-1 does, at the few reps of such a session, and the sets are spread evenly over their item.
     */
    private fun fixed(v: Visit, params: ParamView): List<BlockItem> = v.items.mapIndexed { i, x ->
        val next = v.items.getOrNull(i + 1)?.from ?: (x.to + 1)
        val seconds = Grid.s(maxOf(30.0, (next - x.from) * 60.0))
        val work = TimeModel.work(TimeItem(x.slug, x.sets, 0.0, 0.0, reps = 5.0, unilateralPair = x.sided).let { if (x.dur == null) it else it.copy(reps = null, holdS = x.dur) }, params)
        val rest = (seconds - params.double("time.transition_s") - x.sets * work) / maxOf(1, x.sets - 1)
        BlockItem("i$i", x.slug, null, x.sets, seconds, Grid.s(work), Grid.s(maxOf(0.0, rest)), warmup = x.sets == 0)
    }

    private fun person(p: JsonObject, history: List<Visit>, at: Instant, budget: Double, catalog: Catalog, params: ParamView, stations: Set<String>): SideInput {
        fun strings(key: String) = p[key]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
        val date = Week.localDate(at, ZONE)
        val credited = ArrayList<CreditedSet>()
        val seen = TreeMap<String, LocalDate>()
        for (v in history.filter { it.at < at.minusSeconds(3600) }) for (x in v.items) {
            val ex = catalog.exercise(x.slug) ?: continue
            val day = Week.localDate(v.at, ZONE)
            for (n in 0 until x.sets) for (side in if (x.sided) listOf("L", "R") else listOf("both")) {
                val ts = v.at.plusSeconds((x.from * 60 + (x.to - x.from) * 60 * n / maxOf(1, x.sets)).toLong())
                val set = CreditSet("${v.at}-${x.slug}-$n-$side", v.at.toString(), x.slug, side, "working", true, ts, x.dur, if (x.dur != null) "ok" else null, x.rir)
                credited += CreditedSet(set, SetCredit.credit(set, ex, catalog, seen[x.slug]?.takeIf { it < day } ?: day.minusDays(7), ZONE, params))
            }
            seen[x.slug] = day
        }
        val from = Week.atLocal(Week.isoWeekStart(date), LocalTime.MIDNIGHT, ZONE)
        val account = SetCredit.account(credited, emptyList(), emptyList(), from, at, ZONE, params)
        val readiness = Readiness.evaluate(credited.map { Dose.of(it.credit, it.set.ts) }, at, null, null, params).r
        val owned = strings("owned")
        val goals = p.getValue("goals").jsonObject.mapValues { (_, v) -> GroupGoal(v.jsonPrimitive.content, false) }
        val tiers = p.getValue("prefs").jsonObject.mapValues { PrefTier.of(it.value.jsonPrimitive.content) }
        val prefs = tiers.toSortedMap().mapValues { (_, t) -> Pref.evaluate(PrefRow(t), emptyList(), date, params) }
        val targets = Targets.compute(
            TargetsInput(
                isoWeek = Week.isoWeek(date), goals = goals, trainingAge = p["training_age"]?.jsonPrimitive?.content, age = null,
                ownedGroups = owned, contractActive = owned.isNotEmpty(), challengeDeloadWeek = false, committed = emptyMap(),
                done = account.done.mapValues { it.value.vhyp }, trainedDates = emptyMap(), today = date,
            ),
            params,
        )
        val elig = EligContext(
            availableStations = strings("stations").toSortedSet(), prefs = prefs, skipGroups = targets.groups.filterValues { it.status == "skip" }.keys,
            goalGroups = targets.groups.filterValues { it.status == "improve" || it.status == "maintain" }.keys,
        )
        println("  need: " + Groups.CANONICAL.filter { targets.groups[it]?.status in setOf("improve", "maintain") }.joinToString(" ") { g ->
            "$g ${"%.0f".format(maxOf(0.0, targets.groups.getValue(g).t - (account.done[g]?.vhyp ?: 0.0)))}" + if (readiness.getValue(g) < 0.8) "(r${"%.1f".format(readiness.getValue(g))})" else ""
        })
        val requests = SessionType.entries.associateWith { t ->
            BuildRequest(
                type = t, start = at, budgetMin = budget, warmup = WarmupKind.GENERAL, targets = targets,
                vBefore = Groups.CANONICAL.associateWith { account.done[it]?.vhyp ?: 0.0 }, opp = Groups.CANONICAL.associateWith { 1 }, readiness = readiness, elig = elig,
                forbiddenGroups = owned.toSet(), prefM = prefs.mapValues { it.value.m }, stations = stations,
            )
        }
        val done = history.flatMap { v -> v.items.filter { it.sets >= 2 }.map { it.slug } }.toSortedSet()
        return SideInput(requests, known = catalog.exercises.map { it.slug }.toSortedSet(), done = done)
    }
}
