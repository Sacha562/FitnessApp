package dev.fitnessapp.app.planning

import dev.fitnessapp.algo.EngineVersion
import dev.fitnessapp.algo.accounting.setcredit.SetCredit
import dev.fitnessapp.algo.challenge.cds.Cds
import dev.fitnessapp.algo.challenge.cds.Modes
import dev.fitnessapp.algo.challenge.cds.ValidationContext
import dev.fitnessapp.algo.challenge.contract.AddOnSlot
import dev.fitnessapp.algo.challenge.contract.ContractBuilder
import dev.fitnessapp.algo.challenge.enrollment.ChallengeEvent
import dev.fitnessapp.algo.challenge.enrollment.EnrollmentFold
import dev.fitnessapp.algo.challenge.enrollment.EnrollmentState
import dev.fitnessapp.algo.challenge.enrollment.EventPayload
import dev.fitnessapp.algo.challenge.enrollment.EventTypes
import dev.fitnessapp.algo.challenge.enrollment.ImportBlock
import dev.fitnessapp.algo.challenge.fitexpr.EngineFacts
import dev.fitnessapp.algo.challenge.fitexpr.FitExprLimits
import dev.fitnessapp.algo.challenge.plan.DoneSession
import dev.fitnessapp.algo.challenge.plan.Interval
import dev.fitnessapp.algo.challenge.plan.PlanInput
import dev.fitnessapp.algo.challenge.plan.WeekPlanner
import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.pipeline.BuildResult
import dev.fitnessapp.algo.pipeline.Building
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.prescription.warnings.WindowHit
import dev.fitnessapp.algo.selection.catalog.Catalog
import dev.fitnessapp.algo.selection.catalog.CatalogDoc
import dev.fitnessapp.algo.selection.catalog.Taxonomy
import dev.fitnessapp.algo.selection.elig.Elig
import dev.fitnessapp.algo.targets.GoalPresets
import dev.fitnessapp.algo.targets.Targets
import dev.fitnessapp.algo.targets.TargetsInput
import dev.fitnessapp.app.ui.live.ChallengeConstraints
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

/**
 * The day's forbidden session tags in every session the app builds (ALGORITHMS_PLANNING 12.3, C33): the safety
 * state's tags of the contract count beside the gap day's, with the real OAP definition in its injury mode.
 */
class SafetyTagsTest {
    private companion object {
        const val START = "15:00"
    }

    private fun resource(path: String) = requireNotNull(javaClass.getResource("/fitness/$path")) { path }.readText(Charsets.UTF_8)
    private val params = ParamView.fromParamsFile(resource("params/default-params-1.0.10.json"))
    private val catalog = Catalog(
        CatalogDoc.parse(resource("catalog/catalog-1.0.10.json")),
        Taxonomy.parse(resource("reference/muscle_groups.json"), resource("reference/muscle_regions.json")),
    )
    private val def by lazy {
        Cds.load(
            resource("challenges/oap.challenge.v1.json"),
            ValidationContext.fromTexts(
                resource("catalog/catalog-1.0.10.json"), resource("reference/muscle_groups.json"), resource("reference/muscle_regions.json"),
                resource("reference/metric_defs.json"), resource("reference/reason_codes.json"), resource("reference/equipment_types.json"),
                resource("reference/body_regions.json"), resource("reference/symptom_codes.json"), FitExprLimits.from(params), 5,
                EngineVersion.ENGINE_VERSION, params.int("challenge.eca.max_conditional_nesting"),
            ),
        ).orThrow()
    }
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val monday = LocalDate.parse("2026-12-14")
    private fun at(d: LocalDate, t: String) = Week.atLocal(d, LocalTime.parse(t), zone)

    private fun state(mode: String): EnrollmentState {
        val created = ChallengeEvent(
            UUID(0, 1), EventTypes.CREATED, at(monday, "06:00"), monday,
            EventPayload.Created(UUID(0, 2), sortedMapOf(), sortedMapOf(), ImportBlock(mode = Modes.NORMAL, blockWeek = 1), def.version, def.jcsSha256), EngineFacts(),
        )
        return EnrollmentFold.fold(def, params, listOf(created)).state.copy(mode = mode)
    }

    /**
     * C, A and B done on Monday, Wednesday and Friday, read at [START]: those are challenge days, where no gap-day rule
     * applies (`gapDay` false, no gap tags); Tuesday, Thursday and Saturday are gap days, Sunday is an ordinary day.
     */
    private fun day(mode: String, date: LocalDate, addOnSlot: AddOnSlot? = null): ChallengeConstraints.Day {
        val s = state(mode)
        val done = listOf("C" to 0L, "A" to 2L, "B" to 4L).map { (slot, d) ->
            DoneSession(slot, monday.plusDays(d), Interval(at(monday.plusDays(d), "10:00"), at(monday.plusDays(d), "11:30")))
        }
        val plan = WeekPlanner.plan(def, params, PlanInput(now = at(date, "09:00"), zone = zone, state = s, facts = EngineFacts(), weekStart = monday, done = done))
        val contract = ContractBuilder.build(def, params, s, plan, 5)
        return ChallengeConstraints.Day(
            contract, restDay = false, challengeDay = plan.sessions.any { it.date == date },
            gapTags = plan.blockedDays.filter { it.date == date && it.scope == "tags" }.flatMap { it.tags }.distinct(),
            windows = contract.protectedWindows.filter { it.mode == "hard" && !at(date, START).isBefore(it.from) && at(date, START).isBefore(it.to) }
                .map { WindowHit(it.id, it.groups, it.regions, it.sessionTags, it.scope == "all_gym") },
            addOnSlot = addOnSlot, slot = addOnSlot?.let { "C" },
        )
    }

