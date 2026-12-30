package dev.fitnessapp.app.uidet

import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.planning.today.Excluded
import dev.fitnessapp.algo.planning.today.PlannedToday
import dev.fitnessapp.algo.planning.today.Reason
import dev.fitnessapp.algo.planning.today.TodayRecommender
import dev.fitnessapp.algo.planning.together.TogetherLane
import dev.fitnessapp.app.together.PlannedVisit
import dev.fitnessapp.app.ui.today.TodayCases
import dev.fitnessapp.app.ui.today.TodayCases.at
import dev.fitnessapp.app.ui.today.TodayCases.case
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** Today's one answer in the situations of the redesign (UX 9.3, D166). */
class UiTodayTest {
    private fun hero(id: String) = case(id).view.hero

    private fun check(id: String, kind: TodayKind, title: String, pills: List<String>, reason: String?, button: String?, weight: StartWeight, action: StartAction) = withClue(id) {
        val h = hero(id)
        h.kind shouldBe kind
        h.title shouldBe title
        h.pills.map { it.text } shouldBe pills
        h.reason shouldBe reason
        h.button shouldBe button
        h.weight shouldBe weight
        h.action shouldBe action
    }

    @Test
    fun `each situation has one title, one reason and one button`() {
        val f = StartWeight.FILLED
        val best = listOf("Nothing planned, this fits best")
        check("challenge", TodayKind.TRAIN, "Session A", listOf("Today 19:45"), null, "Start session A", f, StartAction.SLOT)
        check("late", TodayKind.TRAIN, "Session A", listOf("Planned 19:45, still open"), null, "Start session A", f, StartAction.SLOT)
        check("deload", TodayKind.TRAIN, "Session C", listOf("Today 19:45", "Deload week"), "Half the sets, same weights.", "Start session C", f, StartAction.SLOT)
        check("test", TodayKind.TEST, "Test day", listOf("Today 11:00", "Deload week"), "These tests decide your next block.", "Start test day", f, StartAction.TEST)
        check("gym", TodayKind.TRAIN, "Legs + push", listOf("Today 18:00"), "Quads have had 0 of 6 sets this week.", "Start legs + push", f, StartAction.GENERAL)
        check("open", TodayKind.OPTION, "Legs + push", best, "Quads have had 0 of 6 sets this week.", "Start legs + push", f, StartAction.GENERAL)
        check("close", TodayKind.OPTION, "Legs + push", best, "Legs or push alone are about as good.", "Start legs + push", f, StartAction.GENERAL)
        check("nochallenge", TodayKind.OPTION, "Full body", best, "Chest has had 0 of 10 sets this week.", "Start full body", f, StartAction.GENERAL)
        check("soft", TodayKind.REST, "Rest day", emptyList(), "Legs fit better on Thursday.", "Train anyway", StartWeight.TONAL, StartAction.SHEET)
        check("hard", TodayKind.REST, "Rest day", listOf("Deload week"), "Your test is tomorrow at 11:00. No gym the day before.", "Log a session anyway", StartWeight.TEXT, StartAction.SHEET)
        check("planned-soft", TodayKind.PLANNED_REST, "Better to rest", listOf("Legs + push planned 18:00"), "You are still recovering from yesterday.", "Start anyway", StartWeight.TONAL, StartAction.GENERAL)
        check("planned-hard", TodayKind.PLANNED_REST, "Rest day", listOf("Legs + push planned 15:00", "Deload week"), "Your test is tomorrow at 11:00. No gym the day before.", "Log a session anyway", StartWeight.TEXT, StartAction.SHEET)
        check("live", TodayKind.LIVE, "Session A", listOf("In progress"), null, "Resume session", f, StartAction.RESUME)
        check("done", TodayKind.DONE, "Session A", listOf("Done today"), null, "Start another session", StartWeight.TEXT, StartAction.SHEET)
        check("done-habit", TodayKind.DONE, "Legs + push", listOf("Done today"), null, "Start another session", StartWeight.TEXT, StartAction.SHEET)
        check("new", TodayKind.SETUP, "Set your goals", emptyList(), "Pick what to improve. Your sessions follow.", "Set goals", f, StartAction.GOALS)
        check("injury", TodayKind.TRAIN, "Session A", listOf("Today 19:45", "Elbow protocol"), null, "Start session A", f, StartAction.SLOT)
        check("loading", TodayKind.LOADING, "", emptyList(), null, null, f, StartAction.NONE)
        check("error", TodayKind.ERROR, "No suggestion", emptyList(), "Couldn't work one out. You can still train.", "Choose a session", f, StartAction.SHEET)
    }

    @Test
    fun `a planned session that a rule or the time stops says so (D167)`() {
        fun reason(code: String) = case("planned-soft").inputs.let { i -> UiToday.hero(i.copy(today = i.today!!.copy(restReasons = listOf(Reason(code, 3, emptyMap(), 0.4))))).reason }
        reason("TIME_SHORT") shouldBe "There is too little time for a useful session."
        reason("HEAVY_LOWER_GAP") shouldBe "It is too close to another heavy leg session."
        reason("GAP_DAY") shouldBe "It is too close to another heavy pull session."
        reason("NOT_NEEDED") shouldBe "You are on track for this week."
    }

