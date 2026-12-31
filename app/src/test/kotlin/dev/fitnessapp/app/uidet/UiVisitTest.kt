package dev.fitnessapp.app.uidet

import dev.fitnessapp.app.together.DayBlock
import dev.fitnessapp.app.ui.together.VisitCases
import dev.fitnessapp.app.ui.together.VisitCases.at
import dev.fitnessapp.app.ui.together.VisitCases.day
import dev.fitnessapp.app.ui.together.VisitCases.days
import dev.fitnessapp.app.ui.together.VisitCases.draft
import dev.fitnessapp.app.ui.together.VisitCases.facts
import dev.fitnessapp.app.ui.together.VisitCases.kept
import dev.fitnessapp.app.ui.together.VisitCases.needs
import dev.fitnessapp.app.ui.together.VisitCases.now
import dev.fitnessapp.app.ui.together.VisitCases.suggested
import dev.fitnessapp.app.ui.together.VisitCases.time
import dev.fitnessapp.app.ui.together.VisitCases.today
import dev.fitnessapp.app.ui.together.VisitCases.visit
import dev.fitnessapp.app.ui.together.VisitCases.closed
import dev.fitnessapp.app.ui.together.VisitCases.yes
import dev.fitnessapp.app.ui.together.VisitCases.zone
import dev.fitnessapp.data.together.DayChoice
import dev.fitnessapp.data.together.OwnPart
import dev.fitnessapp.data.together.Visit
import dev.fitnessapp.data.together.VisitState
import dev.fitnessapp.data.together.Who
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime

/** The page of a visit with a friend in every state (UX 28.3, 28.4): its words, what it warns for, and its buttons. */
class UiVisitTest {
    private fun page(id: String) = UiVisit.page(VisitCases.case(id).facts)

    /** Everything on the page [id], top to bottom. */
    private fun check(id: String, stage: VisitStage, pill: String?, sentences: List<String>, notes: List<String>, vararg buttons: Pair<String, VisitAct>, hint: String? = null, enabled: Boolean = true) =
        withClue(id) {
            val p = page(id)
            p.stage shouldBe stage
            p.pill shouldBe pill
            p.sentences.map { it.text } shouldBe sentences
            p.notes shouldBe notes
            listOfNotNull(p.main, p.second, p.quiet).map { it.text to it.act } shouldBe buttons.toList()
            p.hint shouldBe hint
            p.main?.let { it.enabled shouldBe enabled }
        }

    private val ask = "Ask Sanne" to VisitAct.ASK
    private val saysYes = "Sanne can say yes or suggest something else."
    private val unread = "Your challenge could not be read, so its sessions and test day are not counted here."
    private val notNow = "Not this time" to VisitAct.DECLINE

    @Test
    fun `a new invite is one sentence, and says what it means for the challenge session of that day`() {
        check("no_friend", VisitStage.NO_FRIEND, null, listOf("Plan gym visits together."), listOf("Your friend needs this app too. You add each other with a code, once."), "Add a friend" to VisitAct.ADD_FRIEND)
        check("make", VisitStage.MAKE, null, listOf("Train with Sanne on Thursday at 18:00 for 75 min.", "I would like anything."), emptyList(), ask, hint = saysYes)
        // 75 minutes were asked for, and the session that stays needs 80.
        check(
            "make_challenge", VisitStage.MAKE, null, listOf("Train with Sanne tomorrow at 19:45 for 90 min.", "I would like legs.", "Session C stays."),
            listOf("It stays as it is, and Sanne trains along with it."), ask, hint = saysYes,
        )
        check(
            "make_challenge_other", VisitStage.MAKE, null, listOf("Train with Sanne tomorrow at 19:45 for 75 min.", "I would like legs and push.", "Session C moves to Thursday."),
            listOf("You do another session with Sanne."), ask, hint = saysYes,
        )
        check(
            "make_challenge_left_out", VisitStage.MAKE, null, listOf("Train with Sanne on Friday at 19:45 for 75 min.", "I would like anything.", "Session A is left out this week."),
            listOf("You do another session with Sanne."), ask, hint = saysYes,
        )
        check(
            "make_own_session", VisitStage.MAKE, null, listOf("Train with Sanne on Tuesday 8 December at 17:30 for 60 min.", "I would like anything."),
            listOf("It takes the place of your own session on Tuesday 8 December."), ask, hint = saysYes,
        )
        check("make_unread", VisitStage.MAKE, null, listOf("Train with Sanne on Thursday at 18:00 for 75 min.", "I would like anything."), listOf(unread), ask, hint = saysYes)
    }

    @Test
    fun `waiting for the friend shows what was asked and what holds until then`() {
        check(
            "wait", VisitStage.WAIT, "Waiting for Sanne", listOf("You asked Sanne to train on Thursday at 18:00 for 75 min.", "You would like legs and push."), emptyList(),
            "Change the invite" to VisitAct.EDIT, "Cancel the invite" to VisitAct.DECLINE,
        )
        check(
            "wait_change", VisitStage.WAIT, "Waiting for Sanne", listOf("You suggested 18:30 and 60 min.", "Until Sanne says yes, you train on Thursday at 18:00 for 75 min."), emptyList(),
            "Change it" to VisitAct.EDIT, "Take it back" to VisitAct.KEEP,
        )
        // Nobody trains on a day that has passed until somebody says yes.
        check(
            "wait_passed", VisitStage.WAIT, "Waiting for Sanne", listOf("You asked Sanne to train on Thursday at 18:00 for 75 min.", "You would like anything."), emptyList(),
            "Change it" to VisitAct.EDIT, "Take it back" to VisitAct.KEEP,
        )
    }

