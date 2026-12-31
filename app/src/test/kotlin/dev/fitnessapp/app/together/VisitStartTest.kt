package dev.fitnessapp.app.together

import android.app.Application
import dev.fitnessapp.algo.planning.together.Together
import dev.fitnessapp.algo.planning.together.TogetherLane
import dev.fitnessapp.app.enrollInOap
import dev.fitnessapp.app.together.TogetherPhone.Companion.SANNE
import dev.fitnessapp.app.together.TogetherPhone.Companion.TIM
import dev.fitnessapp.app.uidet.SessionNames
import dev.fitnessapp.app.uidet.Shares
import dev.fitnessapp.app.uidet.UiPlan
import dev.fitnessapp.data.together.DayChoice
import dev.fitnessapp.data.together.FakeVisitServer
import dev.fitnessapp.data.together.GymState
import dev.fitnessapp.data.together.OwnPart
import dev.fitnessapp.data.together.Progress
import dev.fitnessapp.data.together.StepKind
import dev.fitnessapp.data.together.TogetherFailure
import dev.fitnessapp.data.together.Visit
import dev.fitnessapp.data.together.VisitPlanRow
import dev.fitnessapp.data.together.VisitStep
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** The day of a visit (D172, D174): what starts, what stops a start, and what the friend learns of its end. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VisitStartTest {
    @get:Rule
    val phone = TogetherPhone()
    private val c get() = phone.c

    /** The visit of today as the card has it. */
    private suspend fun card(date: String = "2026-12-01"): DayVisit? = DayVisit.all(c, c.visits.all(), mapOf(SANNE to "Sanne"), LocalDate.parse(date)).firstOrNull()

    private fun mine(v: Visit): TogetherLane = v.lanes(v.jointPlan()!!).first

    /** Slug and planned sets of what is in the session, in order. */
    private suspend fun exercises(sessionId: String) = c.sessionRepository.exercises(sessionId).sortedBy { it.position }.map { c.catalog.byId(it.exercise_id)!!.slug to it.planned_sets }

    private suspend fun never(slug: String) = c.preferences.set(c.catalog.idOf(c.catalog.bySlug(slug)!!), "never", "exercise")

    /** What the server has of the user's progress. */
    private suspend fun told(id: String): String? = phone.sanne.gym(id)!!.visit_progress.firstOrNull { it.user_id != SANNE }?.state

    private suspend fun quietly(block: suspend () -> Unit) = runCatching { block() }

    @Test
    fun `what starts is the plan the card shows`(): Unit = runBlocking {
        val id = phone.agreed(phone.time("2026-12-01T12:00"))
        val shown = card().shouldNotBeNull()
        val facts = shown.facts(c.clock.now(), VisitSync.Status())
        facts.note.shouldBeNull()
        facts.plan.shouldNotBeNull().shares.together shouldBe facts.plan!!.shares.total

        val go = VisitStart.look(c, shown).shouldNotBeNull()
        VisitStart.refusal(c, go).shouldBeNull()
        VisitStart.plannedFs(c, go.visit).values.sum() shouldNotBe 0.0
        val sessionId = VisitStart.session(c, go.visit)
        val lane = mine(go.visit)
        exercises(sessionId) shouldBe lane.steps.map { it.slug to it.sets }
        val session = c.sessionRepository.session(sessionId)!!
        session.time_budget_min shouldBe 75
        // The session has the name that was on the card.
        SessionNames.logged(null, session.families.orEmpty()) shouldBe facts.title

        // The snapshot keeps the whole plan: what the friend's phone sent for it is gone once somebody has begun.
        val rec = c.db.recommendations().bySession("session.plan", sessionId).single()
        rec.module_id shouldBe Together.ref.id.value
        val out = Json.parseToJsonElement(rec.outputs).jsonObject
        out.getValue("exercises").jsonArray.map { it.jsonObject.getValue("sets").jsonPrimitive.int } shouldBe lane.steps.map { it.sets }
        out.getValue("visit").jsonObject.getValue("plan") shouldBe phone.visit(id).plan!!.plan

        // It is the user's session of this visit, so the card makes room for it and the week does not plan the visit twice.
        phone.visit(id).own.session shouldBe sessionId
        c.sessionRepository.finish(sessionId, "user")
        card().shouldBeNull()
        c.visitSync.agreed().shouldBeEmpty()
    }

    @Test
    fun `a start goes on to its end when the user leaves the page`(): Unit = runBlocking {
        val id = phone.agreed(phone.time("2026-12-01T12:00"))
        val v = phone.visit(id)
        val page = launch(start = CoroutineStart.ATOMIC) { VisitStart.session(c, v) }
        page.cancel()
        page.join()
        val sessionId = phone.visit(id).own.session.shouldNotBeNull()
        exercises(sessionId) shouldBe mine(v).steps.map { it.slug to it.sets }
        c.db.recommendations().bySession("session.plan", sessionId).size shouldBe 1
    }

    @Test
    fun `the visits of a day are all there, the earliest first`(): Unit = runBlocking {
        val tims = FakeVisitServer.uuid()
        phone.tim().step(VisitStep(FakeVisitServer.uuid(), tims, StepKind.INVITE, null, phone.time("2026-12-01T18:00"), c.writeContext.userId()))
        c.visitSync.refresh()
        phone.step(StepKind.ACCEPT, tims, terms = 1)
        val sannes = phone.agreed(phone.time("2026-12-01T12:00"))
        suspend fun today() = DayVisit.all(c, c.visits.all(), mapOf(SANNE to "Sanne", TIM to "Tim"), LocalDate.parse("2026-12-01")).map { it.visit.id to it.friend }
        today() shouldBe listOf(sannes to "Sanne", tims to "Tim")
        c.sessionRepository.finish(VisitStart.session(c, phone.visit(sannes)), "user")
        today() shouldBe listOf(tims to "Tim")
    }

    @Test
    fun `nothing starts while the visit is no longer what the card shows`(): Unit = runBlocking {
        val id = phone.agreed(phone.time("2026-12-01T12:00"))
        val shown = card()!!
        // Without a connection the phone has nothing better than what it shows.
        phone.mine.failure = TogetherFailure.Offline
        VisitStart.look(c, shown).shouldNotBeNull()
        c.visitSync.status.value.offline shouldBe true
        phone.mine.failure = null

        // The friend's phone put another plan in its place.
        val plan = phone.visit(id).plan!!
        phone.sanne.sendPlan(id, "test", VisitPlanRow(2, SANNE, plan.terms, plan.inviterRev, plan.inviteeRev, plan.plan))
        VisitStart.look(c, shown).shouldBeNull()
        c.visitSync.refresh()
        val again = card()!!
        VisitStart.look(c, again).shouldNotBeNull()

        // Something the friend merely asks for changes nothing about what was agreed.
        phone.friend(StepKind.PROPOSE, id, terms = 2, time = phone.time("2026-12-01T15:00"))
        VisitStart.look(c, again).shouldNotBeNull()
        phone.friend(StepKind.CLOSE, id)
        VisitStart.look(c, again).shouldBeNull()
        card().shouldBeNull()
    }

    @Test
    fun `a plan the user may not do any more does not start, and a new one is made`(): Unit = runBlocking {
        val id = phone.agreed(phone.time("2026-12-01T12:00"))
        val out = mine(phone.visit(id)).steps.first().slug!!
        never(out)
        VisitStart.refusal(c, card()!!) shouldBe "The plan with Sanne does not suit you any more. A new one is on its way."
        phone.visit(id).let {
            it.jointPlan().shouldBeNull()
            it.own.refused shouldBe 1
        }
        c.visitSync.refresh()
        phone.visit(id).let { v ->
            v.own.used shouldBe 2
            mine(v).steps.none { it.slug == out } shouldBe true
        }
        VisitStart.refusal(c, card()!!).shouldBeNull()
    }

    @Test
    fun `once the friend has begun the plan stands, and only this user's half of it can fall away`(): Unit = runBlocking {
        val id = phone.agreed(phone.time("2026-12-01T12:00"))
        val out = mine(phone.visit(id)).steps.first().slug!!
        phone.sanne.sendProgress(id, Progress(GymState.SET, "bench_press_barbell", 1, 3))
        c.visitSync.refresh()
        val day = card()!!
        day.facts(c.clock.now(), VisitSync.Status()).started shouldBe true
        day.early(c.clock.now(), 60) shouldBe false
        VisitStart.refusal(c, day).shouldBeNull()

        never(out)
        VisitStart.refusal(c, day) shouldBe "The plan with Sanne does not suit you any more. You can start a session of your own."
        val calls = phone.mine.calls.size
        c.visitSync.refresh()
        phone.mine.calls.drop(calls).toSet() shouldBe setOf("visits")
        phone.visit(id).let {
            it.plan!!.version shouldBe 1
            it.jointPlan().shouldBeNull()
        }
        card()!!.facts(c.clock.now(), VisitSync.Status()).note shouldBe "The plan for you two does not suit you any more."

        // A session of the user's own is still their session of the visit.
        val own = c.sessionRepository.start(c.params)
        c.visitSync.started(id, own)
        phone.visit(id).own.session shouldBe own
    }

    @Test
    fun `a phone that has not looked at the plan before the friend began still can`(): Unit = runBlocking {
        val id = phone.invite(phone.time("2026-12-01T12:00"))
        c.visitSync.refresh()
        phone.friend(StepKind.ACCEPT, id, terms = 1)
        phone.friendSendsTheSame(id)
        // This phone makes the plan, but the friend starts before it has read it back.
        c.visitSync.refresh()
        c.visits.setOwn(id) { it.copy(used = null) }
        phone.sanne.sendProgress(id, Progress(GymState.WARMUP))
        c.visitSync.refresh()
        phone.visit(id).own.used shouldBe 1

        // Not when it does not suit them: then it is refused once and not looked at again.
        c.visits.setOwn(id) { it.copy(used = null) }
        never(phone.visit(id).let { v -> v.lanes(v.plan!!.read()!!).first.steps.first().slug!! })
        c.visitSync.refresh()
        phone.visit(id).own.let { it.used to it.refused } shouldBe (null to 1)
    }

    @Test
    fun `a repeated look only reads until the server has something new`(): Unit = runBlocking {
        val id = phone.agreed(phone.time("2026-12-03T18:00"))
        c.visitSync.refresh()
        val calls = phone.mine.calls.size
        c.visitSync.poll()
        c.visitSync.poll()
        phone.mine.calls.drop(calls) shouldBe listOf("visits", "visits")

        // The friend wishes for something else: what their phone sends changes, so this phone makes a new plan.
        phone.server.tamper(id, SANNE) { it }
        c.visitSync.poll()
        phone.mine.calls shouldContain "plan"
        phone.visit(id).plan!!.version shouldBe 2

        // So does what the user themself changes on this phone.
        c.visitSync.choose(id) { it.copy(wish = setOf("CORE")) }
        c.visitSync.poll()
        phone.visit(id).plan!!.version shouldBe 3

        // Without a connection the look fails, and the next one is as before.
        phone.mine.failure = TogetherFailure.Offline
        quietly { c.visitSync.poll() }.isFailure shouldBe true
        c.visitSync.status.value.offline shouldBe true
        phone.mine.failure = null
        c.visitSync.poll()
        c.visitSync.status.value.offline shouldBe false
    }

    @Test
    fun `the friend learns of every end once, and of a new start`(): Unit = runBlocking {
        val id = phone.agreed(phone.time("2026-12-01T12:00"))
        val first = VisitStart.session(c, card()!!.visit)
        c.visitSync.refresh()
        told(id).shouldBeNull()

        // Without a connection it waits.
        c.sessionRepository.abandon(first)
        phone.mine.failure = TogetherFailure.Offline
        quietly { c.visitSync.refresh() }
        phone.mine.failure = null
        told(id).shouldBeNull()
        c.visitSync.refresh()
        told(id) shouldBe GymState.DONE.code
        val sent = phone.mine.calls.count { it == "progress" }
        c.visitSync.refresh()
        phone.mine.calls.count { it == "progress" } shouldBe sent

        // Taken back: the session goes on, and its end is told again.
        c.sessionRepository.undoAbandon(first, 1000)
        c.visitSync.refresh()
        phone.visit(id).own.doneSent shouldBe false
        c.sessionRepository.abandon(first)
        c.visitSync.refresh()
        phone.mine.calls.count { it == "progress" } shouldBe sent + 1

        // Abandoned, so the visit is still there to start.
        val again = VisitStart.look(c, card().shouldNotBeNull()).shouldNotBeNull()
        val second = VisitStart.session(c, again.visit)
        phone.visit(id).own.let { it.session to it.doneSent } shouldBe (second to false)
        phone.sanne.sendProgress(id, Progress(GymState.DONE))
        c.sessionRepository.finish(second, "user")
        c.visitSync.refresh()
        phone.sanne.visits(0).single().state shouldBe "done"
    }

    @Test
    fun `a challenge session that stays starts as it is, with the planned rest of the visit after it`(): Unit = runBlocking {
        c.enrollInOap()
        c.calendar.refresh("test")
        val choice: DayChoice = VisitDays.one(c, null, LocalDate.parse("2026-12-02")).choice()
        val id = phone.agreed(phone.time("2026-12-02T18:30", minutes = 100), OwnPart(days = mapOf("2026-12-02" to choice)))
        phone.now = phone.ms("2026-12-02T18:00")
        val day = card("2026-12-02").shouldNotBeNull()
        day.slot shouldBe "C"
        day.facts(c.clock.now(), VisitSync.Status()).let {
            it.title shouldBe "Session C"
            it.stays shouldBe true
        }
        val go = VisitStart.look(c, day).shouldNotBeNull()
        VisitStart.refusal(c, go).shouldBeNull()
        val sessionId = c.challengeSessions.start(choice.enrollmentId!!, "C", 100)
        val before = exercises(sessionId)
        VisitStart.challenge(c, go.visit, sessionId) shouldBe true
        val (block, after) = mine(go.visit).steps.partition { it.key != null }
        block.shouldNotBeEmpty()
        exercises(sessionId) shouldBe before + after.map { it.slug to it.sets }
        val addOn = c.db.blocks().bySession(sessionId).single { it.origin == "addon" }
        c.db.recommendations().byIds(listOf(addOn.recommendation_id!!)).single().module_id shouldBe "together"
        phone.visit(id).own.session shouldBe sessionId

        // Without a plan the add-on of a session alone still has to be found.
        c.visits.setOwn(id) { it.copy(used = null) }
        VisitStart.challenge(c, phone.visit(id), sessionId) shouldBe false
    }

    @Test
    fun `the user hears how much the other choice about their challenge would bring`(): Unit = runBlocking {
        c.enrollInOap()
        c.calendar.refresh("test")
        val choice = VisitDays.one(c, null, LocalDate.parse("2026-12-02")).choice()
        val id = phone.agreed(phone.time("2026-12-02T18:30", minutes = 100), OwnPart(days = mapOf("2026-12-02" to choice)))
        suspend fun shares() = phone.visit(id).let { v ->
            val other = v.own.otherChoice.shouldNotBeNull()
            other.from shouldBe v.plan!!.from
            UiPlan.shares(v.jointPlan()!!.seconds) to Shares(other.together, other.near, other.total)
        }
        val (now, other) = shares()
        now shouldNotBe other
        // It is worked out once per plan.
        val calls = phone.mine.calls.size
        c.visitSync.refresh()
        shares() shouldBe (now to other)
        phone.mine.calls.drop(calls) shouldBe listOf("visits")

        // When the user does choose the other session, it is as they were told.
        c.visitSync.choose(id) { it.copy(days = mapOf("2026-12-02" to choice.copy(other = true))) }
        c.visitSync.refresh()
        shares() shouldBe (other to now)
    }
}
