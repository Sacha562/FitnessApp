package dev.fitnessapp.app.ui.together

import dev.fitnessapp.app.together.DayBlock
import dev.fitnessapp.app.together.VisitDay
import dev.fitnessapp.app.uidet.OwnSession
import dev.fitnessapp.app.uidet.SessionMove
import dev.fitnessapp.app.uidet.UiVisit
import dev.fitnessapp.app.uidet.VisitDraft
import dev.fitnessapp.app.uidet.VisitFacts
import dev.fitnessapp.data.together.DayChoice
import dev.fitnessapp.data.together.JointPlan
import dev.fitnessapp.data.together.LastStep
import dev.fitnessapp.data.together.OtherChoice
import dev.fitnessapp.data.together.OwnPart
import dev.fitnessapp.data.together.StepKind
import dev.fitnessapp.data.together.Visit
import dev.fitnessapp.data.together.VisitState
import dev.fitnessapp.data.together.VisitTime
import dev.fitnessapp.data.together.Who
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Every state of the page of a visit (UX 28.3, 28.4) on Tuesday 1 December 2026, 10:00. The user usually trains on Tuesday and
 * Thursday at 18:00, has challenge sessions C on Wednesday and A on Friday at 19:45, a test on Sunday with a rest day before it,
 * a visit with Tim on Monday 7 and a gym session of their own on Tuesday 8 at 17:30. Made-up names.
 */
internal object VisitCases {
    val zone: ZoneId = ZoneId.of("Europe/Amsterdam")
    val today: LocalDate = LocalDate.parse("2026-12-01")
    val now: Instant = at("2026-12-01T10:00")
    const val SANNE = "22222222-2222-4222-8222-222222222222"
    const val TIM = "33333333-3333-4333-8333-333333333333"
    private const val OAP = "01a1644f-082d-7558-9faa-e8ad8f69ce30"

    fun at(local: String): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()

    fun time(local: String, minutes: Int = 75) = VisitTime(local.substringBefore('T'), at(local).toEpochMilli(), minutes)

    val days: List<VisitDay> = (0L..12L).map { today.plusDays(it) }.map { d ->
        val usual = LocalTime.of(18, 0).takeIf { d.dayOfWeek.value == 2 || d.dayOfWeek.value == 4 }
        when (d.toString()) {
            "2026-12-02" -> VisitDay(d, enrollmentId = OAP, slot = "C", gymAt = LocalTime.of(19, 45))
            "2026-12-04" -> VisitDay(d, enrollmentId = OAP, slot = "A", gymAt = LocalTime.of(19, 45))
            "2026-12-05" -> VisitDay(d, DayBlock.RestBeforeTest)
            "2026-12-06" -> VisitDay(d, DayBlock.Test)
            "2026-12-07" -> VisitDay(d, DayBlock.Taken("Tim"))
            "2026-12-08" -> VisitDay(d, gymAt = LocalTime.of(17, 30), usual = usual)
            else -> VisitDay(d, usual = usual)
        }
    }
    val needs = mapOf(LocalDate.parse("2026-12-02") to 80, LocalDate.parse("2026-12-04") to 82)

    fun day(date: String): VisitDay = days.single { it.date.toString() == date }

    fun draft(local: String, minutes: Int = 75, wish: Set<String> = emptySet(), other: Boolean = false): VisitDraft = LocalDateTime.parse(local).let {
        UiVisit.fit(VisitDraft(it.toLocalDate(), it.toLocalTime(), minutes, wish, other), days.firstOrNull { d -> d.date == it.toLocalDate() }, needs)
    }

    /** A visit that this user ([invited]) or Sanne started, for the terms [time]. */
    fun visit(time: VisitTime, invited: Boolean = true, own: OwnPart = OwnPart(), friendWish: Set<String> = emptySet()) =
        Visit("v", SANNE, invited, VisitState.OPEN, 1, time, asked = time, askedBy = if (invited) Who.ME else Who.FRIEND, own = own, friendWish = friendWish)
            .after(StepKind.INVITE, if (invited) Who.ME else Who.FRIEND)

    /** The visit after somebody suggested [time] instead. It replaces what was agreed, or else what the other person asked for last. */
    fun Visit.suggested(time: VisitTime, by: Who) = copy(
        terms = terms + 1, time = if (stands) this.time else time, asked = time, askedBy = by, before = if (stands) this.time else if (by == askedBy) before else asked,
    ).after(StepKind.PROPOSE, by)

    fun Visit.yes() = copy(state = VisitState.AGREED, agreedTerms = terms, time = asked!!, asked = null, before = null).after(StepKind.ACCEPT, other(askedBy))

    /** The visit after a change was refused, or taken back by the one who asked for it. */
    fun Visit.kept(by: Who = other(askedBy)) = copy(asked = null, before = null).after(StepKind.KEEP, by)