    @Test
    fun `an invite can be answered with yes, with other terms, or with no`() {
        val yes = "Yes, train together" to VisitAct.YES
        check(
            "answer", VisitStage.ANSWER, "Invite from Sanne", listOf("Sanne wants to train on Thursday at 18:00 for 75 min.", "Sanne would like legs and core. I would like anything."), emptyList(), yes, notNow,
        )
        check("answer_anything", VisitStage.ANSWER, "Invite from Sanne", listOf("Sanne wants to train today at 18:00 for 45 min.", "Anything is fine for Sanne. I would like anything."), emptyList(), yes, notNow)
        // Changed before anybody answered it: still an invite, and nothing the user knows to compare it with.
        check("answer_changed", VisitStage.ANSWER, "Invite from Sanne", listOf("Sanne wants to train on Thursday at 19:00 for 75 min.", "Anything is fine for Sanne. I would like anything."), emptyList(), yes, notNow)
        // The words the user changed make the button suggest exactly those.
        check(
            "answer_other_day", VisitStage.ANSWER, "Invite from Sanne", listOf("Sanne wants to train on Thursday 10 December at 18:00 for 60 min.", "Anything is fine for Sanne. I would like anything."), emptyList(),
            "Suggest Thursday 10 December and 60 min" to VisitAct.SUGGEST, notNow,
        )
    }

    @Test
    fun `the challenge goes before the length somebody asked for`() {
        check(
            "answer_challenge_longer", VisitStage.ANSWER, "Invite from Sanne",
            listOf("Sanne wants to train tomorrow at 19:45 for 90 min.", "Anything is fine for Sanne. I would like anything.", "Session C stays."),
            listOf("Session C takes 80 min, and Sanne asked for 60.", "It stays as it is, and Sanne trains along with it."), "Suggest 90 min" to VisitAct.SUGGEST, notNow,
        )
        check(
            "answer_challenge_other", VisitStage.ANSWER, "Invite from Sanne",
            listOf("Sanne wants to train tomorrow at 19:45 for 60 min.", "Anything is fine for Sanne. I would like anything.", "Session C moves to another day."),
            listOf("You do another session with Sanne."), "Yes, train together" to VisitAct.YES, notNow,
        )
    }

    @Test
    fun `a day that cannot be chosen says why and leads to the other days`() {
        val other = "Suggest another day" to VisitAct.PICK_DAY
        listOf("test" to "Sunday is your test day.", "rest" to "Saturday is the rest day before your test.", "taken" to "You already train with Tim on Monday.").forEach { (id, why) ->
            val p = page("answer_$id")
            withClue(id) {
                p.notes shouldContainExactly listOf(why)
                listOfNotNull(p.main, p.second, p.quiet).map { it.text to it.act } shouldBe listOf(other, notNow)
                p.main!!.enabled shouldBe true
            }
        }
    }

    @Test
    fun `other terms show the old and the new next to each other`() {
        val else_ = "Suggest something else" to VisitAct.EDIT
        val cancel = "Cancel the invite" to VisitAct.DECLINE
        check(
            "changed_length", VisitStage.CHANGED, "Sanne suggests another length", listOf("Thursday at 18:00 for 60 min instead of 75 min.", "The rest is fine for Sanne."), emptyList(),
            "60 min is fine" to VisitAct.YES, else_, cancel,
        )
        page("changed_length").sentences.first().words.map { it.text + it.tail to it.look } shouldBe
            listOf("Thursday" to WordLook.PLAIN, "at" to WordLook.PLAIN, "18:00" to WordLook.PLAIN, "for" to WordLook.PLAIN, "75 min" to WordLook.OLD, "60 min." to WordLook.NEW)
        check(
            "changed_time", VisitStage.CHANGED, "Sanne suggests another time", listOf("Thursday at 19:00 instead of 18:00 for 75 min.", "The rest is fine for Sanne."), emptyList(),
            "19:00 is fine" to VisitAct.YES, else_, cancel,
        )
        check(
            "changed_all", VisitStage.CHANGED, "Sanne suggests a change", listOf("Thursday 10 December instead of Thursday at 19:00 instead of 18:00 for 90 min instead of 75 min."), emptyList(),
            "Thursday 10 December, 19:00 and 90 min are fine" to VisitAct.YES, else_, cancel,
        )
        // Nobody can say yes to a day they cannot train on.
        check(
            "changed_to_test", VisitStage.CHANGED, "Sanne suggests a change", listOf("Sunday instead of Thursday at 11:00 instead of 18:00 for 75 min.", "The rest is fine for Sanne."),
            listOf("Sunday is your test day."), else_, cancel,
        )
        // The agreed visit holds until the user says yes.
        check(
            "changed_agreed", VisitStage.CHANGED, "Sanne suggests another length",
            listOf("Thursday at 18:00 for 60 min instead of 75 min.", "If you keep it as it was, you train on Thursday at 18:00 for 75 min."), emptyList(),
            "60 min is fine" to VisitAct.YES, else_, "Keep it as it was" to VisitAct.KEEP,
        )
        // Its day has passed, so there is nothing to keep.
        check(
            "changed_passed", VisitStage.CHANGED, "Sanne suggests another day",
            listOf("Thursday instead of Monday 30 November at 18:00 for 75 min.", "The rest is fine for Sanne."), emptyList(),
            "Thursday is fine" to VisitAct.YES, else_, "Not this time" to VisitAct.KEEP,
        )
    }

