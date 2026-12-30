package dev.fitnessapp.app.ui.today

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Schedule
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.planning.today.Excluded
import dev.fitnessapp.algo.planning.today.PlannedToday
import dev.fitnessapp.algo.planning.today.Reason
import dev.fitnessapp.algo.planning.today.RestAdvice
import dev.fitnessapp.algo.planning.today.TodayOption
import dev.fitnessapp.algo.planning.today.TodayOptions
import dev.fitnessapp.algo.planning.today.TodayRecommender
import dev.fitnessapp.algo.planning.weekplan.Band
import dev.fitnessapp.algo.planning.weekplan.FixedItem
import dev.fitnessapp.algo.planning.weekplan.PlanDay
import dev.fitnessapp.algo.planning.weekplan.PlanItem
import dev.fitnessapp.algo.planning.weekplan.Visits
import dev.fitnessapp.algo.planning.weekplan.WeekPlan
import dev.fitnessapp.algo.planning.weekplan.WeeklyPlanner
import dev.fitnessapp.app.uidet.BuiltFacts
import dev.fitnessapp.app.uidet.HeroLine
import dev.fitnessapp.app.uidet.HeroPill
import dev.fitnessapp.app.uidet.PickRisk
import dev.fitnessapp.app.uidet.PillTone
import dev.fitnessapp.app.uidet.SessionFacts
import dev.fitnessapp.app.uidet.SlotFacts
import dev.fitnessapp.app.uidet.TodayInputs
import dev.fitnessapp.app.uidet.UiToday
import dev.fitnessapp.app.uidet.UiTodayCard
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * The situations of the Today redesign (D166), each as the planner's output and the facts around it: the sample week
 * Mon 4 - Sun 10 January 2027 with challenge sessions C Wed 19:45, A Fri 19:45 and B (or the test) Sun 11:00.
 */
internal object TodayCases {
    val zone: ZoneId = ZoneId.of("Europe/Amsterdam")
    val monday: LocalDate = LocalDate.parse("2027-01-04")
    private val params = ParamView.fromParamsFile(requireNotNull(javaClass.getResource("/fitness/params/default-params-1.0.11.json")).readText(Charsets.UTF_8))
    val labels: (String) -> String = { it.replace('_', ' ').replaceFirstChar(Char::uppercase) }

    /** One situation: what [UiToday] reads and what the screen shows around the card. */
    class Case(val id: String, val inputs: TodayInputs, val view: TodayView, val risk: PickRisk? = null)

    fun at(day: Int, t: String): Instant = Week.atLocal(monday.plusDays(day.toLong()), LocalTime.parse(t), zone)

    private fun item(kind: String, day: Int, t: String, label: String, slot: String? = null, type: String? = null, min: Long = 90) =
        PlanItem("$kind:$day", kind, slot, type, label, at(day, t), at(day, t).plusSeconds(min * 60), min.toDouble(), writePolicy = "never", source = "weekplan")

    fun challenge(day: Int, slot: String, t: String = "19:45") = day to item(FixedItem.KIND_CHALLENGE, day, t, "Session $slot", slot)
    private fun test(day: Int) = day to item(FixedItem.KIND_TEST, day, "11:00", "Test day", "TEST", min = 120)
    private fun gym(day: Int, t: String, type: String) = day to item(FixedItem.KIND_PLANNED_GYM, day, t, "Planned gym", type = type)
    private fun suggested(day: Int, label: String, type: String, t: String = "19:45") = day to item(WeeklyPlanner.KIND_RECOMMENDED, day, t, label, type = type)
    fun visit(day: Int, t: String, label: String, slot: String? = null, type: String? = null, id: String = "v") = day to item(FixedItem.KIND_VISIT, day, t, label, slot, type).copy(key = "visit:$id")
    private fun done(day: Int, label: String = "Gym session", slot: String? = null) = day to item(if (slot != null) FixedItem.KIND_DONE else FixedItem.KIND_DONE_GENERAL, day, "18:00", label, slot, min = 60)

    fun week(vararg items: Pair<Int, PlanItem>, blocked: Int? = null): WeekPlan = WeekPlan(
        "2027-W01", "id", false,
        (0..6).map { d -> PlanDay(monday.plusDays(d.toLong()), if (d == blocked) "blocked" else "free", items.filter { it.first == d }.map { it.second }, null) },
        Visits(1, 2, 1, 4), 4, emptyMap(), 4.0, emptyMap(), Band(4.0, 0.05, 1, "only"), emptyList(), emptyList(), 1, 1, false, emptyList(),
    )

    val challengeWeek = week(challenge(2, "C"), challenge(4, "A"), challenge(6, "B", "11:00"))