    @Test
    fun `the facts line of each kind`() {
        hero("challenge").facts shouldBe "One arm heavy · ~80 min"
        hero("open").facts shouldBe "~55 min"
        hero("live").facts shouldBe "32 min · 6 of 18 sets"
        hero("live").progress shouldBe 6f / 18f
        hero("done").facts shouldBe "79 min · 18 sets · 1 new best"
        hero("done-habit").facts shouldBe "56 min · 16 sets"
    }

    @Test
    fun `a card names its exercises without sets or loads, and only sessions that can change offer Change`() {
        hero("open").exercises.map { it.name } shouldBe TodayCases.legsPushBuilt.exercises
        hero("live").exercises.count { it.done } shouldBe 2
        TodayCases.all.filter { it.view.hero.canChange }.map { it.id } shouldContainExactly
            listOf("challenge", "late", "deload", "gym", "open", "close", "nochallenge", "paused", "injury", "everything")
    }

    @Test
    fun `the coming sessions skip today, a blocked day and what lies a week ahead`() {
        hero("soft").coming.map { it.label + " " + it.whenText } shouldBe listOf("Session C Tomorrow 19:45", "Legs Thursday 19:45", "Session A Friday 19:45")
        hero("planned-hard").coming.map { it.label + " " + it.whenText } shouldBe listOf("Test day Tomorrow 11:00")
        hero("done").coming.map { it.label } shouldBe listOf("Session B")
    }

    @Test
    fun `a visit with a friend is a coming session with their name, and planned in the strip`() {
        val general = PlannedVisit("v", "Sanne", at(3, "18:00"), 75, lane = TogetherLane(SessionType.PUSH_LEGS, null, "Legs + push", 0.7, emptyList()))
        val stays = PlannedVisit("w", "Tim", at(4, "19:45"), 90, "e", "A", TogetherLane(null, SessionType.CORE, "Core", 0.7, emptyList()))
        // What comes after the challenge session that stays is no session of its own.
        val week = TodayCases.week(TodayCases.challenge(2, "C"), TodayCases.visit(3, "18:00", "Legs + push", type = "PUSH+LEGS"), TodayCases.challenge(4, "A"), TodayCases.visit(4, "20:50", "Core", "A", "CORE", "w"))
        val i = case("soft").inputs.copy(weeks = listOf(week), visits = listOf(general, stays))
        UiToday.hero(i).coming.map { it.label + " " + it.whenText } shouldBe
            listOf("Session C Tomorrow 19:45", "Legs + push with Sanne Thursday 18:00", "Session A with Tim Friday 19:45")
        UiToday.strip(week, TodayCases.monday.plusDays(1), emptySet())[3].let { it.mark shouldBe StripMark.PLANNED; it.description shouldBe "Thursday, planned" }
    }

    @Test
    fun `the week strip marks trained, planned, suggested, test and rest days`() {
        case("soft").view.strips.single().map { it.mark } shouldBe listOf(
            StripMark.DONE, StripMark.REST, StripMark.PLANNED, StripMark.SUGGESTED, StripMark.PLANNED, StripMark.REST, StripMark.PLANNED,
        )
        case("hard").view.strips.single().last().description shouldBe "Sunday, test day"
        case("soft").view.strips.single()[1].description shouldBe "Tuesday, rest, today"
        UiToday.strip(TodayCases.monday, TodayCases.monday.plusDays(2), setOf(TodayCases.monday)).map { it.mark }.take(3) shouldBe listOf(StripMark.DONE, StripMark.REST, StripMark.REST)
    }

    @Test
    fun `a challenge session that could not be read says so instead of loading for ever`() {
        val w = TodayCases.challengeWeek
        val t = TodayCases.options(2, TodayRecommender.TRAIN, emptyList(), w, planned = PlannedToday("challenge", "C", null, at(2, "19:45"), at(2, "21:15"), "x", "Session C"))
        UiToday.hero(TodayCases.inputs(2, "18:00", w, t)).kind shouldBe TodayKind.ERROR
        UiToday.hero(TodayCases.inputs(2, "18:00", w, t) { copy(challengeRead = false) }).kind shouldBe TodayKind.LOADING
        // A challenge that could not be read is never treated as no challenge.
        UiToday.hero(TodayCases.inputs(2, "18:00", w, t) { copy(challengeFailed = true) }).kind shouldBe TodayKind.ERROR
        val open = case("open").inputs
        UiToday.suggestions(open).isEmpty() shouldBe false
        UiToday.suggestions(open.copy(challengeFailed = true)) shouldBe emptyList()
    }

    // ---- The user's own choice ----