    /** Without [by] nobody closed it: it was not answered in time. */
    fun Visit.closed(by: Who?) = copy(state = VisitState.CLOSED, asked = null, closedBy = by).let { if (by == null) it else it.after(StepKind.CLOSE, by) }

    private fun Visit.after(kind: StepKind, by: Who) = copy(last = LastStep("$terms ${kind.code}", kind, by))

    private fun other(who: Who) = if (who == Who.ME) Who.FRIEND else Who.ME

    /** Its plan is there and checked; what it says is in [PlanCases]. */
    fun Visit.planned() = copy(plan = JointPlan(1, terms, 1, 1, true, JsonObject(emptyMap())), own = own.copy(used = 1))

    /** What the other choice about the challenge session would bring, for the plan of [planned]. */
    private fun OwnPart.otherwise(together: Int, near: Int, total: Int) = copy(otherChoice = OtherChoice("1/1/1", together, near, total))

    /** What the page reads for [v]; what the user may choose is what is on the table unless [draft] says otherwise. */
    fun facts(v: Visit?, draft: VisitDraft? = v?.let { UiVisit.of(it, days, needs, this.now, zone) }, now: Instant = this.now, more: VisitFacts.() -> VisitFacts = { this }) =
        VisitFacts(now, zone, "Sanne", v, draft = draft, days = days, needs = needs).more()

    /** One state: its name, and what the page reads. */
    class Case(val id: String, val facts: VisitFacts)

    private val thursday = time("2026-12-03T18:00")
    private val yesterday = time("2026-11-30T18:00")
    private val thisMorning = time("2026-12-01T09:00")
    private val legsPush = OwnPart(setOf("LEGS", "PUSH"))
    private val staysC = OwnPart(days = mapOf("2026-12-02" to DayChoice(OAP, "C")))
    private val otherC = OwnPart(setOf("LEGS"), days = mapOf("2026-12-02" to DayChoice(OAP, "C", other = true)))
    private val wednesday = time("2026-12-02T19:45", 90)
    private val tonight = time("2026-12-01T18:00")
    private val toThursday = SessionMove.To(LocalDate.parse("2026-12-03"))
    private fun VisitFacts.free() = copy(title = "Legs + push", plan = PlanCases.free())