    private fun elig(day: ChallengeConstraints.Day) = ChallengeConstraints.eligContext(day, null, emptyMap(), params)

    private fun facts(day: ChallengeConstraints.Day, date: LocalDate): SessionBuild.Facts {
        val now = at(date, START)
        val goals = GoalPresets.parse(resource("presets/goal-presets-1.0.0.json")).goals("balanced")
        val owned = day.contract.ownsMuscles
        val targets = Targets.compute(
            TargetsInput(
                isoWeek = Week.isoWeek(monday), goals = goals, trainingAge = "intermediate", age = null, ownedGroups = owned, contractActive = true,
                challengeDeloadWeek = false, committed = emptyMap(), done = emptyMap(), trainedDates = emptyMap(), today = date,
            ),
            params,
        )
        val account = SetCredit.account(emptyList(), listOf(emptyMap()), emptyList(), at(monday, "00:00"), now, zone, params)
        val (warnings, bars) = WeekVolume.present(targets, account, params)
        val week = WeekVolume(
            monday, Week.isoWeek(monday), true, goals, targets, account, bars, warnings, emptyMap(), emptyList(),
            WeekChallenge("e", "OAP", 1, 1, false, owned),
        )
        val elig = elig(day).copy(
            goalGroups = targets.groups.filterValues { (it.status == "improve" || it.status == "maintain") && !it.coveredByChallenge }.keys,
        )
        return SessionBuild.Facts(now, week, Groups.CANONICAL.associateWith { 1.0 }, emptyMap(), emptySet(), emptySet(), day, elig)
    }

    private val safetyTags = setOf("grip_heavy", "elbow_flexor_heavy")
    private val days = (0L..6L).map { monday.plusDays(it) }

    private fun heavy(slug: String) = catalog.effectiveTags(requireNotNull(catalog.exercise(slug))).any { it in safetyTags }

    private fun check(r: BuildResult, clue: String) = withClue("$clue: ${r.exercises.map { it.slug }}") {
        r.exercises.map { it.slug }.filter(::heavy).shouldBeEmpty()
        r.allocation.predictedTags.filter { it in safetyTags }.shouldBeEmpty()
    }

    @Test
    fun `during the elbow protocol no suggested session carries a forbidden tag, on any day of the week`() {
        for (date in days) {
            val f = facts(day(Modes.INJURY, date), date)
            for (type in SessionBuild.TYPES) for (budget in listOf(45.0, 60.0, 75.0, 90.0)) {
                val req = SessionBuild.request(f, type, budget)
                val clue = "${date.dayOfWeek} ${type.code} $budget"
                check(Building.build(req, catalog, params), clue)
                // A lift the user likes, and a main lift of the mesocycle (S0), which SEL-1 keeps when it is eligible.
                check(Building.build(req.copy(prefM = mapOf("rdl_barbell" to 1.25)), catalog, params), "$clue liked")
                check(Building.build(req.copy(anchors = listOf("rdl_barbell")), catalog, params), "$clue anchor")
            }
        }
    }

    @Test
    fun `during the elbow protocol the live session's swaps leave the forbidden work out, also in a pull mix of the user`() {
        for (date in days) {
            val d = day(Modes.INJURY, date)
            for (day in listOf(d, ChallengeConstraints.lifted(d, setOf("LEGS")), ChallengeConstraints.lifted(d, setOf("LEGS", "PULL")))) withClue("${date.dayOfWeek}") {
                Elig.pool(catalog, elig(day), params).pool.map { it.slug }.filter(::heavy).shouldBeEmpty()
            }
        }
    }

    @Test
    fun `an add-on follows the safety state when its slot names no tags itself`() {
        val slot = AddOnSlot(null, true, listOf("hinge", "core_flex", "knee_flex"), emptyList(), emptyList(), null, null, null, false)
        val d = day(Modes.INJURY, monday, slot)
        val req = requireNotNull(SessionBuild.addOnRequest(facts(d, monday), SessionType.LEGS, 35.0, catalog, params))
        req.forbiddenSessionTags shouldBe safetyTags
        check(Building.build(req.copy(prefM = mapOf("rdl_barbell" to 1.25)), catalog, params), "add-on")
    }

    @Test
    fun `the user's own mix keeps the protocol's tags and lifts only the gap day's`() {
        for (date in days) {
            val f = facts(day(Modes.INJURY, date), date)
            SessionBuild.pickRequest(f, setOf("LEGS", "PULL"), 60.0, params).forbiddenSessionTags shouldBe safetyTags
            check(Building.build(SessionBuild.pickRequest(f, setOf("LEGS", "PULL"), 60.0, params), catalog, params), "${date.dayOfWeek} mix")
        }
    }

    @Test
    fun `without a protocol the day's tags are the gap day's alone`() {
        for (mode in listOf(Modes.NORMAL, Modes.DELOAD)) for (date in days) withClue("$mode ${date.dayOfWeek}") {
            val d = day(mode, date)
            val f = facts(d, date)
            d.contract.forbiddenSessionTags.shouldBeEmpty()
            f.elig.forbiddenSessionTags shouldBe d.gapTags
            for (type in SessionBuild.TYPES) SessionBuild.request(f, type, 60.0).forbiddenSessionTags shouldBe d.gapTags.toSet()
        }
    }
}