    @Test
    fun `a change saves what is only the user's own, and asks for the rest`() {
        check("edit_same", VisitStage.EDIT, null, listOf("Train with Sanne on Thursday at 18:00 for 75 min.", "I would like legs and push."), emptyList(), "Save" to VisitAct.SAVE)
        check(
            "edit_agreed", VisitStage.EDIT, null, listOf("Train with Sanne on Thursday at 18:00 for 60 min.", "I would like anything."), emptyList(), "Suggest 60 min" to VisitAct.SUGGEST,
            hint = "Until Sanne says yes, you train on Thursday at 18:00 for 75 min.",
        )
        check(
            "edit_open", VisitStage.EDIT, null, listOf("Train with Sanne on Friday at 19:45 for 90 min.", "I would like anything.", "Session A stays."), listOf("It stays as it is, and Sanne trains along with it."),
            "Suggest Friday, 19:45 and 90 min" to VisitAct.SUGGEST,
        )
        // A change that ran out is off the table.
        check("edit_expired", VisitStage.EDIT, null, listOf("Train with Sanne on Thursday at 18:00 for 75 min.", "I would like anything."), emptyList(), "Save" to VisitAct.SAVE)
    }

    @Test
    fun `an agreed visit says how far its plan is`() {
        val buttons = arrayOf("Change" to VisitAct.EDIT, "Cancel the visit" to VisitAct.CANCEL)
        val thursday = "You train with Sanne on Thursday at 18:00 for 75 min."
        val legsPush = "You would like legs and push."
        val anything = "You would like anything."
        check("agreed_waiting", VisitStage.AGREED, "Agreed", listOf(thursday, legsPush), listOf("The plan follows as soon as the phone of Sanne is online."), *buttons)
        check("agreed_working", VisitStage.AGREED, "Agreed", listOf(thursday, anything), listOf("Working out the best session for you two…"), *buttons)
        check("agreed_offline", VisitStage.AGREED, "Agreed", listOf(thursday, anything), listOf("No connection. The plan follows as soon as you are online."), *buttons)
        check("agreed_no_plan", VisitStage.AGREED, "Agreed", listOf(thursday, legsPush), listOf("Nothing suits you both in 75 min. Suggest a longer visit, or change what you would like."), *buttons)
        val follows = "The plan follows as soon as the phone of Sanne is online."
        check("agreed_expired", VisitStage.AGREED, "Agreed", listOf(thursday, anything), listOf(follows), *buttons)
        check("agreed_unread", VisitStage.AGREED, "Agreed", listOf(thursday, anything), listOf(unread, follows), *buttons)
        check("agreed_update", VisitStage.AGREED, "Agreed", listOf(thursday, anything), listOf("The app of Sanne is newer than yours. Update your app to see the plan."), *buttons)
        // The plan says the rest, so it takes the place of the sentences.
        check("agreed_planned", VisitStage.AGREED, "Thursday", emptyList(), emptyList(), *buttons)
        page("agreed_planned").plan.shouldNotBeNull().let { it.title shouldBe "Legs + push"; it.line shouldBe "With Sanne · 18:00 · 75 min" }
        // The challenge moved its test onto the visit's day afterwards.
        check("agreed_on_test", VisitStage.AGREED, "Sunday", emptyList(), listOf("Sunday is your test day."), *buttons)
    }

    @Test
    fun `cancelling says what becomes of the user's own session`() {
        page("agreed_planned").cancel shouldBe "Sanne sees that you can't make it."
        val inCalendar = VisitCases.case("agreed_planned").facts.let { f -> f.copy(visit = f.visit!!.copy(own = f.visit!!.own.copy(event = "1/general"))) }
        UiVisit.page(inCalendar).cancel shouldBe "Sanne sees that you can't make it, and the session leaves your calendar."
        // The challenge session is the user's own, also in their calendar.
        page("agreed_challenge").cancel shouldBe "Sanne sees that you can't make it. Session C stays."
        page("agreed_challenge_other").cancel shouldBe "Sanne sees that you can't make it."
    }

