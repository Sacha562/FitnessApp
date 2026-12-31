package dev.fitnessapp.app.together

import android.app.Application
import dev.fitnessapp.algo.core.calendar.AnchorKind
import dev.fitnessapp.algo.planning.together.Together
import dev.fitnessapp.algo.planning.together.TogetherJson
import dev.fitnessapp.algo.planning.together.TogetherPlan
import dev.fitnessapp.algo.planning.weekplan.FixedItem
import dev.fitnessapp.app.account.LocalDataWiper
import dev.fitnessapp.app.planning.WeekPlans
import dev.fitnessapp.app.together.TogetherPhone.Companion.SANNE
import dev.fitnessapp.data.together.DayChoice
import dev.fitnessapp.data.together.FakeVisitServer
import dev.fitnessapp.data.together.OwnPart
import dev.fitnessapp.data.together.StepKind
import dev.fitnessapp.data.together.TogetherException
import dev.fitnessapp.data.together.TogetherFailure
import dev.fitnessapp.data.together.VisitPlanRow
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** What an agreed visit with a friend does on the phone (D171, D172): the joint plan, the week and the calendar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VisitSyncTest {
    @get:Rule
    val phone = TogetherPhone()
    private val c get() = phone.c
    private val calendar get() = phone.calendar

    @Test
    fun `an agreed visit is planned, counted in the week and written into the calendar`(): Unit = runBlocking {
        val time = phone.time("2026-12-03T18:00")
        val id = phone.invite(time)
        c.visitSync.refresh()
        // Nothing of it is in the week before the friend said yes.
        c.calendar.snapshot.value.visits.shouldBeEmpty()
        calendar.events().shouldBeEmpty()

        phone.friend(StepKind.ACCEPT, id, terms = 1)
        c.visitSync.refresh()
        // Agreed, and the friend's phone has not sent what the plan needs yet: a planned gym visit without a type.
        c.calendar.anchors(null).single().let {
            it.kind shouldBe AnchorKind.PLANNED_GYM
            it.gymType.shouldBeNull()
        }
        phone.visitEvents().single().title shouldBe "Gym — With Sanne"

        phone.friendSendsTheSame(id)
        c.visitSync.refresh()
        val v = phone.visit(id)
        v.own.used shouldBe 1
        val lane = v.lanes(v.checked.shouldNotBeNull().read()!!).first
        lane.steps.shouldNotBeEmpty()

        val item = phone.day("2026-12-03").single()
        item.kind shouldBe FixedItem.KIND_VISIT
        item.type shouldBe lane.type!!.code
        item.start shouldBe time.start
        // Its sets count as done for the rest of the week.
        val week = WeekPlans.thisWeek(c)
        check(week.volume.visits.single().fs.values.sum() >= lane.steps.sumOf { it.sets })

        c.calendar.refresh("test")
        val event = phone.visitEvents().single()
        event.isAt(time) shouldBe true
        event.title shouldBe "Gym — Upper"
        event.description!!.let {
            it shouldStartWith "With Sanne\n"
            it shouldContain c.catalog.bySlug(lane.steps.first().slug!!)!!.nameEn
            it shouldContain "[fitapp:"
        }

        // Another look changes nothing: no new input, no new plan, no second event.
        val calls = phone.mine.calls.size
        phone.now += 3 * 3_600_000L
        c.visitSync.refresh()
        phone.mine.calls.drop(calls) shouldBe listOf("visits")
        c.calendar.refresh("test")
        calendar.events() shouldBe listOf(event)
    }

    @Test
    fun `the event follows a newly agreed time and keeps what the user wrote in it`(): Unit = runBlocking {
        val id = phone.agreed(phone.time("2026-12-03T18:00"))
        val event = phone.visitEvents().single()
        calendar.change(event.id, title = "Gym with Sanne, bring towel")
        c.calendar.refresh("test")

        val later = phone.time("2026-12-04T19:30", minutes = 60)
        phone.friend(StepKind.PROPOSE, id, terms = 2, time = later)
        c.visitSync.refresh()
        // Not agreed yet: the visit stands as it was.
        calendar.events().single().start shouldBe event.start

        phone.step(StepKind.ACCEPT, id, terms = 2, own = OwnPart(days = mapOf("2026-12-04" to DayChoice())))
        c.visitSync.refresh()
        phone.friendSendsTheSame(id, terms = 2)
        c.visitSync.refresh()
        calendar.events().single().let {
            it.id shouldBe event.id
            it.isAt(later) shouldBe true
            it.title shouldBe "Gym with Sanne, bring towel"
        }
        phone.day("2026-12-03").none { it.kind == FixedItem.KIND_VISIT } shouldBe true
        phone.day("2026-12-04").single { it.kind == FixedItem.KIND_VISIT }.start shouldBe later.start
    }

    @Test
    fun `a visit the user cancels leaves the calendar, one the friend cancels becomes a session of their own`(): Unit = runBlocking {
        val first = phone.agreed(phone.time("2026-12-03T18:00"))
        calendar.events().size shouldBe 1
        phone.step(StepKind.CLOSE, first)
        c.calendar.snapshot.value.visits.shouldBeEmpty()
        c.visitSync.refresh()
        calendar.events().shouldBeEmpty()
        phone.visit(first).own.event.shouldBeNull()

        val time = phone.time("2026-12-04T18:00")
        val second = phone.agreed(time)
        phone.friend(StepKind.CLOSE, second)
        c.visitSync.refresh()
        c.calendar.refresh("test")
        phone.visit(second).own.event.shouldNotBeNull() // by it the page knows that the session stays
        calendar.events().single().isAt(time) shouldBe true
        c.calendar.anchors(null).single().let {
            it.kind shouldBe AnchorKind.PLANNED_GYM
            it.marker.shouldNotBeNull()
            it.beginUtc shouldBe time.start
        }
    }

    @Test
    fun `an event that cannot be taken out of the calendar now is taken out later`(): Unit = runBlocking {
        val id = phone.agreed(phone.time("2026-12-03T18:00"))
        calendar.locked = true
        phone.step(StepKind.CLOSE, id)
        c.visitSync.refresh()
        calendar.events().size shouldBe 1
        calendar.locked = false
        c.visitSync.refresh()
        calendar.events().shouldBeEmpty()

        // The same for the app's own session, which makes way for a visit.
        val friday = phone.day("2026-12-04").single { it.kind == "recommended_general" }
        c.calendar.planIt(FakeVisitServer.uuid(), friday, "Upper", listOf("Bench press")).shouldBeNull()
        c.calendar.refresh("test")
        val time = phone.time("2026-12-04T18:00")
        val visit = phone.invite(time)
        c.visitSync.refresh()
        phone.friend(StepKind.ACCEPT, visit, terms = 1)
        calendar.locked = true
        c.visitSync.refresh()
        calendar.events().size shouldBe 2
        calendar.locked = false
        c.visitSync.refresh()
        calendar.events().single().isAt(time) shouldBe true
    }

    @Test
    fun `removing a friend takes the visits of the two out of the week and the calendar`(): Unit = runBlocking {
        // One that Sanne cancelled is a session of the user's own by now.
        val own = phone.time("2026-12-04T18:00")
        phone.friend(StepKind.CLOSE, phone.agreed(own))
        c.visitSync.refresh()
        phone.agreed(phone.time("2026-12-03T18:00"))
        phone.invite(phone.time("2026-12-08T18:00"))
        calendar.events().size shouldBe 2

        // Without a connection nothing is removed.
        phone.people.failure = TogetherFailure.Offline
        shouldThrow<TogetherException> { c.visitSync.unfriend(SANNE) }
        phone.people.failure = null
        c.calendar.snapshot.value.visits.size shouldBe 1

        c.visitSync.unfriend(SANNE)
        c.db.friends().all().shouldBeEmpty()
        c.visits.all().shouldBeEmpty()
        c.calendar.snapshot.value.visits.shouldBeEmpty()
        calendar.events().single().isAt(own) shouldBe true
        c.visitSync.refresh()
        phone.sanne.visits(0).shouldBeEmpty()
    }

    @Test
    fun `a step goes on to its end when the user leaves the page`(): Unit = runBlocking {
        val answer = CompletableDeferred<Unit>().also { phone.mine.slow = it }
        val id = FakeVisitServer.uuid()
        val page = launch { phone.step(StepKind.INVITE, id, time = phone.time("2026-12-03T18:00"), own = OwnPart(wish = setOf("LEGS"))) }
        withTimeout(10_000) { while ("visits" !in phone.mine.calls) delay(10) }
        page.cancel()
        answer.complete(Unit)
        page.join()
        phone.visit(id).own.wish shouldBe setOf("LEGS")
    }

    @Test
    fun `after the phone's data was erased the week no longer has the visits`(): Unit = runBlocking {
        phone.agreed(phone.time("2026-12-03T18:00"))
        c.calendar.snapshot.value.visits.size shouldBe 1
        LocalDataWiper(c).wipe()
        c.calendar.snapshot.value.visits.shouldBeEmpty()
    }

    @Test
    fun `the app's planned session of that day makes way, the user's own event stays`(): Unit = runBlocking {
        val friday = phone.day("2026-12-04").single { it.kind == "recommended_general" }
        c.calendar.planIt(FakeVisitServer.uuid(), friday, "Upper", listOf("Bench press")).shouldBeNull()
        calendar.write(calendar.testCalendar(), phone.instant("2026-12-04T12:00"), phone.instant("2026-12-04T13:00"), "Gym")
        c.calendar.refresh("test")
        calendar.events().size shouldBe 2

        val time = phone.time("2026-12-04T18:00")
        phone.agreed(time)
        calendar.events().map { it.title }.first() shouldBe "Gym"
        calendar.events().size shouldBe 2
        phone.visitEvents().single().isAt(time) shouldBe true
        // The visit is that day's gym visit, whatever else the calendar says.
        c.calendar.anchors(null).single { it.localDate == LocalDate.parse("2026-12-04") }.instanceKey shouldStartWith "visit:"
    }

    @Test
    fun `a plan that does not suit the user is replaced, and only once`(): Unit = runBlocking {
        val id = phone.invite(phone.time("2026-12-03T18:00"))
        c.visitSync.refresh()
        phone.friend(StepKind.ACCEPT, id, terms = 1)
        phone.friendSendsTheSame(id)

        // The friend's phone is faster, with a plan that has far too many sets for this user.
        val inputs = phone.sanne.visits(0).single { it.id == id }.visit_inputs
        val sides = inputs.associate { (it.user_id == SANNE) to TogetherJson.input(it.data).side }
        val stations = c.equipment.types.filter { it.category == "station" }.map { it.key }.toSet()
        val good = Together.plan(sides.getValue(false), sides.getValue(true), 75.0, stations, c.catalogModel, c.defaultParams.fork())!!
        val bad = good.copy(a = good.a.copy(steps = good.a.steps.map { it.copy(sets = it.sets + 9) }))
        suspend fun friendPlans(version: Int, plan: TogetherPlan) = phone.sanne.sendPlan(id, "test", VisitPlanRow(version, SANNE, 1, 1, 1, TogetherJson.encode(plan)))
        friendPlans(1, bad)
        c.visitSync.refresh()
        phone.visit(id).let {
            it.plan!!.version shouldBe 2
            it.plan!!.madeHere shouldBe true
            it.own.used shouldBe 2
        }

        // It does that again from the same facts: two phones that disagree must not go on for ever.
        friendPlans(3, bad)
        c.visitSync.refresh()
        phone.visit(id).let {
            it.plan!!.version shouldBe 3
            it.own.used.shouldBeNull()
        }
        c.calendar.snapshot.value.visits.single().lane.shouldBeNull()

        // A good one of the friend's phone counts.
        friendPlans(4, good)
        c.visitSync.refresh()
        phone.visit(id).own.used shouldBe 4
    }

    @Test
    fun `without a connection the agreed visit and its plan stay in the week`(): Unit = runBlocking {
        val id = phone.agreed(phone.time("2026-12-03T18:00"))
        calendar.remove(calendar.events().single().id)
        phone.mine.failure = TogetherFailure.Offline
        c.calendar.setVisits(emptyList())
        shouldThrow<TogetherException> { c.visitSync.refresh() }.failure shouldBe TogetherFailure.Offline
        phone.day("2026-12-03").single().kind shouldBe FixedItem.KIND_VISIT
        // The user took the event out of their calendar: it is not put back.
        calendar.events().shouldBeEmpty()

        // The day after, it is over.
        phone.now = phone.ms("2026-12-04T09:00")
        c.visitSync.agreed().shouldBeEmpty()
        phone.visit(id).own.used shouldBe 1
    }
}