    val all: List<Case> = listOf(
        Case("no_friend", facts(null) { copy(friend = null) }),
        Case("make", facts(null, draft("2026-12-03T18:00"))),
        Case("make_challenge", facts(null, draft("2026-12-02T19:45", wish = setOf("LEGS")))),
        Case("make_challenge_other", facts(null, draft("2026-12-02T19:45", wish = setOf("LEGS", "PUSH"), other = true)) { copy(move = SessionMove.To(LocalDate.parse("2026-12-03"))) }),
        Case("make_challenge_left_out", facts(null, draft("2026-12-04T19:45", other = true)) { copy(move = SessionMove.LeftOut) }),
        Case("make_own_session", facts(null, draft("2026-12-08T17:30", 60))),
        Case("make_unread", facts(null, draft("2026-12-03T18:00")) { copy(unread = true) }),
        Case("wait", facts(visit(thursday, own = legsPush))),
        Case("wait_change", facts(visit(thursday).yes().suggested(time("2026-12-03T18:30", 60), Who.ME))),
        // The two did not go on the day they had agreed on, and the change of it is still open.
        Case("wait_passed", facts(visit(yesterday).yes().suggested(thursday, Who.ME))),
        Case("answer", facts(visit(thursday, invited = false, friendWish = setOf("LEGS", "CORE")))),
        Case("answer_anything", facts(visit(time("2026-12-01T18:00", 45), invited = false))),
        // Sanne changed the invite before it was answered.
        Case("answer_changed", facts(visit(thursday, invited = false).suggested(time("2026-12-03T19:00"), Who.FRIEND))),
        Case("answer_other_day", facts(visit(thursday, invited = false), draft("2026-12-10T18:00", 60))),
        Case("answer_challenge_longer", facts(visit(time("2026-12-02T19:45", 60), invited = false))),
        Case("answer_challenge_other", facts(visit(time("2026-12-02T19:45", 60), invited = false), draft("2026-12-02T19:45", 60, other = true))),
        Case("answer_test", facts(visit(time("2026-12-06T11:00"), invited = false))),
        Case("answer_rest", facts(visit(time("2026-12-05T11:00"), invited = false))),
        Case("answer_taken", facts(visit(time("2026-12-07T18:00"), invited = false))),
        Case("changed_length", facts(visit(thursday).suggested(time("2026-12-03T18:00", 60), Who.FRIEND))),
        Case("changed_time", facts(visit(thursday).suggested(time("2026-12-03T19:00"), Who.FRIEND))),
        Case("changed_all", facts(visit(thursday).suggested(time("2026-12-10T19:00", 90), Who.FRIEND))),
        Case("changed_to_test", facts(visit(thursday).suggested(time("2026-12-06T11:00"), Who.FRIEND))),
        Case("changed_agreed", facts(visit(thursday).yes().suggested(time("2026-12-03T18:00", 60), Who.FRIEND))),
        Case("changed_passed", facts(visit(yesterday).yes().suggested(thursday, Who.FRIEND))),
        Case("edit_same", facts(visit(thursday, own = legsPush).yes()) { copy(editing = true) }),
        Case("edit_agreed", facts(visit(thursday).yes(), draft("2026-12-03T18:00", 60)) { copy(editing = true) }),
        Case("edit_open", facts(visit(thursday), draft("2026-12-04T19:45", 90)) { copy(editing = true) }),
        Case("edit_expired", facts(visit(thursday).yes().suggested(thisMorning, Who.ME)) { copy(editing = true) }),
        Case("agreed_waiting", facts(visit(thursday, own = legsPush).yes())),
        // A change of it was not answered in time.
        Case("agreed_expired", facts(visit(thursday).yes().suggested(thisMorning, Who.FRIEND))),
        Case("agreed_unread", facts(visit(thursday).yes()) { copy(unread = true) }),
        Case("agreed_working", facts(visit(thursday).yes()) { copy(working = true) }),
        Case("agreed_offline", facts(visit(thursday).yes()) { copy(offline = true) }),
        Case("agreed_planned", facts(visit(thursday, own = legsPush).yes().planned()) { free() }),
        Case("agreed_no_plan", facts(visit(thursday, own = legsPush.copy(noPlan = true)).yes())),
        Case("agreed_update", facts(visit(thursday).yes().copy(needsUpdate = true))),
        Case("agreed_challenge", facts(visit(wednesday, own = staysC.otherwise(52, 3, 60)).yes().planned()) { copy(title = "Session C", plan = PlanCases.stays(), move = toThursday) }),
        Case("agreed_challenge_other", facts(visit(wednesday, own = otherC.otherwise(17, 22, 59)).yes().planned()) { free().copy(plan = PlanCases.free("2026-12-02T19:45"), move = toThursday) }),
        // The user just chose otherwise, and the plan that is there is of the choice before.
        Case("agreed_challenge_switched", facts(visit(wednesday, own = otherC).yes().planned()) { copy(move = toThursday) }),
        Case("agreed_challenge_too_long", facts(visit(time("2026-12-02T19:45", 60), own = otherC).yes().planned()) { free().copy(move = toThursday) }),
        Case("agreed_on_test", facts(visit(time("2026-12-06T11:00")).yes().planned()) { free() }),
        Case("day_planned", facts(visit(tonight, own = legsPush).yes().planned()) { free().copy(plan = PlanCases.free("2026-12-01T18:00")) }),
        Case("day_no_plan", facts(visit(tonight).yes())),
        Case("day_elsewhere", facts(visit(tonight).yes().planned()) { free().copy(mine = OwnSession.OTHER) }),
        Case("day_friend_started", facts(visit(tonight, own = legsPush).yes().planned().copy(startedMs = now.toEpochMilli())) { free() }),
        Case("day_friend_started_no_plan", facts(visit(tonight).yes().copy(startedMs = now.toEpochMilli()))),
        Case("day_running", facts(visit(time("2026-12-01T08:00")).yes().planned().copy(startedMs = now.toEpochMilli())) { free().copy(mine = OwnSession.RUNNING) }),
        Case("day_trained", facts(visit(time("2026-12-01T08:00")).yes().planned().copy(startedMs = now.toEpochMilli())) { free().copy(mine = OwnSession.FINISHED) }),
        Case("day_late", facts(visit(time("2026-12-01T08:00")).yes())),
        Case("cancelled_by_friend", facts(visit(thursday).yes().closed(Who.FRIEND)) { copy(canKeep = true) }),
        Case("cancelled_by_friend_kept", facts(visit(thursday).yes().closed(Who.FRIEND)) { copy(canKeep = true, kept = true) }),
        Case("cancelled_by_friend_event", facts(visit(thursday, own = OwnPart(event = "1:")).yes().closed(Who.FRIEND))),
        Case("cancelled_by_me", facts(visit(thursday).yes().closed(Who.ME))),
        Case("declined_by_me", facts(visit(thursday, invited = false).closed(Who.ME))),
        Case("not_answered", facts(visit(thisMorning))),
        Case("not_answered_by_me", facts(visit(thisMorning, invited = false))),
        Case("change_not_answered", facts(visit(thursday, invited = false).suggested(thisMorning, Who.ME))),
        Case("missed", facts(visit(yesterday).yes())),
        Case("missed_by_me", facts(visit(time("2026-11-30T18:00")).yes().planned().copy(startedMs = at("2026-11-30T18:02").toEpochMilli())) { free() }),
        Case("gone", facts(null) { copy(gone = true) }),
    )

    fun case(id: String): Case = all.single { it.id == id }
}