    @Test
    fun `on a challenge day an agreed visit offers the other choice, with what it would bring`() {
        val buttons = arrayOf("Change" to VisitAct.EDIT, "Cancel the visit" to VisitAct.CANCEL)
        check("agreed_challenge", VisitStage.AGREED, "Tomorrow", emptyList(), emptyList(), *buttons)
        page("agreed_challenge").switch shouldBe
            VisitSwitch("C", false, listOf("Session C stays as it is, and Sanne trains along with it.", "With another session you would do 52 of 60 min together."))
        page("agreed_challenge_other").switch shouldBe VisitSwitch("C", true, listOf("Session C moves to Thursday.", "With session C you would do 17 of 59 min together."))
        // The plan of the choice before no longer counts, and neither does what was compared with it.
        check("agreed_challenge_switched", VisitStage.AGREED, "Agreed", listOf("You train with Sanne tomorrow at 19:45 for 90 min.", "You would like legs."), listOf("Working out the best session for you two…"), *buttons)
        page("agreed_challenge_switched").switch shouldBe VisitSwitch("C", true, listOf("Session C moves to Thursday."))
        // It would not fit in the visit, so there is nothing to choose.
        check("agreed_challenge_too_long", VisitStage.AGREED, "Tomorrow", emptyList(), listOf("Session C moves to Thursday. It takes 80 min, and this visit 60."), *buttons)
        page("agreed_challenge_too_long").switch.shouldBeNull()
        page("agreed_planned").switch.shouldBeNull()

        fun line(together: Int, total: Int) = VisitCases.case("agreed_challenge").facts.let { f ->
            UiVisit.page(f.copy(visit = f.visit!!.let { it.copy(own = it.own.copy(otherChoice = it.own.otherChoice!!.copy(together = together, total = total))) })).switch!!.lines.drop(1)
        }
        line(60, 60) shouldBe listOf("With another session you would be together the whole time.")
        line(0, 60) shouldBe listOf("With another session you would do nothing together.")
        // Nothing suits the two with the other choice.
        line(0, 0) shouldBe emptyList()
    }

    @Test
    fun `on the day itself the user can start, also late and without a plan`() {
        val start = "Start with Sanne" to VisitAct.START
        val open = "Open your session" to VisitAct.RESUME
        val change = "Change" to VisitAct.EDIT
        val cancel = "Cancel the visit" to VisitAct.CANCEL
        val anything = "You would like anything."
        val ownSession = "Without a plan you start a session of your own."
        check("day_planned", VisitStage.AGREED, "Today", emptyList(), emptyList(), start, change, cancel)
        check(
            "day_no_plan", VisitStage.AGREED, "Agreed", listOf("You train with Sanne today at 18:00 for 75 min.", anything), listOf("The plan follows as soon as the phone of Sanne is online."),
            start, change, cancel, hint = ownSession,
        )
        // Nobody started; it can be done until the day is over, like any planned session.
        check("day_late", VisitStage.AGREED, "Agreed", listOf("You train with Sanne today at 08:00 for 75 min.", anything), listOf("There is no plan for you two."), start, change, cancel, hint = ownSession)
        check("day_elsewhere", VisitStage.AGREED, "Today", emptyList(), listOf("You have another session open. Finish it before you start with Sanne."), open, change, cancel)
        // The plan is fixed from the moment one of the two begins.
        check("day_friend_started", VisitStage.AGREED, "Sanne has started", emptyList(), emptyList(), start, cancel)
        check(
            "day_friend_started_no_plan", VisitStage.AGREED, "Sanne has started", listOf("You train with Sanne today at 18:00 for 75 min.", anything), listOf("There is no plan for you two."), start, cancel,
            hint = ownSession,
        )
        check("day_running", VisitStage.AGREED, "You train now", emptyList(), emptyList(), open)
        check("day_trained", VisitStage.OVER, null, listOf("You trained with Sanne today at 08:00."), emptyList(), "OK" to VisitAct.CLOSE)
        // A session that runs past midnight is still the one of the visit.
        VisitCases.case("day_running").facts.let { UiVisit.page(it.copy(now = at("2026-12-02T00:05"))).stage shouldBe VisitStage.AGREED }
    }

    @Test
    fun `without a plan that counts the reason depends on who has begun`() {
        val today = time("2026-12-01T18:00")
        val agreed = visit(today).yes()
        val plan = VisitCases.case("agreed_planned").facts.visit!!.plan!!
        fun why(v: dev.fitnessapp.data.together.Visit, at: String = "2026-12-01T17:55", running: Boolean = false, working: Boolean = false, offline: Boolean = false) =
            UiVisit.noPlan(v, "Sanne", at(at), running, working, offline)
        why(agreed) shouldBe "The plan follows as soon as the phone of Sanne is online."
        why(agreed, offline = true) shouldBe "No connection. The plan follows as soon as you are online."
        why(agreed, working = true) shouldBe "Working out the best session for you two…"
        why(agreed, at = "2026-12-01T19:20") shouldBe "There is no plan for you two."
        // From then on nothing is planned any more.
        why(agreed, running = true) shouldBe "There is no plan for you two."
        val begun = agreed.copy(startedMs = 1)
        why(begun, working = true) shouldBe "There is no plan for you two."
        why(begun.copy(plan = plan)) shouldBe "The plan follows in a moment."
        why(begun.copy(plan = plan, own = begun.own.copy(refused = plan.version))) shouldBe "The plan for you two does not suit you any more."
        UiVisit.begun(agreed) shouldBe false
        UiVisit.begun(begun) shouldBe true
        UiVisit.begun(begun.copy(own = begun.own.copy(session = "mine"))) shouldBe false
    }

    @Test
    fun `a visit that Today's card cannot be about has a line of its own`() {
        fun aside(block: DayBlock?) = UiVisit.aside("Sanne", at("2026-12-01T18:00"), block, zone)
        aside(null) shouldBe "You train with Sanne today at 18:00."
        aside(DayBlock.Test) shouldBe "You train with Sanne today at 18:00, but it is your test day."
        aside(DayBlock.RestBeforeTest) shouldBe "You train with Sanne today at 18:00, but it is the rest day before your test."
    }