    private fun opt(type: SessionType, label: String, score: Double, min: Double, vararg reasons: Reason) =
        TodayOption("opt:${type.code}", type.code, label, score, score - 0.5, min, emptyMap(), emptyMap(), null, reasons.toList())

    private val volume = Reason("VOLUME_DEFICIT", 3, mapOf("group" to "quads", "done" to "0.4", "after" to "5", "target" to "6"), 0.6)
    private val legsPush = opt(SessionType.PUSH_LEGS, "Legs + push", 1.0, 55.0, volume)
    private val legs = opt(SessionType.LEGS, "Legs", 0.6, 45.0)
    private val push = opt(SessionType.PUSH, "Push", 0.55, 40.0)
    private val full = opt(SessionType.FULL, "Legs + push + pull", 1.0, 60.0, Reason("VOLUME_DEFICIT", 3, mapOf("group" to "chest", "done" to "0", "target" to "9.6"), 0.6))

    private fun protect(slot: String, day: Int) =
        listOf(Excluded("PULL", "PROTECT_REST", 1, mapOf("family" to "PULL", "groups" to "lats,biceps,forearms", "slot" to slot, "when" to at(day, "19:45").toString())))

    fun options(
        day: Int, verdict: String, options: List<TodayOption>, week: WeekPlan, rest: List<Reason> = emptyList(), planned: PlannedToday? = null, excluded: List<Excluded> = emptyList(),
    ) = TodayOptions(
        monday.plusDays(day.toLong()), 75.0, "default", verdict, planned, options, options.firstOrNull()?.optionId, rest,
        RestAdvice(verdict != TodayRecommender.TRAIN, verdict == TodayRecommender.REST_HARD, rest.firstOrNull()?.code, emptyMap()), excluded, "id", week,
    )

    private fun plannedGym(day: Int, t: String, type: SessionType, min: Long = 85) =
        PlannedToday("general", null, type.code, at(day, t), at(day, t).plusSeconds(min * 60), "a1", "Gym")

    fun inputs(day: Int, now: String, week: WeekPlan, today: TodayOptions?, finished: Boolean = false, more: TodayInputs.() -> TodayInputs = { this }): TodayInputs {
        val t = at(day, now)
        return TodayInputs(
            t, zone, today, today?.let { UiTodayCard.card(it, false, finished, false, false, t, zone, params, labels) }, weeks = listOf(week), groupLabel = labels,
        ).more()
    }

    private val legsPushList = listOf("Leg press", "Bulgarian split squat", "Chest press", "Lateral raise", "Leg curl", "Calf raise")
    val legsPushBuilt = BuiltFacts(55, legsPushList)
    private val sessionA = listOf("Assisted one-arm pull-up", "One-arm negative", "Weighted pull-up", "Assisted top hold", "90° hold", "Straight-arm hold", "Pallof press")

    fun slot(name: String, theme: String?, day: Int, t: String, min: Int, exercises: List<String>, test: Boolean = false, note: String? = null) =
        SlotFacts(name, theme, at(day, t), min, test, false, exercises, note)

    private fun hang(measure: Boolean = false, status: String? = null, done: Boolean = false) =
        HabitRowUi("daily_hang", "Two-arm hang", "17:15", "4-5 sets, 2-3 min total", status, done, if (status == null && !done) HabitAction.QUICK else HabitAction.NONE, false, measure)

    private val plank = HabitRowUi("plank", "One-arm plank", "17:30", "3 sets × 20 s/side", null, false, HabitAction.START, true, false)
    private val skipped = hang(status = "skipped: session A today")

    val oap = PickRisk(setOf("PULL"))
    private val deload = HeroPill("Deload week")

    private fun case(
        id: String, i: TodayInputs, habits: List<HabitRowUi> = emptyList(), trained: Map<Int, List<String>> = emptyMap(), risk: PickRisk? = oap,
        view: TodayView.() -> TodayView = { this },
    ): Case {
        val date = Week.localDate(i.now, zone)
        val strip = i.weeks.map { UiToday.strip(it, date, emptySet()) }
        val r = UiToday.risk(risk, i.weeks, trained.mapKeys { monday.plusDays(it.key.toLong()) }, date, "TEST")
        return Case(id, i, TodayView(date, UiToday.hero(i), strip, habits = habits, bodyweight = "78.4 kg").view(), r)
    }

    private fun hard(day: Int) = listOf(Reason("REST_BEFORE", 1, mapOf("slot" to "TEST", "when" to at(day + 1, "11:00").toString()), 1.0))

