package dev.fitnessapp.algo.planning.weekplan

import dev.fitnessapp.algo.challenge.contract.ContractWindow
import dev.fitnessapp.algo.challenge.contract.GapRule
import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.planning.SessionTagRule
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.planning.today.TodayInput
import dev.fitnessapp.algo.planning.today.TodayOptions
import dev.fitnessapp.algo.planning.today.TodayRecommender
import dev.fitnessapp.algo.testing.TestParams
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.maps.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.LocalTime

/** D167: a planned gym event that cannot be trained stays in the plan without sets, with its reason. */
class UntrainableEventTest {
    private val params = TestParams.defaults()
    /** A leg session counts as heavy from 2 sets on, so two leg days a day apart always clash (H6). */
    private val strict = ParamView(JsonObject(params.values() + ("weekplan.heavy_lower_fs" to JsonPrimitive(2.0))))
    private val free = PlannerWeeks.worstCase(params)

    private fun event(day: Int, type: SessionType?, minutes: Long = 75, key: String = "gym-$day"): FixedItem {
        val date = free.monday.plusDays(day.toLong())
        val start = Week.atLocal(date, LocalTime.of(19, 0), free.zone)
        return FixedItem(key, FixedItem.KIND_PLANNED_GYM, date, start, start.plus(Duration.ofMinutes(minutes)), "Planned gym", plannedType = type)
    }

    private fun week(vararg events: FixedItem, change: (WeekPlanInput) -> WeekPlanInput = { it }) = change(free.copy(fixed = events.toList()))
    private fun plan(input: WeekPlanInput, params: ParamView = this.params) = WeeklyPlanner.plan(input, params)
    private fun today(input: WeekPlanInput, chip: Double? = null, params: ParamView = this.params): TodayOptions =
        TodayRecommender.recommend(TodayInput(input, chipMin = chip), params)
    private fun WeekPlan.event(key: String) = days.flatMap { it.items }.single { it.key == key }
    private fun WeekPlan.recommended() = days.flatMap { it.items }.filter { it.kind == WeeklyPlanner.KIND_RECOMMENDED }

    /** The week's core volume is done, so a core session has nothing to train. */
    private fun coreDone(i: WeekPlanInput) = i.copy(done = Groups.FAMILIES.getValue("CORE").associateWith { 30.0 })

    @Test
    fun `an event with nothing to train stays on its day and the week is planned around it`() {
        val e = event(2, SessionType.CORE)
        val w = plan(week(e, change = ::coreDone))
        val item = w.event(e.key)
        item.start shouldBe e.start
        item.type shouldBe "CORE"
        item.reason shouldBe ReasonCode("NOTHING_TO_TRAIN")
        item.direct.shouldBeEmpty()
        item.vhyp.shouldBeEmpty()
        w.visits.fixed shouldBe 1
        w.recommended().shouldNotBeEmpty()
        w.recommendedN shouldBe 1 + w.recommended().size
        w.planDoses.size shouldBe w.recommended().size
    }

    @Test
    fun `an event that can be trained has sets and no reason`() {
        val item = plan(week(event(2, SessionType.LEGS))).event("gym-2")
        item.reason shouldBe null
        item.direct.shouldNotBeEmpty()
    }

    @Test
    fun `too little time is the reason of a short event`() {
        plan(week(event(2, SessionType.LEGS, minutes = 10))).event("gym-2").reason shouldBe ReasonCode("TIME_SHORT")
    }

    @Test
    fun `the earlier of two leg days keeps its session`() {
        val w = plan(week(event(1, SessionType.LEGS), event(2, SessionType.LEGS)), strict)
        w.event("gym-1").reason shouldBe null
        w.event("gym-1").direct.shouldNotBeEmpty()
        w.event("gym-2").reason shouldBe ReasonCode("HEAVY_LOWER_GAP")
        w.event("gym-2").direct.shouldBeEmpty()
    }

    @Test
    fun `as few events as possible lose their session`() {
        // Tuesday's legs are a day from Monday's and from Wednesday's, which are two days apart.
        val w = plan(week(event(0, SessionType.LEGS), event(1, SessionType.LEGS), event(2, SessionType.LEGS)), strict)
        listOf("gym-0", "gym-1", "gym-2").filter { w.event(it).reason != null } shouldContainExactly listOf("gym-1")
    }

    @Test
    fun `the gap rule and a rest window name themselves`() {
        val rule = GapRule(1, listOf("pull_heavy"))
        val gap = week(event(1, SessionType.PULL), event(2, SessionType.PULL)) { it.copy(gapRule = rule, tagRules = listOf(SessionTagRule("pull_heavy", listOf("lats", "upper_back"), 2.0))) }
        plan(gap).event("gym-2").reason shouldBe ReasonCode("GAP_DAY")
        val e = event(2, SessionType.LEGS)
        val test = e.start.plus(Duration.ofHours(18))
        val rest = ContractWindow("rest", e.start.minus(Duration.ofHours(6)), test, "hard", emptyList(), emptyList(), emptyList(), "all_gym", null, emptyMap(), "rest", "TEST")
        plan(week(e) { it.copy(protectedWindows = listOf(rest)) }).event("gym-2").reason shouldBe ReasonCode("REST_BEFORE", mapOf("slot" to "TEST", "when" to test.toString()))
    }

    @Test
    fun `an event without a type loses its session only when no type is possible`() {
        plan(week(event(2, null), change = ::coreDone)).event("gym-2").reason shouldBe null
        val none = plan(week(event(2, null)) { i -> i.copy(done = Groups.CANONICAL.associateWith { 40.0 }) }).event("gym-2")
        none.reason shouldBe ReasonCode("NOTHING_TO_TRAIN")
        none.type shouldBe null
    }

    @Test
    fun `Today trains today's event when tomorrow's loses its session`() {
        val r = today(week(event(0, SessionType.LEGS), event(1, SessionType.LEGS)), params = strict)
        r.verdict shouldBe TodayRecommender.TRAIN
        r.options.single().sessionType shouldBe "LEGS"
        r.weekPlan.event("gym-1").reason shouldBe ReasonCode("HEAVY_LOWER_GAP")
    }

    @Test
    fun `Today rests softly with the reason of its own event`() {
        val short = today(week(event(0, SessionType.LEGS, minutes = 10)))
        short.verdict shouldBe TodayRecommender.REST_SOFT
        short.restReasons.first().code shouldBe "TIME_SHORT"
        val covered = today(week(event(0, SessionType.CORE), change = ::coreDone))
        covered.verdict shouldBe TodayRecommender.REST_SOFT
        covered.restReasons.first().code shouldBe "NOT_NEEDED"
        // More time than the event has makes the session possible again.
        today(week(event(0, SessionType.LEGS, minutes = 10)), chip = 60.0).verdict shouldBe TodayRecommender.TRAIN
    }

    @Test
    fun `Today has an answer when an event later in the week cannot be trained`() {
        for (chip in listOf(null, 30.0, 90.0)) {
            val r = today(week(event(3, SessionType.CORE), change = ::coreDone), chip)
            r.options.shouldNotBeEmpty()
            r.weekPlan.event("gym-3").reason shouldBe ReasonCode("NOTHING_TO_TRAIN")
        }
    }

    @Test
    fun `no generated week fails`() {
        val failed = (120 until 480).filter { n -> runCatching { GeneratedWeeks.solve(n, 300) }.isFailure }
        failed.shouldBeEmpty()
    }
}