    @Test
    fun `a visit that is over says how, and offers the time to the user when the friend cancelled`() {
        val ok = "OK" to VisitAct.CLOSE
        check("cancelled_by_friend", VisitStage.OVER, null, listOf("Sanne can't make it on Thursday at 18:00."), emptyList(), ok, "Keep the time for me" to VisitAct.KEEP_TIME)
        check(
            "cancelled_by_friend_kept", VisitStage.OVER, null, listOf("Sanne can't make it on Thursday at 18:00."), listOf("The time is yours: you find the session in your calendar and in Plan."), ok,
        )
        check("cancelled_by_friend_event", VisitStage.OVER, null, listOf("Sanne can't make it on Thursday at 18:00."), listOf("Your own session stays in your calendar."), ok)
        check("cancelled_by_me", VisitStage.OVER, null, listOf("You cancelled the visit with Sanne."), emptyList(), ok)
        check("declined_by_me", VisitStage.OVER, null, listOf("You said no to Sanne."), emptyList(), ok)
        check("not_answered", VisitStage.OVER, null, listOf("Sanne did not answer in time."), emptyList(), ok)
        check("not_answered_by_me", VisitStage.OVER, null, listOf("Sanne wanted to train today at 09:00."), emptyList(), ok)
        check("change_not_answered", VisitStage.OVER, null, listOf("Sanne did not answer in time."), emptyList(), ok)
        check("missed", VisitStage.OVER, null, listOf("You wanted to train with Sanne on Monday 30 November at 18:00."), emptyList(), ok)
        check("missed_by_me", VisitStage.OVER, null, listOf("You wanted to train with Sanne on Monday 30 November at 18:00."), emptyList(), ok)
        check("gone", VisitStage.OVER, null, listOf("This visit is no longer there."), emptyList(), ok)
    }

    @Test
    fun `an invite can be answered until half an hour after its start`() {
        val f = VisitCases.case("answer_anything").facts
        UiVisit.page(f.copy(now = at("2026-12-01T18:29"))).main!!.enabled shouldBe true
        UiVisit.page(f.copy(now = at("2026-12-01T18:31"))).stage shouldBe VisitStage.OVER
        // A new invite for a time that passed while the page was open.
        val make = facts(null, draft("2026-12-01T10:15")).copy(now = at("2026-12-01T10:50"))
        UiVisit.page(make).let { it.notes shouldBe listOf("That time has passed."); it.main!!.enabled shouldBe false }
        // Nothing can be asked before the week is read.
        UiVisit.page(facts(null, draft("2026-12-03T18:00")).copy(days = null)).let { it.notes shouldBe emptyList(); it.main!!.enabled shouldBe false }
    }

    // ---------------------------------------------------------------------------------------- what the user starts with

    @Test
    fun `a new invite starts on the day it was opened from, at the usual time and length`() {
        fun fresh(day: String?, min: Int = 75, now: java.time.Instant = VisitCases.now) = UiVisit.fresh(days, day?.let(LocalDate::parse), min, needs, now, zone).shouldNotBeNull()
        fresh("2026-12-03") shouldBe draft("2026-12-03T18:00")
        fresh(null) shouldBe draft("2026-12-01T18:00")
        // A day without a usual time gets the evening, a gym session of the calendar its own time.
        fresh("2026-12-09").start shouldBe LocalTime.of(18, 0)
        fresh("2026-12-08").start shouldBe LocalTime.of(17, 30)
        // A challenge day: its time, and long enough for its session.
        fresh("2026-12-02", 60).let { it.start shouldBe LocalTime.of(19, 45); it.wanted shouldBe 60; it.minutes shouldBe 90 }
        // A blocked day cannot be chosen: the first one that can.
        fresh("2026-12-06").day shouldBe today
        // The nearest length that is offered.
        fresh("2026-12-03", 70).minutes shouldBe 75
        fresh("2026-12-03", 120).minutes shouldBe 90
        // Later than the usual time: the next quarter of an hour.
        fresh("2026-12-01", now = at("2026-12-01T18:20")).start shouldBe LocalTime.of(18, 30)
        fresh("2026-12-01", now = at("2026-12-01T21:50")).start shouldBe LocalTime.of(22, 0)
        // Hardly any time is left today.
        fresh("2026-12-01", now = at("2026-12-01T23:50")).day shouldBe LocalDate.parse("2026-12-02")
    }

    @Test
    fun `another day comes with its own usual time unless the user chose one`() {
        val d = draft("2026-12-03T18:00", 60)
        UiVisit.onDay(d, day("2026-12-08"), keepTime = false, needs, now, zone).start shouldBe LocalTime.of(17, 30)
        UiVisit.onDay(d.copy(start = LocalTime.of(12, 0)), day("2026-12-08"), keepTime = true, needs, now, zone).start shouldBe LocalTime.of(12, 0)
        // A chosen time that has passed today is not kept.
        UiVisit.onDay(d.copy(start = LocalTime.of(9, 0)), day("2026-12-01"), keepTime = true, needs, now, zone).start shouldBe LocalTime.of(18, 0)
        // On a challenge day the visit gets longer, and on the way back as long as it was.
        val c = UiVisit.onDay(d, day("2026-12-02"), keepTime = false, needs, now, zone)
        c.minutes shouldBe 90
        UiVisit.fit(c.copy(other = true), day("2026-12-02"), needs).minutes shouldBe 60
        UiVisit.onDay(c, day("2026-12-03"), keepTime = false, needs, now, zone).minutes shouldBe 60
    }