    private fun own(id: String, families: Set<String>, built: BuiltFacts? = BuiltFacts(50, listOf("Row"))): TodayHero {
        val c = case(id)
        return UiToday.hero(c.inputs.copy(own = OwnFacts(SessionNames.mix(families), built, UiToday.pickWarning(c.risk, families))))
    }

    @Test
    fun `an own mix with pull before a challenge session warns and turns the button grey, and never locks`() {
        val h = own("open", setOf("PULL", "LEGS"))
        h.title shouldBe "Legs + pull"
        h.pills.map { it.text } shouldBe listOf("Your choice")
        h.reason shouldBe "Pull today can weaken session C tomorrow."
        h.button shouldBe "Start legs + pull"
        h.weight shouldBe StartWeight.TONAL
        h.action shouldBe StartAction.GENERAL
        own("open", setOf("LEGS", "CORE")).let { it.weight to it.reason } shouldBe (StartWeight.FILLED to null)
    }

    @Test
    fun `an own choice keeps the gym time of a planned day and leaves a challenge session open`() {
        own("gym", setOf("LEGS")).pills.map { it.text } shouldBe listOf("Today 18:00")
        own("challenge", setOf("LEGS")).let { it.pills[0].text to it.reason } shouldBe ("Your choice" to "Session A stays open this week.")
    }

    @Test
    fun `an own choice on a rest day stays a choice against the advice`() {
        own("soft", setOf("LEGS")).weight shouldBe StartWeight.TONAL
        own("hard", setOf("LEGS")).let { it.hard to it.reason } shouldBe (true to "Breaks the rest day before your test.")
        UiToday.hardBanner(case("hard").inputs.today) shouldBe "This breaks the rest day before your test."
    }

    @Test
    fun `a running session hides the own choice`() {
        own("live", setOf("LEGS")).kind shouldBe TodayKind.LIVE
    }

    // ---- The Change and Custom sheets ----

    @Test
    fun `the suggestions are the challenge session, or the engine's options with its choice first`() {
        UiToday.suggestions(case("challenge").inputs).map { it.title to it.minutes } shouldBe listOf("Session A" to 80)
        UiToday.suggestions(case("open").inputs).map { it.title to it.minutes } shouldBe listOf("Legs + push" to 55, "Legs" to 45, "Push" to 40)
        UiToday.suggestions(case("soft").inputs).map { it.type } shouldBe listOf(SessionType.LEGS.code)
        listOf("hard", "planned-hard", "done", "new", "loading", "error").forEach { withClue(it) { UiToday.suggestions(case(it).inputs).shouldBeEmpty() } }
    }

    @Test
    fun `not today names the part and the session it waits for`() {
        val i = case("open").inputs
        UiToday.notToday(i.today!!.excluded, 2, i.now, i.zone) shouldBe "Not today: pull (session C tomorrow)"
        UiToday.notToday(emptyList(), 2, i.now, i.zone).shouldBeNull()
        val gap = Excluded("upper_back", "GAP_DAY", 1, mapOf("slot" to "C"))
        UiToday.notToday(i.today.excluded + gap, 2, i.now, i.zone) shouldBe "Not today: pull (session C tomorrow)"
        UiToday.notToday(listOf(gap), 2, i.now, i.zone) shouldBe "Not today: heavy pull (next to session C)"
        val test = Excluded("PULL", "PROTECT_REST", 1, mapOf("slot" to "TEST", "when" to at(3, "11:00").toString()))
        UiToday.notToday(listOf(test), 2, i.now, i.zone) shouldBe "Not today: pull (test on Thursday)"
    }

    @Test
    fun `the pull warning follows the nearest challenge session and nothing else gets one`() {
        fun text(id: String) = UiToday.pickWarning(case(id).risk, "PULL")?.let { it.hint to it.text }
        text("challenge") shouldBe ("Session A today" to "Session A today already trains pull.")
        text("done") shouldBe ("Trained today" to "You already trained pull today in session A.")
        text("open") shouldBe ("Session C tomorrow" to "Pull today can weaken session C tomorrow.")
        text("hard") shouldBe ("Test tomorrow" to "Pull today can lower your test result.")
        text("planned-soft") shouldBe ("Session B yesterday" to "You are still recovering from session B.")
        text("injury") shouldBe ("Light only" to "Elbow protocol: only light two-arm pulls.")
        text("nochallenge").shouldBeNull()
        listOf("LEGS", "PUSH", "CORE").forEach { UiToday.pickWarning(case("open").risk, it).shouldBeNull() }
    }

    @Test
    fun `volume rounds so that an open group never reads as met`() {
        val i = case("open").inputs
        fun line(done: String, target: String) = UiToday.sentence(Reason("VOLUME_DEFICIT", 3, mapOf("group" to "quads", "done" to done, "target" to target), 0.5), i)
        line("5.99", "6") shouldBe "Quads have had 5 of 6 sets this week."
        line("3.42", "9.6") shouldBe "Quads have had 3 of 10 sets this week."
    }
}
