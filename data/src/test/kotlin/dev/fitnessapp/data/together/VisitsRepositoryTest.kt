package dev.fitnessapp.data.together

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.fitnessapp.algo.core.clock.Clock
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.device.DeviceIdentity
import dev.fitnessapp.data.ids.UuidV7Generator
import dev.fitnessapp.data.outbox.OutboxWriter
import dev.fitnessapp.data.repo.WriteContext
import dev.fitnessapp.data.sync.SyncConfig
import dev.fitnessapp.data.sync.SyncScheduler
import dev.fitnessapp.data.telemetry.EventRegistry
import dev.fitnessapp.data.telemetry.TelemetryWriter
import dev.fitnessapp.data.together.FakeVisitServer.Companion.time
import dev.fitnessapp.data.together.FakeVisitServer.Companion.uuid
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** D171: the steps to agree on a visit, and the phone's copy of it (DATA_MODEL 9.10). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VisitsRepositoryTest {
    private var now = 1_798_650_000_000L // 2026-12-30T17:00:00Z
    private val server = FakeVisitServer { now }
    private val phones = mutableListOf<TestPhone>()
    private lateinit var a: TestPhone
    private lateinit var b: TestPhone
    private lateinit var c: TestPhone
    private lateinit var scenarios: VisitScenarios

    private inner class TestPhone(val id: String) {
        var account: String? = id
        val db: FitnessDatabase = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FitnessDatabase::class.java).allowMainThreadQueries().build()
        val remote = server.phone(id)
        val visits: VisitsRepository

        init {
            val ctx = WriteContext(
                DeviceIdentity(ApplicationProvider.getApplicationContext()), "0.1.0-test", Clock { Instant.ofEpochMilli(now) }, { ZoneId.of("Europe/Amsterdam") }, UuidV7Generator({ now }), { account },
            )
            visits = VisitsRepository(
                db, remote, TelemetryWriter(db, OutboxWriter(db), ctx, EventRegistry.bundled()), ctx, SyncScheduler({ error("sync disabled in this test") }, SyncConfig(), enabled = false),
            )
            phones += this
        }

        suspend fun events(): List<String> = db.events().ofTypes(listOf("visit_step", "visit_planned")).map { it.payload }
    }

    @Before
    fun setUp() {
        a = TestPhone(A)
        b = TestPhone(B)
        c = TestPhone(C)
        server.befriend(A, B)
        fun person(p: TestPhone) = VisitScenarios.Person(p.id, p.visits, p.remote)
        scenarios = VisitScenarios(person(a), person(b), person(c)) { now }
    }

    @After
    fun tearDown() = phones.forEach { it.db.close() }

    private suspend fun invite(days: Int = 1, own: OwnPart? = null): String =
        uuid().also { a.visits.step(VisitStep(uuid(), it, StepKind.INVITE, time = time(now, days), friendId = B), own?.let { { _ -> it } }) }

    @Test fun `an invite, a yes and one plan for both`(): Unit = runBlocking { scenarios.invitedAcceptedAndPlanned() }
    @Test fun `another length is confirmed with one tap`(): Unit = runBlocking { scenarios.anotherLengthIsConfirmed() }
    @Test fun `after agreeing the terms stand until the other says yes to new ones`(): Unit = runBlocking { scenarios.aChangeAfterAgreeing() }
    @Test fun `an invite changed before its answer is still an invite`(): Unit = runBlocking { scenarios.anInviteChangedBeforeItsAnswer() }
    @Test fun `a change that waits longer than the agreed day keeps the visit`(): Unit = runBlocking { scenarios.aChangeThatOutlivesTheAgreedDay() }
    @Test fun `an invite nobody answered makes room for another visit`(): Unit = runBlocking { scenarios.anUnansweredInviteMakesRoom() }
    @Test fun `two people who act at the same moment`(): Unit = runBlocking { scenarios.twoAtOnce() }
    @Test fun `a step sent again after a lost answer counts once`(): Unit = runBlocking { scenarios.sentAgainAfterALostAnswer() }
    @Test fun `a plan made from something older is refused`(): Unit = runBlocking { scenarios.aPlanFromSomethingOlderIsRefused() }
    @Test fun `only friends, and at most two weeks ahead`(): Unit = runBlocking { scenarios.onlyFriendsAndOnlyTwoWeeks() }
    @Test fun `in the gym each sees where the other is`(): Unit = runBlocking { scenarios.inTheGym() }

    @Test
    fun `the phone keeps the visits and the user's own choices without a connection`(): Unit = runBlocking {
        val id = invite(own = OwnPart(wish = setOf("LEGS")))
        val own = OwnPart(wish = setOf("LEGS"), days = mapOf("2026-12-31" to DayChoice("e", "A", other = true)))
        a.visits.setOwn(id) { it.copy(days = own.days) }!!.own shouldBe own
        a.remote.failure = TogetherFailure.Offline
        shouldThrow<TogetherException> { a.visits.refresh() }.failure shouldBe TogetherFailure.Offline
        a.visits.observe().first().single().let {
            it.id shouldBe id
            it.own shouldBe own
        }
        a.remote.failure = null
        a.visits.refresh().single().visit.let {
            it.own shouldBe own
            it.choice(LocalDate.of(2026, 12, 31))!!.stays shouldBe false
            it.choice(LocalDate.of(2027, 1, 1)).shouldBeNull()
        }
        a.visits.setOwn(uuid()) { it.copy(seen = true) }.shouldBeNull()
    }

    @Test
    fun `what the friend sent for the plan is not kept on the phone`(): Unit = runBlocking {
        val id = invite()
        val live = a.visits.sendInput(a.visits.refresh().single(), 1, VisitScenarios.input("LEGS"))
        live.inputs.mine(1).shouldNotBeNull()
        b.visits.refresh().single().inputs.theirs(1)!!.read()!!.side.pool shouldBe setOf("leg_press_45")
        b.visits.observe().first().single().let {
            it.id shouldBe id
            it.friendWish shouldBe setOf("LEGS")
        }
        val stored = b.db.visits().all().single().doc
        for (word in listOf("leg_press_45", "pool", "needs", "cap_s", "quads")) stored.contains(word) shouldBe false
    }

    @Test
    fun `after a new install the user's wish comes back from what they sent`(): Unit = runBlocking {
        invite(own = OwnPart(wish = setOf("LEGS", "CORE")))
        a.visits.sendInput(a.visits.refresh().single(), 1, VisitScenarios.input("CORE", "LEGS"))
        TestPhone(A).visits.refresh().single().visit.own.wish shouldBe setOf("CORE", "LEGS")
    }

    @Test
    fun `something from a newer app asks for an update`(): Unit = runBlocking {
        val id = invite()
        a.visits.sendInput(a.visits.refresh().single(), 1, VisitScenarios.input("LEGS"))
        b.visits.refresh().single().visit.needsUpdate shouldBe false
        server.tamper(id, A) { JsonObject(it + ("v" to JsonPrimitive(2))) }
        b.visits.refresh().single().visit.let {
            it.needsUpdate shouldBe true
            it.friendWish shouldBe emptySet()
            it.state shouldBe VisitState.OPEN // the invite itself can be read and answered
        }
    }

    @Test
    fun `an answer for an account that left the phone is not kept`(): Unit = runBlocking {
        invite()
        a.db.visits().clear()
        a.account = null
        a.visits.refresh().shouldBeEmpty()
        a.account = C // another account, while the auth client still has the first one
        a.visits.refresh().shouldBeEmpty()
        a.db.visits().all().shouldBeEmpty()
    }

    @Test
    fun `a sign-in that is gone during the request does not look like an account without visits`(): Unit = runBlocking {
        val id = invite()
        a.remote.signedIn = null
        shouldThrow<TogetherException> { a.visits.refresh() }.failure shouldBe TogetherFailure.Offline
        a.visits.all().single().id shouldBe id
    }

    @Test
    fun `an answer that took long does not take the place of a newer one`(): Unit = runBlocking {
        val slow = CompletableDeferred<Unit>()
        a.remote.slow = slow
        val look = async { a.visits.refresh() }
        while (a.remote.slow != null) yield()
        val id = invite(own = OwnPart(wish = setOf("LEGS")))
        slow.complete(Unit)
        look.await().single().visit.own.wish shouldBe setOf("LEGS")
        a.visits.all().single().let { it.id to it.own.wish } shouldBe (id to setOf("LEGS"))
    }

    @Test
    fun `what the user chose with a step counts from the first look that shows the step`(): Unit = runBlocking {
        // The server has the invite, and the connection breaks before the phone has read it.
        a.remote.fails["visits"] = TogetherFailure.Offline
        shouldThrow<TogetherException> { invite(own = OwnPart(wish = setOf("LEGS"))) }.failure shouldBe TogetherFailure.Offline
        a.remote.fails.clear()
        val v = a.visits.refresh().single().visit
        v.own.wish shouldBe setOf("LEGS")

        // The answer to the step itself gets lost.
        a.remote.answersLost = true
        shouldThrow<TogetherException> { a.visits.step(VisitStep(uuid(), v.id, StepKind.PROPOSE, 2, time(now, 2))) { it.copy(wish = setOf("CORE")) } }
        a.remote.answersLost = false
        a.visits.refresh().single().visit.let { it.terms to it.own.wish } shouldBe (2 to setOf("CORE"))

        // One that never reached the server changes nothing.
        a.remote.failure = TogetherFailure.Offline
        shouldThrow<TogetherException> { a.visits.step(VisitStep(uuid(), v.id, StepKind.PROPOSE, 3, time(now, 3))) { it.copy(wish = setOf("PULL")) } }
        a.remote.failure = null
        a.visits.refresh().single().visit.let { it.terms to it.own.wish } shouldBe (2 to setOf("CORE"))
    }

    @Test
    fun `visits leave the phone when the friendship ends or they are long over`(): Unit = runBlocking {
        invite(1)
        val later = invite(6)
        a.visits.refresh().size shouldBe 2
        now += 4 * DAY
        a.visits.refresh().single().visit.id shouldBe later
        server.part(A, B)
        a.visits.refresh().shouldBeEmpty()
        a.visits.all().shouldBeEmpty()
    }

    @Test
    fun `an invite without an answer is over half an hour after its start`(): Unit = runBlocking {
        invite(1)
        val v = b.visits.refresh().single().visit
        now = v.time.startsMs + 29 * MINUTE
        v.asking(now) shouldBe v.time
        v.stateAt(now) shouldBe VisitState.OPEN
        now += 2 * MINUTE
        v.asking(now).shouldBeNull()
        v.stateAt(now) shouldBe VisitState.CLOSED
        (shouldThrow<TogetherException> { b.visits.step(VisitStep(uuid(), v.id, StepKind.ACCEPT, terms = 1)) }.failure) shouldBe TogetherFailure.Refused("visit_passed")
    }

    @Test
    fun `steps are logged without who or which visit`(): Unit = runBlocking {
        val id = invite(own = OwnPart(wish = setOf("PULL", "LEGS"), days = mapOf("2026-12-31" to DayChoice("e", "A"))))
        shouldThrow<TogetherException> { a.visits.step(VisitStep(uuid(), id, StepKind.ACCEPT, terms = 1)) }
        b.visits.step(VisitStep(uuid(), id, StepKind.ACCEPT, terms = 1)) { it.copy(days = mapOf("2026-12-31" to DayChoice("e", "B", other = true))) }
        a.events() shouldBe listOf(
            """{"challenge":"stays","days_ahead":1,"minutes":75,"result":"ok","step":"invite","wish":["LEGS","PULL"]}""",
            """{"challenge":"stays","days_ahead":1,"minutes":75,"result":"terms_changed","step":"accept","wish":["LEGS","PULL"]}""",
        )
        b.events() shouldBe listOf("""{"challenge":"other","days_ahead":1,"minutes":75,"result":"ok","step":"accept","wish":[]}""")
        val live = b.visits.refresh().single()
        b.visits.planned(live.visit, 1, VisitScenarios.PLAN)
        b.events().last() shouldBe """{"apart":0,"left_out":[],"made_here":false,"minutes":60,"near":0,"same":100,"station":0,"value":0.8,"version":1}"""
    }

    private companion object {
        const val MINUTE = 60_000L
        const val DAY = 24 * 60 * MINUTE
        const val A = "11111111-1111-4111-8111-111111111111"
        const val B = "22222222-2222-4222-8222-222222222222"
        const val C = "33333333-3333-4333-8333-333333333333"
    }
}
