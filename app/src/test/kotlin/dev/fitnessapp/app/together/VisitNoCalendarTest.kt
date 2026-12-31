package dev.fitnessapp.app.together

import android.app.Application
import dev.fitnessapp.algo.planning.weekplan.FixedItem
import dev.fitnessapp.app.enrollInOap
import dev.fitnessapp.app.together.TogetherPhone.Companion.SANNE
import dev.fitnessapp.data.together.OwnPart
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** A visit on a phone that gives the app no calendar (D172): it is in the week and on the card, and it can be begun late. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VisitNoCalendarTest {
    @get:Rule
    val phone = TogetherPhone()
    private val c get() = phone.c

    @Before
    fun noCalendar(): Unit = runBlocking { phone.noCalendar() }

    /** The visit on the card of [date], after what the app does each time it is opened. */
    private suspend fun card(date: String): DayVisit {
        c.calendar.refresh("test")
        c.visitSync.refresh()
        return DayVisit.all(c, c.visits.all(), mapOf(SANNE to "Sanne"), LocalDate.parse(date)).single()
    }

    /** Slug and planned sets of what is in the session, in order. */
    private suspend fun exercises(sessionId: String) = c.sessionRepository.exercises(sessionId).sortedBy { it.position }.map { c.catalog.byId(it.exercise_id)!!.slug to it.planned_sets }

    /** The user's own exercises in the plan of [d]: all of them, or those after the challenge session. */
    private fun own(d: DayVisit) = d.visit.lanes(d.visit.jointPlan()!!).first.steps.filter { it.key == null }.map { it.slug to it.sets }

    @Test
    fun `the plan of the two is what starts`(): Unit = runBlocking {
        val time = phone.time("2026-12-03T18:00")
        phone.agreed(time)
        phone.calendar.events().shouldBeEmpty()
        phone.day("2026-12-03").single().let {
            it.kind shouldBe FixedItem.KIND_VISIT
            it.start shouldBe time.start
        }

        phone.now = phone.ms("2026-12-03T18:20")
        val go = VisitStart.look(c, card("2026-12-03")).shouldNotBeNull()
        VisitStart.refusal(c, go).shouldBeNull()
        exercises(VisitStart.session(c, go.visit)) shouldBe own(go).also { it.shouldNotBeEmpty() }
    }

    @Test
    fun `the user's challenge session stays in it`(): Unit = runBlocking {
        c.enrollInOap()
        val choice = VisitDays.one(c, null, LocalDate.parse("2026-12-02")).choice()
        choice.slot shouldBe "C"
        phone.agreed(phone.time("2026-12-02T19:30", minutes = 100), OwnPart(days = mapOf("2026-12-02" to choice)))
        phone.calendar.events().shouldBeEmpty()
        phone.day("2026-12-02").map { it.kind } shouldBe listOf(FixedItem.KIND_CHALLENGE, FixedItem.KIND_VISIT)

        // This late the planner would not suggest session C for today any more.
        phone.now = phone.ms("2026-12-02T19:50")
        val go = VisitStart.look(c, card("2026-12-02")).shouldNotBeNull()
        go.slot shouldBe "C"
        VisitStart.refusal(c, go).shouldBeNull()
        val sessionId = c.challengeSessions.start(choice.enrollmentId!!, "C", 100)
        val before = exercises(sessionId)
        VisitStart.challenge(c, go.visit, sessionId) shouldBe true
        exercises(sessionId) shouldBe before + own(go).also { it.shouldNotBeEmpty() }
    }
}