    @Test
    fun `what the user chooses for a day is kept for that day`() {
        val own = UiVisit.own(OwnPart(setOf("PULL"), mapOf("2026-12-03" to DayChoice()), used = 3), draft("2026-12-02T19:45", wish = setOf("LEGS"), other = true), day("2026-12-02"))
        own.wish shouldBe setOf("LEGS")
        own.used shouldBe 3
        own.days shouldBe mapOf("2026-12-03" to DayChoice(), "2026-12-02" to DayChoice(day("2026-12-02").enrollmentId, "C", other = true))
        // Without a challenge session there is nothing that another one could replace.
        UiVisit.own(OwnPart(), draft("2026-12-03T18:00", other = true), day("2026-12-03")).days.values.single() shouldBe DayChoice()
        UiVisit.of(visit(time("2026-12-02T19:45", 60), own = own), days, needs, now, zone) shouldBe draft("2026-12-02T19:45", 60, setOf("LEGS"), other = true)
    }

    @Test
    fun `the switch of an agreed visit changes only its day, and asks for a plan again`() {
        val wednesday = LocalDate.parse("2026-12-02")
        val before = OwnPart(setOf("PULL"), mapOf("2026-12-02" to DayChoice(day("2026-12-02").enrollmentId, "C"), "2026-12-03" to DayChoice()), noPlan = true)
        val other = UiVisit.own(before, wednesday, other = true)
        other.days shouldBe before.days + ("2026-12-02" to DayChoice(day("2026-12-02").enrollmentId, "C", other = true))
        other.noPlan shouldBe false
        UiVisit.own(before, wednesday, other = false) shouldBe before
        // There is no session to replace on that day.
        UiVisit.own(before, LocalDate.parse("2026-12-03"), other = true) shouldBe before
        UiVisit.own(before, LocalDate.parse("2026-12-04"), other = true) shouldBe before
    }

    // ---------------------------------------------------------------------------------------- the choices

    private fun choices(id: String, part: VisitPart, otherTime: Boolean = false) =
        UiVisit.choices(VisitCases.case(id).facts, part, listOf(VisitCases.SANNE to "Sanne", VisitCases.TIM to "Tim"), VisitCases.SANNE, otherTime)

    @Test
    fun `the days until the end of next week, the blocked ones with their reason`() {
        val c = choices("make", VisitPart.DAY)!!
        c.chips.map { it.text } shouldBe listOf("Today", "Tomorrow", "Thu 3", "Fri 4", "Sat 5", "Sun 6", "Mon 7", "Tue 8", "Wed 9", "Thu 10", "Fri 11", "Sat 12", "Sun 13")
        c.chips.filter { !it.enabled }.map { it.text } shouldBe listOf("Sat 5", "Sun 6", "Mon 7")
        c.chips.single { it.selected }.text shouldBe "Thu 3"
        c.lines shouldBe listOf("Saturday is the rest day before your test.", "Sunday is your test day.", "You already train with Tim on Monday.")
    }

    @Test
    fun `the times around the usual one, or any other`() {
        choices("make", VisitPart.TIME)!!.chips.map { it.text } shouldBe listOf("17:00", "17:30", "18:00", "18:30", "19:00", "19:30", "Other time")
        // 19:45 is not one of the half hours, and is the one that is chosen.
        choices("make_challenge", VisitPart.TIME)!!.let { c -> c.chips.map { it.text } shouldBe listOf("18:30", "19:00", "19:30", "19:45", "20:00", "20:30", "21:00", "Other time"); c.chips.single { it.selected }.text shouldBe "19:45" }
        choices("make", VisitPart.TIME, otherTime = true)!!.other shouldBe "18:00"
        // Today only what is still to come, at least a few.
        val f = facts(null, draft("2026-12-01T18:30")).copy(now = at("2026-12-01T18:05"))
        UiVisit.choices(f, VisitPart.TIME)!!.chips.map { it.text } shouldBe listOf("18:15", "18:30", "18:45", "19:15", "19:45", "20:15", "20:45", "Other time")
    }

    @Test
    fun `no length that is too short for the challenge session`() {
        choices("make", VisitPart.LENGTH)!!.let { it.chips.map { c -> c.text } shouldBe listOf("45 min", "60 min", "75 min", "90 min"); it.chips.all { c -> c.enabled } shouldBe true; it.lines shouldBe emptyList() }
        choices("make_challenge", VisitPart.LENGTH)!!.let {
            it.chips.filter { c -> c.enabled }.map { c -> c.text } shouldBe listOf("90 min")
            it.lines shouldBe listOf("Session C takes 80 min.")
        }
        // A session that is longer than every length that is offered brings its own.
        val long = VisitCases.case("make_challenge").facts.copy(needs = mapOf(LocalDate.parse("2026-12-02") to 98))
        UiVisit.choices(long, VisitPart.LENGTH)!!.chips.filter { it.enabled }.map { it.text } shouldBe listOf("100 min")
        UiVisit.fit(draft("2026-12-02T19:45"), day("2026-12-02"), long.needs).minutes shouldBe 100
        // A length the friend chose is there too.
        UiVisit.choices(facts(visit(time("2026-12-03T18:00", 50), invited = false)), VisitPart.LENGTH)!!.chips.map { it.text } shouldContain "50 min"
    }