    val all: List<Case> = buildList {
        val fri = week(done(0), done(2, slot = "C"), challenge(4, "A"), challenge(6, "B", "11:00"))
        val chToday = options(4, TodayRecommender.TRAIN, listOf(legs), fri, planned = PlannedToday("challenge", "A", null, at(4, "19:45"), at(4, "21:15"), "x", "Session A"))
        val a = slot("Session A", "One arm heavy", 4, "19:45", 80, sessionA)
        add(case("challenge", inputs(4, "18:05", fri, chToday) { copy(slot = a) }, listOf(skipped)))
        add(case("late", inputs(4, "22:10", fri, chToday) { copy(slot = a) }, listOf(skipped)))
        val deloadWeek = week(done(0), challenge(2, "C"), challenge(4, "A"), test(6), blocked = 5)
        add(
            case(
                "deload",
                inputs(2, "18:40", deloadWeek, options(2, TodayRecommender.TRAIN, listOf(legs), deloadWeek, planned = PlannedToday("challenge", "C", null, at(2, "19:45"), at(2, "21:15"), "x", "Session C"))) {
                    copy(slot = slot("Session C", "Volume and technique", 2, "19:45", 50, listOf("Assisted one-arm pull-up", "Weighted pull-up", "One-arm scap pull", "One-arm dead hang", "Pallof press"), note = "Half the sets, same weights."), mode = deload)
                },
                listOf(skipped),
            ),
        )
        val testWeek = week(done(0), done(2, slot = "C"), done(4, slot = "A"), test(6), blocked = 5)
        add(
            case(
                "test",
                inputs(6, "10:20", testWeek, options(6, TodayRecommender.TRAIN, emptyList(), testWeek, planned = PlannedToday("test", "TEST", null, at(6, "11:00"), at(6, "13:00"), "x", "Test day"))) {
                    copy(slot = slot("Test day", null, 6, "11:00", 110, listOf("Weighted pull-up", "Max strict pull-ups", "One-arm dead hang", "Top hold", "Assisted one-arm pull-up"), test = true, note = "Half the sets, same weights."), mode = deload)
                },
                listOf(hang(status = "skipped: test day")),
            ),
        )
        val thu = week(done(2, slot = "C"), gym(3, "18:00", "PUSH+LEGS"), challenge(4, "A"), challenge(6, "B", "11:00"))
        add(
            case(
                "gym",
                inputs(3, "16:30", thu, options(3, TodayRecommender.TRAIN, listOf(legsPush, legs, push), thu, planned = plannedGym(3, "18:00", SessionType.PUSH_LEGS), excluded = protect("A", 4))) { copy(built = legsPushBuilt) },
                listOf(hang()), mapOf(2 to listOf("C")),
            ),
        )
        val tue = week(suggested(1, "Legs + push", "PUSH+LEGS"), challenge(2, "C"), challenge(4, "A"), challenge(6, "B", "11:00"))
        val open = inputs(1, "17:20", tue, options(1, TodayRecommender.TRAIN, listOf(legsPush, legs, push), tue, excluded = protect("C", 2))) { copy(built = legsPushBuilt) }
        add(case("open", open, listOf(hang(measure = true), plank)))
        val close = options(1, TodayRecommender.TRAIN, listOf(legsPush, legs.copy(score = 0.97), push.copy(score = 0.96)), tue, excluded = protect("C", 2))
        add(case("close", inputs(1, "17:05", tue, close) { copy(built = legsPushBuilt) }, listOf(hang())))
        val free = week(suggested(1, "Legs + push + pull", "FULL"), suggested(3, "Legs + push + pull", "FULL"), suggested(5, "Legs + push + pull", "FULL", "10:00"))
        val fullBody = inputs(1, "17:30", free, options(1, TodayRecommender.TRAIN, listOf(full, legs, push), free)) { copy(built = BuiltFacts(60, listOf("Leg press", "Chest press", "Seated row", "Leg curl", "Lateral raise"))) }
        add(case("nochallenge", fullBody, risk = null) { copy(bodyweight = "61.2 kg") })
        add(case("paused", fullBody, risk = null) { copy(notices = listOf(NoticeUi("One-arm pull-up is paused", Icons.Rounded.Pause, "Open"))) })
        val softWeek = week(done(0), challenge(2, "C"), suggested(3, "Legs", "LEGS"), challenge(4, "A"), challenge(6, "B", "11:00"))
        add(
            case(
                "soft",
                inputs(1, "17:00", softWeek, options(1, TodayRecommender.REST_SOFT, listOf(legs), softWeek, listOf(Reason("BETTER_OTHER_DAY", 3, mapOf("type" to "Legs", "day" to "THURSDAY"), 0.1)), excluded = protect("C", 2))),
                listOf(hang(), plank),
            ) { copy(instead = "session C") },
        )
        add(case("hard", inputs(5, "10:15", testWeek, options(5, TodayRecommender.REST_HARD, emptyList(), testWeek, hard(5))) { copy(mode = deload) }, listOf(hang()), mapOf(4 to listOf("A"))))
        val monWeek = week(gym(0, "18:00", "PUSH+LEGS"), challenge(2, "C"), suggested(3, "Legs + push", "PUSH+LEGS"), challenge(4, "A"), challenge(6, "B", "11:00"))
        add(
            case(
                "planned-soft",
                inputs(0, "16:40", monWeek, options(0, TodayRecommender.REST_SOFT, listOf(legsPush), monWeek, listOf(Reason("RECOVERING", 3, emptyMap(), 0.2)), plannedGym(0, "18:00", SessionType.PUSH_LEGS))) { copy(trainedYesterday = true, built = legsPushBuilt) },
                listOf(hang()), mapOf(-1 to listOf("B")),
            ),
        )
        val hardPlanned = week(done(0), done(2, slot = "C"), done(4, slot = "A"), gym(5, "15:00", "PUSH+LEGS"), test(6), blocked = 5)
        add(
            case(
                "planned-hard",
                inputs(5, "13:00", hardPlanned, options(5, TodayRecommender.REST_HARD, emptyList(), hardPlanned, hard(5), plannedGym(5, "15:00", SessionType.PUSH_LEGS))) { copy(mode = deload) }, listOf(hang()),
            ),
        )
        add(case("live", inputs(4, "20:19", fri, null) { copy(live = SessionFacts("Session A", 32, 6, 18, exercises = sessionA.mapIndexed { n, e -> HeroLine(e, done = n < 2) })) }, listOf(skipped)))
        val doneWeek = week(done(0), done(2, slot = "C"), done(4, slot = "A"), challenge(6, "B", "11:00"))
        add(
            case(
                "done", inputs(4, "21:25", doneWeek, options(4, TodayRecommender.TRAIN, listOf(legs), doneWeek), finished = true) { copy(finished = SessionFacts("Session A", 79, 18, bests = 1), slot = a.copy(done = true)) },
                listOf(skipped), mapOf(4 to listOf("A")),
            ),
        )
        val doneThu = week(done(2, slot = "C"), done(3), challenge(4, "A"), challenge(6, "B", "11:00"))
        add(case("done-habit", inputs(3, "13:10", doneThu, options(3, TodayRecommender.TRAIN, listOf(legs), doneThu), finished = true) { copy(finished = SessionFacts("Legs + push", 56, 16)) }, listOf(hang())))
        add(case("new", inputs(0, "10:05", week(), null) { copy(setup = true) }, risk = null) { copy(timesSet = false, bodyweight = null) })
        val protocol = HeroPill("Elbow protocol", PillTone.SAFETY)
        add(
            case(
                "injury",
                inputs(4, "18:05", fri, chToday) { copy(slot = slot("Session A", "Lighter version", 4, "19:45", 35, listOf("Two-arm pulldown", "Wrist extension", "Pallof press")), mode = protocol) },
                listOf(hang(status = "off: elbow protocol")), risk = oap.copy(protocol = "Elbow protocol", oneArmBan = true),
            ) { copy(safety = "Elbow protocol · day 3 of 14" to "No one-arm pulls, only light two-arm ones.") },
        )
        val busyWeek = week(done(0), gym(1, "18:00", "PUSH+LEGS"), challenge(2, "C"), challenge(4, "A"), challenge(6, "B", "11:00"))
        add(
            case(
                "everything",
                inputs(1, "17:20", busyWeek, options(1, TodayRecommender.TRAIN, listOf(legsPush, legs, push), busyWeek, planned = plannedGym(1, "18:00", SessionType.PUSH_LEGS), excluded = protect("C", 2))) { copy(built = legsPushBuilt) },
                listOf(hang(measure = true), plank),
            ) {
                copy(
                    bodyweightAge = "23 days ago",
                    notices = listOf(
                        NoticeUi("Notifications are off: the rest alarm cannot show", Icons.Rounded.NotificationsOff, "Fix", alert = true),
                        NoticeUi("3 changes could not be uploaded", Icons.Rounded.CloudOff, "Details", alert = true),
                        NoticeUi("When do you usually train?", Icons.Rounded.Schedule, "Set"),
                    ),
                )
            },
        )
        add(case("loading", inputs(1, "17:20", tue, null) { copy(challengeRead = false) }, listOf(hang(), plank)))
        add(case("error", inputs(1, "17:20", tue, null) { copy(failed = true) }, listOf(hang(), plank)))
    }

    fun case(id: String): Case = all.single { it.id == id }
}
