package dev.fitnessapp.app.together

import android.app.Application
import dev.fitnessapp.algo.challenge.enrollment.ImportBlock
import dev.fitnessapp.algo.planning.weekplan.FixedItem
import dev.fitnessapp.algo.planning.weekplan.WeeklyPlanner
import dev.fitnessapp.app.breakChallenge
import dev.fitnessapp.app.enrollInOap
import dev.fitnessapp.app.together.TogetherPhone.Companion.SANNE
import dev.fitnessapp.data.together.DayChoice
import dev.fitnessapp.data.together.OwnPart
import dev.fitnessapp.data.together.StepKind
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** A visit with a friend in a week with challenge sessions (D171, D172): C on Wednesday at 19:45, A on Friday and B on Sunday. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VisitChallengeTest {
    @get:Rule
    val phone = TogetherPhone()
    private val c get() = phone.c
    private val calendar get() = phone.calendar

    private suspend fun enroll(block: ImportBlock? = null) {
        if (block == null) c.enrollInOap() else c.enrollInOap(block)
        c.calendar.refresh("test")
    }

    private fun sessionC() = calendar.events().single { "oap/C/2026-W49" in it.description.orEmpty() }

    /** What the app proposes for a visit on [date]. */
    private suspend fun choice(date: String): DayChoice = VisitDays.one(c, null, LocalDate.parse(date)).choice()

    @Test
    fun `a challenge session that stays is done at the agreed time, with the rest of the visit after it`(): Unit = runBlocking {
        enroll()
        val event = sessionC()
        event.start shouldBe phone.instant("2026-12-02T19:45")

        val time = phone.time("2026-12-02T18:30", minutes = 100)
        val id = phone.agreed(time, OwnPart(days = mapOf("2026-12-02" to choice("2026-12-02"))))
        val v = phone.visit(id)
        val lane = v.lanes(v.checked.shouldNotBeNull().read()!!).first
        lane.type.shouldBeNull()
        val (block, own) = lane.steps.partition { it.key != null }
        block.shouldNotBeEmpty()
        own.shouldNotBeEmpty()

        // One event: the challenge's own, moved.
        phone.visitEvents().single().let {
            it.id shouldBe event.id
            it.isAt(time) shouldBe true
        }
        val day = phone.day("2026-12-02")
        day.map { it.kind } shouldBe listOf("challenge_session", FixedItem.KIND_VISIT)
        day.all { it.slot == "C" } shouldBe true
        day.first().start shouldBe time.start
        day.last().let {
            it.start shouldBe time.start.plusSeconds(own.first().startS.toLong())
            it.end shouldBe time.end
        }

        // Another time, also in the calendar of a user who had moved the session there themselves.
        calendar.change(event.id, start = phone.instant("2026-12-02T17:00"), end = phone.instant("2026-12-02T18:30"))
        c.calendar.refresh("test")
        phone.day("2026-12-02").first().start shouldBe time.start
        val later = phone.time("2026-12-02T20:00", minutes = 90)
        phone.friend(StepKind.PROPOSE, id, terms = 2, time = later)
        phone.step(StepKind.ACCEPT, id, terms = 2, own = v.own)
        c.visitSync.refresh()
        sessionC().isAt(later) shouldBe true
    }

    @Test
    fun `another session takes the place of the challenge session, which moves`(): Unit = runBlocking {
        enroll()
        // The user had moved it by an hour, so the app would never move it again of its own accord.
        val before = sessionC()
        calendar.change(before.id, start = before.start.minusSeconds(3600), end = before.end.minusSeconds(3600))
        c.calendar.refresh("test")

        val time = phone.time("2026-12-02T18:30")
        val own = OwnPart(days = mapOf("2026-12-02" to choice("2026-12-02").copy(other = true)))
        val to = VisitDays.movesTo(c, null, time, "C").shouldNotBeNull()
        to.date shouldBe LocalDate.parse("2026-12-01")
        phone.agreed(time, own)
        phone.visitEvents().single().isAt(time) shouldBe true
        sessionC().let {
            it.id shouldBe before.id
            it.start shouldBe to.interval.start
        }
        phone.day("2026-12-02").single().let {
            it.kind shouldBe FixedItem.KIND_VISIT
            it.slot.shouldBeNull()
        }
        phone.day("2026-12-01").first().slot shouldBe "C"
    }

    @Test
    fun `a challenge session that is moved onto the day of a visit stays in it`(): Unit = runBlocking {
        enroll()
        val time = phone.time("2026-12-03T18:30", minutes = 90)
        val id = phone.agreed(time, OwnPart(days = mapOf("2026-12-03" to choice("2026-12-03"))))
        phone.visit(id).own.days.getValue("2026-12-03").slot.shouldBeNull()
        val event = sessionC()
        calendar.change(event.id, start = phone.instant("2026-12-03T19:45"), end = phone.instant("2026-12-03T21:15"))
        c.calendar.refresh("test")
        c.visitSync.refresh()
        phone.friendSendsTheSame(id)
        c.visitSync.refresh()
        c.calendar.refresh("test")
        phone.visit(id).own.days.getValue("2026-12-03").stays shouldBe true
        phone.visitEvents().single().let {
            it.id shouldBe event.id
            it.isAt(time) shouldBe true
        }
        phone.day("2026-12-03").map { it.kind to it.slot } shouldBe listOf("challenge_session" to "C", FixedItem.KIND_VISIT to "C")
        // Without the challenge session that day is free again.
        phone.day("2026-12-02").none { it.kind == WeeklyPlanner.KIND_ADDON } shouldBe true
    }

    @Test
    fun `days of a test, of the rest before it and of another visit cannot be chosen`(): Unit = runBlocking {
        enroll(ImportBlock(mode = "test_pending", blockWeek = 1, plannedTestDate = LocalDate.parse("2026-12-06")))
        phone.agreed(phone.time("2026-12-08T18:00"))
        val ahead = VisitDays.ahead(c, null)
        ahead.unread shouldBe false
        val days = ahead.days
        days.first().date shouldBe LocalDate.parse("2026-12-01")
        days.last().date shouldBe LocalDate.parse("2026-12-13")
        // As long as this week's test is not done, next week's plan has one as well.
        days.associate { it.date.toString() to it.block }.filterValues { it != null } shouldBe mapOf(
            "2026-12-05" to DayBlock.RestBeforeTest, "2026-12-06" to DayBlock.Test, "2026-12-08" to DayBlock.Taken("Sanne"),
            "2026-12-12" to DayBlock.RestBeforeTest, "2026-12-13" to DayBlock.Test,
        )
        val wednesday = days.single { it.date == LocalDate.parse("2026-12-02") }
        wednesday.slot shouldBe "C"
        (ahead.needs.getValue(wednesday.date) in 30..90) shouldBe true
    }

    @Test
    fun `on the rest day before a test it is the test that stops a visit, also when there is one already`(): Unit = runBlocking {
        enroll(ImportBlock(mode = "test_pending", blockWeek = 1, plannedTestDate = LocalDate.parse("2026-12-06")))
        phone.agreed(phone.time("2026-12-05T11:00"))
        val saturday = VisitDays.one(c, null, LocalDate.parse("2026-12-05"))
        saturday.block shouldBe DayBlock.RestBeforeTest
        saturday.closed shouldBe true
    }

    @Test
    fun `without a challenge that can be read the days are still there, and nothing of the user's choice is lost`(): Unit = runBlocking {
        enroll()
        val own = OwnPart(days = mapOf("2026-12-02" to choice("2026-12-02").copy(other = true)))
        val id = phone.agreed(phone.time("2026-12-02T18:30"), own)
        c.breakChallenge()
        val ahead = VisitDays.ahead(c, null)
        ahead.unread shouldBe true
        ahead.days.size shouldBe 13
        ahead.days.single { it.block != null }.block shouldBe DayBlock.Taken("Sanne")
        ahead.days.all { it.slot == null } shouldBe true

        c.visitSync.refresh()
        phone.visit(id).own.days shouldBe own.days
        val today = DayVisit.all(c, c.visits.all(), mapOf(SANNE to "Sanne"), LocalDate.parse("2026-12-02")).single()
        today.visit.id shouldBe id
        today.block.shouldBeNull()
    }

    @Test
    fun `the user hears why their half has none of a part, only when it is closed to them`(): Unit = runBlocking {
        enroll()
        phone.agreed(phone.time("2026-12-02T18:30", minutes = 100), OwnPart(days = mapOf("2026-12-02" to choice("2026-12-02"))))
        // The challenge has done the pulling for that day; for the other parts the two only found no room.
        VisitSides.closed(c, c.visitSync.agreed().single(), listOf("LEGS", "PUSH", "PULL", "CORE")) shouldBe mapOf("PULL" to "COVERED_BY_CHALLENGE")
        VisitSides.closed(c, c.visitSync.agreed().single(), emptyList()) shouldBe emptyMap()
    }
}
