package dev.fitnessapp.algo.planning.together

import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.pipeline.BuildRequest
import dev.fitnessapp.algo.pipeline.SideInput
import dev.fitnessapp.algo.pipeline.TogetherSides
import dev.fitnessapp.algo.planning.allocator.AddOnSlot
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.planning.allocator.W41Support
import dev.fitnessapp.algo.selection.elig.AddOnFilter
import dev.fitnessapp.algo.selection.elig.Elig
import dev.fitnessapp.algo.selection.elig.EligContext
import dev.fitnessapp.algo.selection.pref.Pref
import dev.fitnessapp.algo.selection.pref.PrefRow
import dev.fitnessapp.algo.selection.pref.PrefTier
import dev.fitnessapp.algo.selection.time.WarmupKind
import dev.fitnessapp.algo.targets.Targets
import dev.fitnessapp.algo.targets.TargetsInput
import dev.fitnessapp.algo.testing.TestCatalog
import dev.fitnessapp.algo.testing.TestParams
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate

/** Made-up people for the tests of a joint visit (ALGORITHMS_PLANNING 27). */
object TogetherSupport {
    val catalog = TestCatalog.catalog
    val params: ParamView = TestParams.defaults()

    /** The equipment keys of category `station`. */
    val stations: Set<String> = Json.parseToJsonElement(TestCatalog.resource("reference/equipment_types.json")).jsonObject.getValue("rows").jsonArray
        .map { it.jsonObject }.filter { it["category"]?.jsonPrimitive?.content == "station" }.map { it.getValue("key").jsonPrimitive.content }.toSortedSet()

    /**
     * One person: a goal [preset], what they [did] this week (fractional sets per group), how recovered they are, what they
     * like, and the groups a challenge [owns].
     */
    class Someone(
        val preset: String = "balanced",
        val did: Map<String, Double> = emptyMap(),
        val readiness: Map<String, Double> = emptyMap(),
        val prefs: Map<String, PrefTier> = emptyMap(),
        val owns: List<String> = emptyList(),
        val joints: Map<String, Int> = emptyMap(),
        val known: Set<String> = catalog.exercises.map { it.slug }.toSet(),
        val done: Set<String> = emptySet(),
        val wish: Set<String> = emptySet(),
        val params: ParamView = TogetherSupport.params,
    ) {
        private val date: LocalDate = LocalDate.of(2026, 10, 9)
        private val targets = Targets.compute(
            TargetsInput(
                isoWeek = "2026-W41", goals = W41Support.presets.goals(preset), trainingAge = "intermediate", age = null, ownedGroups = owns, contractActive = owns.isNotEmpty(),
                challengeDeloadWeek = false, committed = emptyMap(), done = did, trainedDates = emptyMap(), today = date,
            ),
            params,
        )
        private val values = prefs.toSortedMap().mapValues { Pref.evaluate(PrefRow(it.value), emptyList(), date, params) }
        private val elig = EligContext(
            prefs = values, jointFlags = joints, skipGroups = targets.groups.filterValues { it.status == "skip" }.keys,
            goalGroups = targets.groups.filterValues { it.status == "improve" || it.status == "maintain" }.keys,
        )

        fun request(type: SessionType, minutes: Double) = BuildRequest(
            type = type, start = W41Support.friStart, budgetMin = minutes, warmup = WarmupKind.GENERAL, targets = targets,
            vBefore = Groups.CANONICAL.associateWith { did[it] ?: 0.0 }, opp = Groups.CANONICAL.associateWith { 1 }, readiness = readiness, elig = elig,
            forbiddenGroups = owns.toSet(), prefM = values.mapValues { it.value.m }, stations = stations,
        )

        /** An add-on after a challenge session, under limits like those of the one-arm pull-up challenge. */
        fun addOn(type: SessionType, minutes: Double, sets: Double = 4.0): BuildRequest {
            val filter = elig.copy(addOn = AddOnFilter(ADD_ON_PATTERNS, 1, owns, type.families.flatMap { Groups.FAMILIES.getValue(it) }))
            val allowed = Elig.groupAvailability(catalog, filter, params).filterValues { it }.keys
            return request(type, minutes).copy(
                warmup = WarmupKind.ADDON, elig = filter, addOn = AddOnSlot(type.families.joinToString("+"), allowed, owns.toSet(), sets, 2),
                forbiddenSessionTags = setOf("grip_heavy", "elbow_flexor_heavy"), tagRules = W41Support.tagRules,
            )
        }

        fun input(minutes: Double, block: List<BlockItem> = emptyList(), addOnMin: Double = 0.0): SideInput = SideInput(
            requests = SessionType.entries.associateWith { request(it, minutes) }, known = known, done = done, wish = wish, block = block,
            addOns = if (addOnMin < 8.0) emptyMap() else ADD_ON_TYPES.associateWith { addOn(it, addOnMin) },
        )

        fun side(minutes: Double, block: List<BlockItem> = emptyList(), addOnMin: Double = 0.0): TogetherSide =
            TogetherSides.side(input(minutes, block, addOnMin), catalog, params)
    }

    val PULLS = listOf("lats", "biceps", "forearms")
    private val ADD_ON_TYPES = listOf(SessionType.LEGS, SessionType.PUSH, SessionType.PUSH_LEGS, SessionType.CORE)
    val ADD_ON_PATTERNS = listOf("squat", "squat_machine", "lunge", "hip_ext", "knee_ext", "knee_flex", "calf", "horiz_push", "incline_push", "vert_push", "lateral_raise", "elbow_ext", "core_flex", "core_anti_ext")

    /** A challenge session of 38 minutes: a warm-up, two pull exercises on the bar and one on a cable station. */
    val pullBlock = listOf(
        BlockItem("warm", "scap_pull_bar", null, 1, 480.0, workS = 410.0, restS = 0.0, warmup = true),
        BlockItem("heavy", "chinup_weighted", null, 4, 900.0, workS = 30.0, restS = 210.0),
        BlockItem("own", null, "Holds on the small bar", 3, 420.0, workS = 40.0, restS = 120.0),
        BlockItem("cable", "face_pull_cable", null, 3, 480.0, workS = 45.0, restS = 120.0),
    )

    fun plan(a: TogetherSide, b: TogetherSide, minutes: Double): TogetherPlan? = Together.plan(a, b, minutes, stations, catalog, params)

    /** The two sessions side by side, with how close the two are in each part. */
    fun track(a: TogetherLane, b: TogetherLane): List<Stretch> = Places(stations, catalog, params).track(a, b).filter { it.closeness != null }

    /** How much of the time both train they spend at [c]. */
    fun share(p: TogetherPlan, c: Closeness): Double = p.seconds.getValue(c) / p.seconds.values.sum()
}