    @Test
    fun `the friend and the wish`() {
        choices("make", VisitPart.FRIEND)!!.chips.map { Triple(it.key, it.text, it.selected) } shouldBe
            listOf(Triple(VisitCases.SANNE, "Sanne", true), Triple(VisitCases.TIM, "Tim", false), Triple(UiVisit.ADD, "Add a friend", false))
        choices("wait", VisitPart.WISH)!!.chips.filter { it.selected }.map { it.text } shouldBe listOf("Legs", "Push")
        // Two words only: they switch.
        choices("make_challenge", VisitPart.CHALLENGE).shouldBeNull()
    }

    // ---------------------------------------------------------------------------------------- elsewhere in the app

    @Test
    fun `Today says what waits for the user, and nothing else`() {
        val thursday = time("2026-12-03T18:00")
        fun notice(v: dev.fitnessapp.data.together.Visit, at: String = "2026-12-01T10:00") = UiVisit.notice(v, "Sanne", at(at), zone)
        notice(visit(thursday, invited = false)) shouldBe ("Sanne wants to train on Thursday at 18:00" to "Answer")
        notice(visit(thursday)) shouldBe ("You asked Sanne to train on Thursday at 18:00" to "Open")
        notice(visit(time("2026-11-30T18:00")).yes().suggested(thursday, Who.ME)) shouldBe ("You asked Sanne to train on Thursday at 18:00" to "Open")
        notice(visit(time("2026-12-04T18:00"), invited = false).suggested(thursday, Who.FRIEND)) shouldBe ("Sanne wants to train on Thursday at 18:00" to "Answer")
        notice(visit(thursday).suggested(time("2026-12-03T18:00", 60), Who.FRIEND)) shouldBe ("Sanne suggests 60 min" to "Answer")
        notice(visit(thursday).yes().suggested(time("2026-12-04T18:00"), Who.FRIEND)) shouldBe ("Sanne suggests Friday" to "Answer")
        // Agreed, or a change of the user's own that the friend has to answer: nothing to do here.
        notice(visit(thursday).yes()).shouldBeNull()
        notice(visit(thursday).yes().suggested(time("2026-12-04T18:00"), Who.ME)).shouldBeNull()
        val off = visit(thursday).yes().closed(Who.FRIEND)
        notice(off) shouldBe ("Sanne can't make it on Thursday at 18:00" to "Open")
        notice(off.copy(own = OwnPart(seen = true))).shouldBeNull()
        notice(off, "2026-12-03T18:01").shouldBeNull()
        notice(visit(thursday).yes().closed(Who.ME)).shouldBeNull()
        // Nobody answered in time.
        notice(visit(thursday, invited = false), "2026-12-03T18:31").shouldBeNull()
        notice(visit(thursday, invited = false).copy(startedMs = 1)).shouldBeNull()
    }

    /** The notification about [v] at [at]: its id, title and text. */
    private fun news(v: Visit, at: String = "2026-12-01T10:00", session: String? = null, friend: String = "Sanne") =
        UiVisit.news(v, friend, session, at(at), zone)?.let { listOf(it.id, it.title, it.text) }

    @Test
    fun `a notification says what the friend did`() {
        val thursday = time("2026-12-03T18:00")
        news(visit(thursday, invited = false)) shouldBe listOf("N-INVITE", "Sanne wants to train together", "Thursday at 18:00 for 75 min")
        news(visit(time("2026-12-01T18:00", 45), invited = false)) shouldBe listOf("N-INVITE", "Sanne wants to train together", "Today at 18:00 for 45 min")
        news(visit(time("2026-12-10T18:00"), invited = false)) shouldBe listOf("N-INVITE", "Sanne wants to train together", "Thursday 10 December at 18:00 for 75 min")

        fun suggests(local: String, minutes: Int) = news(visit(thursday).suggested(time(local, minutes), Who.FRIEND))
        suggests("2026-12-03T18:00", 60) shouldBe listOf("N-TERMS", "Sanne suggests 60 min", "Thursday at 18:00. Tap to answer.")
        suggests("2026-12-03T19:00", 75) shouldBe listOf("N-TERMS", "Sanne suggests 19:00", "Thursday at 19:00 for 75 min. Tap to answer.")
        suggests("2026-12-02T19:00", 60) shouldBe listOf("N-TERMS", "Sanne suggests tomorrow, 19:00 and 60 min", "Tomorrow at 19:00 for 60 min. Tap to answer.")
        news(visit(thursday, invited = false).suggested(time("2026-12-03T19:00"), Who.FRIEND)) shouldBe listOf("N-TERMS", "Sanne changed the invite", "Thursday at 19:00 for 75 min. Tap to answer.")
        // The same goes for a change of what was agreed.
        news(visit(thursday).yes().suggested(time("2026-12-04T18:00"), Who.FRIEND)) shouldBe listOf("N-TERMS", "Sanne suggests Friday", "Friday at 18:00 for 75 min. Tap to answer.")

        news(visit(thursday).yes()) shouldBe listOf("N-AGREED", "Sanne said yes", "Thursday at 18:00 for 75 min")
        news(visit(thursday).yes(), session = "Legs + push") shouldBe listOf("N-AGREED", "Sanne said yes", "Thursday at 18:00 for 75 min · Legs + push")
        news(visit(thursday).yes().suggested(time("2026-12-04T18:00", 60), Who.ME).yes()) shouldBe listOf("N-AGREED", "Sanne said yes", "Friday at 18:00 for 60 min")
        news(visit(thursday).yes().suggested(time("2026-12-04T18:00", 60), Who.ME).kept()) shouldBe listOf("N-KEPT", "Sanne keeps it as it was", "You train on Thursday at 18:00 for 75 min.")

        news(visit(thursday).closed(Who.FRIEND)) shouldBe listOf("N-DECLINED", "Sanne can't make it", "Thursday at 18:00")
        news(visit(thursday, own = OwnPart(event = "1/general")).yes().closed(Who.FRIEND)) shouldBe
            listOf("N-DECLINED", "Sanne can't make it", "Thursday at 18:00. Your own session stays in your calendar.")
        // The friend's name has not arrived yet.
        news(visit(thursday, invited = false), friend = "your friend") shouldBe listOf("N-INVITE", "Your friend wants to train together", "Thursday at 18:00 for 75 min")
        news(visit(thursday).yes(), friend = "your friend") shouldBe listOf("N-AGREED", "Your friend said yes", "Thursday at 18:00 for 75 min")
    }

