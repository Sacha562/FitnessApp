package dev.fitnessapp.app.uidet

import dev.fitnessapp.app.ui.today.TodayCases
import dev.fitnessapp.app.ui.today.TodayCases.case
import dev.fitnessapp.app.ui.today.VisitDays
import io.kotest.assertions.withClue
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** Today's card on the day of a visit with a friend (UX 28.5). */
class UiTodayVisitTest {
    private val built = BuiltFacts(45, listOf("Leg press", "Leg curl"))

    private fun hero(id: String, v: TodayVisit, own: OwnFacts? = null, more: TodayInputs.() -> TodayInputs = { this }) =
        UiToday.hero(case(id).inputs.copy(visit = v, own = own).more())

    private fun check(h: TodayHero, title: String, pills: List<String>, facts: String, reason: String?, exercises: List<String>, weight: StartWeight = StartWeight.FILLED) = withClue(title) {
        h.kind shouldBe TodayKind.VISIT
        h.title shouldBe title
        h.pills.map { it.text } shouldBe pills
        h.facts shouldBe facts
        h.reason shouldBe reason
        h.exercises.map { it.name } shouldBe exercises
        h.button shouldBe "Start with Sanne"
        h.action shouldBe StartAction.VISIT
        h.weight shouldBe weight
        h.canChange shouldBe true
    }

    @Test
    fun `the card carries the plan for both`() {
        val free = VisitDays.free
        val names = listOf("Bench press", "Bulgarian split squat", "Chest press machine", "Leg extension", "Triceps pushdown, rope", "Dumbbell lateral raise")
        check(hero("gym", free), "Legs + push", listOf("Today 18:00"), "With Sanne · ~75 min", free.plan!!.sentence, names)
        hero("gym", free).visit shouldBe "See the plan"
        // Once the friend has begun that is on the card, and after the agreed time it stays open for the rest of the day.
        hero("gym", free.copy(started = true)).pills.map { it.text to it.tone } shouldBe listOf("Today 18:00" to PillTone.PLAIN, "Sanne has started" to PillTone.FRIEND)
        hero("gym", free) { copy(now = TodayCases.at(3, "19:20")) }.pills.single().text shouldBe "Planned 18:00, still open"
        // It needs nothing of the week planner, and is there although the user trained this morning.
        hero("gym", free) { copy(today = null, card = null) }.title shouldBe "Legs + push"
        hero("done-habit", free.copy(start = TodayCases.at(3, "18:00"))).kind shouldBe TodayKind.VISIT
    }

    @Test
    fun `a challenge session that stays has its name, and what both do after it`() {
        val h = hero("challenge", VisitDays.stays)
        check(h, "Session A", listOf("Today 19:45"), "With Sanne · ~90 min", VisitDays.stays.plan!!.sentence, VisitDays.stays.plan!!.rows.map { it.name })
        h.exercises.map { it.name }.takeLast(2) shouldBe listOf("45° leg press", "Lying leg curl")
        // Without a plan it is the session alone.
        val alone = VisitDays.stays.copy(plan = null, note = "There is no plan for you two.")
        check(hero("challenge", alone), "Session A", listOf("Today 19:45"), "With Sanne · ~80 min", "There is no plan for you two.", case("challenge").inputs.slot!!.exercises)
        hero("challenge", alone).visit shouldBe "Open the visit"
        hero("deload", alone).pills.last().text shouldBe "Deload week"
    }

    @Test
    fun `without a plan it is the user's own session at that time, and the card says why`() {
        val v = VisitDays.noPlan
        check(hero("gym", v), "Legs + push", listOf("Today 18:00"), "With Sanne · ~55 min", v.note, TodayCases.legsPushBuilt.exercises)
        // The engine would rather rest: two people have agreed, so it is the user's call.
        check(hero("planned-soft", v.copy(start = TodayCases.at(0, "18:00"))), "Legs + push", listOf("Today 18:00"), "With Sanne · ~55 min", v.note, TodayCases.legsPushBuilt.exercises, StartWeight.TONAL)
        hero("gym", v) { copy(today = null, card = null) }.kind shouldBe TodayKind.LOADING
        hero("gym", v) { copy(today = null, card = null, failed = true) }.let { listOf(it.title, it.button, it.reason) to it.action } shouldBe (listOf("Gym", "Choose a session", v.note) to StartAction.SHEET)
    }

    @Test
    fun `nothing flickers before the visits are read, and a running session comes first`() {
        hero("gym", VisitDays.free) { copy(visit = null, visitRead = false) }.kind shouldBe TodayKind.LOADING
        hero("live", VisitDays.stays).kind shouldBe TodayKind.LIVE
    }

    @Test
    fun `the test, the rest day before it and an unreadable challenge go first`() {
        val at = VisitDays.free.copy(closed = true)
        hero("test", at) shouldBe UiToday.hero(case("test").inputs)
        hero("test", VisitDays.free) shouldBe UiToday.hero(case("test").inputs)
        hero("hard", at) shouldBe UiToday.hero(case("hard").inputs)
        hero("gym", VisitDays.free) { copy(challengeFailed = true) }.kind shouldBe TodayKind.ERROR
        UiToday.suggestions(case("hard").inputs.copy(visit = at)) shouldBe emptyList()
    }

    @Test
    fun `an own choice takes the place of the own session, and stands next to a plan for two`() {
        val legs = OwnFacts("Legs", built)
        check(hero("gym", VisitDays.noPlan, legs), "Legs", listOf("Today 18:00"), "With Sanne · ~45 min", VisitDays.noPlan.note, built.exercises)
        check(
            hero("gym", VisitDays.noPlan, OwnFacts("Pull", built, PickWarning("Session A tomorrow", "Pull today can weaken session A tomorrow."))),
            "Pull", listOf("Today 18:00"), "With Sanne · ~45 min", "Pull today can weaken session A tomorrow.", built.exercises, StartWeight.TONAL,
        )
        fun aside(h: TodayHero) = listOf(h.pills.single().text, h.reason, h.button, h.visit) to h.action
        aside(hero("gym", VisitDays.free, legs)) shouldBe (listOf("Your choice", "You still train with Sanne at 18:00.", "Start legs", null) to StartAction.GENERAL)
        aside(hero("challenge", VisitDays.stays.copy(plan = null), legs)) shouldBe (listOf("Your choice", "You still train with Sanne at 19:45.", "Start legs", null) to StartAction.GENERAL)
        hero("gym", VisitDays.free, legs) { copy(now = TodayCases.at(3, "20:00")) }.reason shouldBe "Your visit with Sanne stays open today."
    }

    @Test
    fun `Change offers the plan with the friend first`() {
        fun offered(id: String, v: TodayVisit) = UiToday.suggestions(case(id).inputs.copy(visit = v)).map { it.title to it.minutes }
        offered("gym", VisitDays.free) shouldBe listOf("With Sanne" to 75, "Legs + push" to 55, "Legs" to 45)
        offered("challenge", VisitDays.stays) shouldBe listOf("With Sanne" to 90)
        offered("gym", VisitDays.noPlan) shouldBe listOf("Legs + push" to 55, "Legs" to 45, "Push" to 40)
        UiToday.suggestions(case("gym").inputs.copy(visit = VisitDays.free)).first().type.shouldBeNull()
    }
}