    @Test
    fun `there is no notification about what the user did or has answered`() {
        val thursday = time("2026-12-03T18:00")
        val friday = time("2026-12-04T18:00")
        news(visit(thursday)).shouldBeNull()
        news(visit(thursday, invited = false).yes()).shouldBeNull()
        news(visit(thursday, invited = false).suggested(friday, Who.ME)).shouldBeNull()
        news(visit(thursday, invited = false).closed(Who.ME)).shouldBeNull()
        news(visit(thursday).yes().suggested(friday, Who.FRIEND).kept()).shouldBeNull()
        // The friend took their own change back: it is as it was.
        news(visit(thursday).yes().suggested(friday, Who.FRIEND).kept(Who.FRIEND)).shouldBeNull()
        // The user trains, or has trained: they know.
        news(visit(thursday, own = OwnPart(session = "s")).yes()).shouldBeNull()
        news(visit(thursday, own = OwnPart(session = "s")).yes().copy(state = VisitState.DONE)).shouldBeNull()
        // A copy from before the app kept the last step.
        news(visit(thursday, invited = false).copy(last = null)).shouldBeNull()
    }

    @Test
    fun `a notification is there for as long as it is news`() {
        val thursday = time("2026-12-03T18:00")
        fun last(v: Visit, until: String) = withClue(v.last) {
            UiVisit.news(v, "Sanne", null, now, zone).shouldNotBeNull().until shouldBe at(until)
            news(v, until).shouldBeNull()
        }
        // An invite can be answered until half an hour after its start.
        last(visit(thursday, invited = false), "2026-12-03T18:30")
        last(visit(thursday).suggested(time("2026-12-04T17:00"), Who.FRIEND), "2026-12-04T17:30")
        last(visit(thursday).yes(), "2026-12-03T19:15")
        last(visit(thursday).yes().suggested(time("2026-12-04T18:00"), Who.ME).kept(), "2026-12-03T19:15")
        last(visit(thursday).yes().closed(Who.FRIEND), "2026-12-03T18:00")
        // Somebody has begun, so a change that was not answered is off, and what was agreed is not news.
        news(visit(thursday).yes().suggested(time("2026-12-03T19:00"), Who.FRIEND).copy(startedMs = 1)).shouldBeNull()
    }

    @Test
    fun `the friends page lists what is planned or asked`() {
        val thursday = time("2026-12-03T18:00")
        fun row(v: dev.fitnessapp.data.together.Visit, at: String = "2026-12-01T10:00") = UiVisit.row(v, "Sanne", at(at), zone)
        row(visit(thursday)) shouldBe ("Thursday at 18:00" to "Waiting for Sanne")
        row(visit(thursday, invited = false)) shouldBe ("Thursday at 18:00" to "Sanne waits for your answer")
        row(visit(thursday).yes()) shouldBe ("Thursday at 18:00" to "With Sanne, 75 min")
        row(visit(thursday).yes().suggested(time("2026-12-04T18:00"), Who.FRIEND)) shouldBe ("Thursday at 18:00" to "Sanne waits for your answer")
        // The day of what was agreed has passed: the line is about the day that is asked for.
        row(visit(time("2026-11-30T18:00")).yes().suggested(thursday, Who.ME)) shouldBe ("Thursday at 18:00" to "Waiting for Sanne")
        row(visit(time("2026-11-30T18:00")).yes().suggested(thursday, Who.FRIEND)) shouldBe ("Thursday at 18:00" to "Sanne waits for your answer")
        row(visit(thursday).yes().suggested(time("2026-12-01T09:00"), Who.FRIEND)) shouldBe ("Thursday at 18:00" to "With Sanne, 75 min")
        row(visit(time("2026-12-01T18:00")).yes()) shouldBe ("Today at 18:00" to "With Sanne, 75 min")
        // It can still be started late, until the day is over.
        row(visit(time("2026-12-01T18:00")).yes(), "2026-12-01T19:16") shouldBe ("Today at 18:00" to "With Sanne, 75 min")
        row(visit(time("2026-12-01T18:00")).yes(), "2026-12-02T00:01").shouldBeNull()
        row(visit(thursday).yes().closed(Who.FRIEND)).shouldBeNull()
        row(visit(thursday).copy(state = VisitState.DONE)).shouldBeNull()
        row(visit(thursday), "2026-12-03T18:31").shouldBeNull()
    }
}
