package dev.fitnessapp.data.together

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.fitnessapp.algo.core.clock.Clock
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.device.DeviceIdentity
import dev.fitnessapp.data.ids.UuidV7Generator
import dev.fitnessapp.data.outbox.OutboxWriter
import dev.fitnessapp.data.remote.SupabaseFactory
import dev.fitnessapp.data.repo.WriteContext
import dev.fitnessapp.data.sync.LocalSupabaseStack
import dev.fitnessapp.data.sync.SyncConfig
import dev.fitnessapp.data.sync.SyncScheduler
import dev.fitnessapp.data.telemetry.EventRegistry
import dev.fitnessapp.data.telemetry.TelemetryWriter
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * D170-D173, DATA_MODEL 17.7: the app's own requests about friends and visits against the local stack, by accounts that are
 * signed in at the same time. The rules themselves are tested in SQL (`supabase/tests/fitness_together_tests.sql`); here it is whether
 * the client sends what they expect, reads their answers, and what happens when two phones do something at once. Synthetic
 * accounts only. Run it with `supabase/tests/run_sync_e2e.sh`; every other test run skips it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TogetherEndToEndTest {
    private val phones = mutableListOf<Phone>()

    @Before
    fun setUp() {
        assumeTrue("needs the local Supabase stack: run supabase/tests/run_sync_e2e.sh", LocalSupabaseStack.publishableKey.isNotEmpty())
        LocalSupabaseStack.reconnect()
    }

    @After
    fun tearDown() {
        if (LocalSupabaseStack.publishableKey.isEmpty()) return
        LocalSupabaseStack.reconnect()
        blocking { phones.forEach { it.close() } }
    }

    private fun blocking(block: suspend () -> Unit): Unit = runBlocking { block() }

    // ------------------------------------------------------------------------------------------ friends

    @Test
    fun `a code makes two people friends under the names they gave`() = blocking {
        val (a, b, c) = phones("Robin", "Sanne", "Tim")
        a.friends.refresh().shouldBeEmpty()
        val code = a.friends.code("Robin")
        FriendCode.isCode(code.code) shouldBe true
        (code.expiresAtMs - System.currentTimeMillis()) shouldBeGreaterThan 23 * 3_600_000L
        a.friends.code("Robin") shouldBe code // the same one as long as it is open
        a.friends.check(code, emptySet()) shouldBe ShownCode.Open

        val added = b.friends.enter(uuid(), "Sanne", code.code, CodeVia.TYPED).shouldBeInstanceOf<CodeResult.Added>().friend
        (added.friend_id to added.name) shouldBe (a.uid to "Robin")
        val used = a.friends.check(code, emptySet()).shouldBeInstanceOf<ShownCode.Used>().friend
        (used.friend_id to used.name) shouldBe (b.uid to "Sanne")

        // It worked once, and nobody else sees anything of it.
        c.friends.enter(uuid(), "Tim", code.code, CodeVia.TYPED) shouldBe CodeResult.Wrong
        c.friends.refresh().shouldBeEmpty()
        c.remote.openCode() shouldBe null
        val next = a.friends.code("Robin")
        (next.code != code.code) shouldBe true
        a.friends.enter(uuid(), "Robin", next.code, CodeVia.TYPED) shouldBe CodeResult.Own

        // Removing works from either side, and a second time it changes nothing.
        b.friends.remove(a.uid)
        a.friends.refresh().shouldBeEmpty()
        a.friends.remove(b.uid)
        b.friends.refresh().shouldBeEmpty()
    }

    @Test
    fun `a code sent again after a lost answer gives the first result`() = blocking {
        val (a, b) = phones("Robin", "Sanne")
        val code = a.friends.code("Robin").code
        val id = uuid()
        LocalSupabaseStack.disconnect()
        shouldThrow<TogetherException> { b.friends.enter(id, "Sanne", code, CodeVia.SCAN) }.failure shouldBe TogetherFailure.Offline
        LocalSupabaseStack.reconnect()
        // Whether or not the first request still arrives, the phone hears "friend" and not "wrong".
        repeat(2) { b.friends.enter(id, "Sanne", code, CodeVia.SCAN).shouldBeInstanceOf<CodeResult.Added>().friend.friend_id shouldBe a.uid }
        LocalSupabaseStack.sql("select count(*) from fitness.friend_code_uses where user_id = '${b.uid}';") shouldBe listOf("1")
    }

    @Test
    fun `one code entered by two people at once gives one friend`() = blocking {
        val (a, b, c) = phones("Robin", "Sanne", "Tim")
        repeat(5) {
            val code = a.friends.code("Robin").code
            val results = atOnce({ b.friends.enter(uuid(), "Sanne", code, CodeVia.TYPED) }, { c.friends.enter(uuid(), "Tim", code, CodeVia.TYPED) })
            results.count { it is CodeResult.Added } shouldBe 1
            results.count { it is CodeResult.Wrong } shouldBe 1
            a.friends.refresh().size shouldBe 1
            a.friends.remove(a.friends.refresh().single().friend_id)
        }
    }

    @Test
    fun `two people who enter each other's code at once both succeed`() = blocking {
        val (a, b) = phones("Robin", "Sanne")
        repeat(8) {
            val ofA = a.friends.code("Robin").code
            val ofB = b.friends.code("Sanne").code
            val results = atOnce({ a.friends.enter(uuid(), "Robin", ofB, CodeVia.TYPED) }, { b.friends.enter(uuid(), "Sanne", ofA, CodeVia.TYPED) })
            results.all { it is CodeResult.Added } shouldBe true
            a.friends.refresh().map { it.friend_id to it.name } shouldBe listOf(b.uid to "Sanne")
            b.friends.refresh().map { it.friend_id to it.name } shouldBe listOf(a.uid to "Robin")
            a.friends.remove(b.uid)
        }
    }

    @Test
    fun `ten wrong codes an hour is the limit, also when they are sent at once`() = blocking {
        val (a, b) = phones("Robin", "Sanne")
        val results = coroutineScope {
            (1..16).map { n -> async(Dispatchers.IO) { runCatching { a.friends.enter(uuid(), "Robin", "2222222" + FriendCode.ALPHABET[n], CodeVia.TYPED) } } }.awaitAll()
        }
        results.count { it.getOrNull() == CodeResult.Wrong } shouldBe 10
        results.mapNotNull { (it.exceptionOrNull() as? TogetherException)?.failure } shouldBe List(6) { TogetherFailure.Refused("too_many_codes") }
        // A right one is refused as well, and it stays good for when the hour is over.
        val code = b.friends.code("Sanne").code
        shouldThrow<TogetherException> { a.friends.enter(uuid(), "Robin", code, CodeVia.TYPED) }.failure shouldBe TogetherFailure.Refused("too_many_codes")
        LocalSupabaseStack.sql("update fitness.friend_code_uses set created_at = created_at - interval '61 minutes' where user_id = '${a.uid}';")
        a.friends.enter(uuid(), "Robin", code, CodeVia.TYPED).shouldBeInstanceOf<CodeResult.Added>().friend.friend_id shouldBe b.uid
    }

    /** Such a request is rolled back, so it does not count as a try. It must not say either what the code would have done. */
    @Test
    fun `a request made to fail does not tell whether a code is good`() = blocking {
        val (a, b) = phones("Robin", "Sanne")
        val code = a.friends.code("Robin")
        suspend fun answerTo(typed: String): String? = shouldThrow<PostgrestRestException> {
            val row = mapOf("id" to uuid(), "name" to "Sanne", "code" to typed).mapValues { JsonPrimitive(it.value) }
            b.client.from("friend_code_uses").insert(listOf(JsonObject(row))) { select(Columns.raw("result::int")) }
        }.error
        answerTo(code.code) shouldBe answerTo("22222222")
        LocalSupabaseStack.sql("select count(*) from fitness.friend_code_uses where user_id = '${b.uid}';") shouldBe listOf("0")
        a.friends.check(code, emptySet()) shouldBe ShownCode.Open
    }

    @Test
    fun `an expired sign-in is renewed and nobody signed in is no request`() = blocking {
        val a = phones("Robin").single()
        val session = a.client.auth.currentSessionOrNull()!!
        // The server no longer accepts the access token, and the refresh token is still good.
        a.client.auth.importSession(session.copy(accessToken = session.accessToken.dropLast(6) + "AAAAAA"), autoRefresh = false)
        a.friends.refresh().shouldBeEmpty()
        (a.client.auth.currentSessionOrNull()!!.accessToken != session.accessToken) shouldBe true
        a.client.auth.signOut()
        shouldThrow<TogetherException> { a.friends.refresh() }.failure shouldBe TogetherFailure.SignedOut
    }

    @Test
    fun `an account that may not use the app gets no friends`() = blocking {
        val a = phones("Robin").single()
        LocalSupabaseStack.sql("update fitness_private.registration set open = false where id = 1;")
        try {
            shouldThrow<TogetherException> { a.friends.code("Robin") }.failure shouldBe TogetherFailure.Other("42501")
        } finally {
            LocalSupabaseStack.sql("update fitness_private.registration set open = true where id = 1;")
        }
    }

    // ------------------------------------------------------------------------------------------ visits

    /** Every scenario of [VisitScenarios], one after the other for the same three people: each uses its own days. */
    @Test
    fun `two friends agree on visits and plan them`() = blocking {
        val s = scenarios()
        s.invitedAcceptedAndPlanned()
        s.anotherLengthIsConfirmed()
        s.aChangeAfterAgreeing()
        s.anInviteChangedBeforeItsAnswer()
        s.aChangeThatOutlivesTheAgreedDay()
        s.anUnansweredInviteMakesRoom()
        s.twoAtOnce()
        s.sentAgainAfterALostAnswer()
        s.aPlanFromSomethingOlderIsRefused()
        s.onlyFriendsAndOnlyTwoWeeks()
        s.inTheGym()
    }

    @Test
    fun `two plans sent at the same moment leave one`() = blocking {
        val (a, b) = friends()
        val id = uuid()
        a.visits.step(VisitStep(uuid(), id, StepKind.INVITE, time = FakeVisitServer.time(System.currentTimeMillis(), 1), friendId = b.uid))
        b.visits.step(VisitStep(uuid(), id, StepKind.ACCEPT, terms = 1))
        val revs = atOnce({ a.visits.sendInput(a.visits.refresh().single(), 1, VisitScenarios.input("LEGS")) }, { b.visits.sendInput(b.visits.refresh().single(), 1, VisitScenarios.input()) }).map { it.inputs.mine(1)!!.rev }
        revs shouldBe listOf(1, 1)
        repeat(3) { round ->
            val live = listOf(a, b).map { it to it.visits.refresh().single().visit }
            val results = atOnce({ runCatching { live[0].let { (p, v) -> p.visits.sendPlan(v, 1, 1, 1, VisitScenarios.PLAN) } } }, { runCatching { live[1].let { (p, v) -> p.visits.sendPlan(v, 1, 1, 1, VisitScenarios.PLAN) } } })
            results.count { it.isSuccess } shouldBe 1
            results.mapNotNull { (it.exceptionOrNull() as? TogetherException)?.failure } shouldBe listOf(TogetherFailure.Refused("plan_changed"))
            a.visits.refresh().single().visit.current!!.version shouldBe round + 1
        }
        LocalSupabaseStack.sql("select count(*) from fitness.visit_plans where visit_id = '$id';") shouldBe listOf("1")
    }

    @Test
    fun `two invites for one day that cross leave one`() = blocking {
        val (a, b) = friends()
        val time = FakeVisitServer.time(System.currentTimeMillis(), 2)
        val results = atOnce(
            { runCatching { a.visits.step(VisitStep(uuid(), uuid(), StepKind.INVITE, time = time, friendId = b.uid)) } },
            { runCatching { b.visits.step(VisitStep(uuid(), uuid(), StepKind.INVITE, time = time, friendId = a.uid)) } },
        )
        results.count { it.isSuccess } shouldBe 1
        results.mapNotNull { (it.exceptionOrNull() as? TogetherException)?.failure } shouldBe listOf(TogetherFailure.Refused("visit_exists"))
        a.visits.refresh().single().visit.id shouldBe b.visits.refresh().single().visit.id
    }

    @Test
    fun `an invite without a connection can be sent again`() = blocking {
        val (a, b) = friends()
        val step = VisitStep(uuid(), uuid(), StepKind.INVITE, time = FakeVisitServer.time(System.currentTimeMillis(), 1), friendId = b.uid)
        LocalSupabaseStack.disconnect()
        shouldThrow<TogetherException> { a.visits.step(step) }.failure shouldBe TogetherFailure.Offline
        LocalSupabaseStack.reconnect()
        repeat(2) { a.visits.step(step).single().visit.terms shouldBe 1 }
        // Removing the friend takes the visit away on both phones.
        b.friends.remove(a.uid)
        a.visits.refresh().shouldBeEmpty()
        a.visits.all().shouldBeEmpty()
    }

    // ------------------------------------------------------------------------------------------ requests that overlap

    @Test
    fun `a step sent again while the first try still runs counts once`() = blocking {
        val (a, b) = friends()
        val time = FakeVisitServer.time(System.currentTimeMillis(), 1)
        val invite = VisitStep(uuid(), uuid(), StepKind.INVITE, time = time, friendId = b.uid)
        val asks = "insert into fitness.visit_actions (id, visit_id, kind, friend_id, day, starts_at, minutes) " +
            "values ('${invite.id}', '${invite.visitId}', 'invite', '${b.uid}', '${time.day}', '${Instant.ofEpochMilli(time.startsMs)}', ${time.minutes});"
        during(a, asks) { a.visits.step(invite) }.single().visit.state shouldBe VisitState.OPEN
        val yes = VisitStep(uuid(), invite.visitId, StepKind.ACCEPT, terms = 1)
        during(b, "insert into fitness.visit_actions (id, visit_id, kind, terms) values ('${yes.id}', '${yes.visitId}', 'accept', 1);") { b.visits.step(yes) }
            .single().visit.state shouldBe VisitState.AGREED
        LocalSupabaseStack.sql("select count(*) from fitness.visit_actions where visit_id = '${invite.visitId}';") shouldBe listOf("2")
    }

    @Test
    fun `an invite sent while the friend ends the friendship leaves no visit`() = blocking {
        val (a, b) = friends()
        val time = FakeVisitServer.time(System.currentTimeMillis(), 1)
        val asks = "insert into fitness.visit_actions (id, visit_id, kind, friend_id, day, starts_at, minutes) " +
            "values ('${uuid()}', '${uuid()}', 'invite', '${b.uid}', '${time.day}', '${Instant.ofEpochMilli(time.startsMs)}', 60);"
        during(a, asks) { b.friends.remove(a.uid) }
        a.friends.refresh().shouldBeEmpty()
        a.visits.refresh().shouldBeEmpty()
        b.visits.refresh().shouldBeEmpty()
    }

    @Test
    fun `two people who remove each other at once both succeed`() = blocking {
        val (a, b) = friends()
        // Somebody holds one of the two rows, so that both removals are under way before either can finish.
        during(null, "select 1 from fitness.friends where user_id = '${b.uid}' for update;") {
            coroutineScope {
                val first = async(Dispatchers.IO) { b.friends.remove(a.uid) }
                delay(300)
                a.friends.remove(b.uid)
                first.await()
            }
        }
        a.friends.refresh().shouldBeEmpty()
        b.friends.refresh().shouldBeEmpty()
    }

    @Test
    fun `two phones of one person that ask for a code at once both get one`() = blocking {
        val a = phones("Robin").single()
        val code = during(a, "insert into fitness.friend_codes (name) values ('Robin');") { a.remote.makeCode("Robin") }
        a.remote.openCode() shouldBe code // the last one counts
    }

    // ------------------------------------------------------------------------------------------ push messages

    /** What the Edge Function does with a call is tested with the function itself (DATA_MODEL 19.12); here it is not there. */
    @Test
    fun `a phone registers for the account that signed in last`() = blocking {
        val (a, b) = phones("Robin", "Sanne")
        fun owners(id: String) = LocalSupabaseStack.sql("select user_id from fitness.push_registrations where installation_id = '$id';")
        val id = "phone-" + uuid()
        repeat(2) { a.push.register(id) }
        owners(id) shouldBe listOf(a.uid)
        b.push.register(id)
        owners(id) shouldBe listOf(b.uid)
        a.push.unregister(id) // it is not theirs any more
        owners(id) shouldBe listOf(b.uid)
        b.push.unregister(id)
        owners(id).shouldBeEmpty()
        shouldThrow<TogetherException> { a.push.register("no phone") }.failure shouldBe TogetherFailure.Other("23514")
        shouldThrow<TogetherException> { a.push.tell(uuid()) }.failure.shouldBeInstanceOf<TogetherFailure.Other>()
    }

    // ------------------------------------------------------------------------------------------ phones

    /** Two people who are friends, and a third who is not. */
    private suspend fun friends(): List<Phone> = phones("Robin", "Sanne", "Tim").also { (a, b) ->
        b.friends.enter(uuid(), "Sanne", a.friends.code("Robin").code, CodeVia.TYPED).shouldBeInstanceOf<CodeResult.Added>()
    }

    private suspend fun scenarios(): VisitScenarios = friends().map { VisitScenarios.Person(it.uid, it.visits, it.visitsRemote) }.let { (a, b, c) -> VisitScenarios(a, b, c) { System.currentTimeMillis() } }

    private fun uuid(): String = UUID.randomUUID().toString()

    /** Runs [block] while [statement] of [who] (null: the database's owner) has been done and is not committed yet. */
    private suspend fun <T> during(who: Phone?, statement: String, block: suspend () -> T): T = coroutineScope {
        val sleep = "select pg_sleep(${2 + sleeps++ / 1000.0});"
        val signedIn = who?.let { "select set_config('request.jwt.claims', '{\"sub\":\"${it.uid}\",\"role\":\"authenticated\"}', true); set local role authenticated;" }.orEmpty()
        val open = async(Dispatchers.IO) { LocalSupabaseStack.sql("begin; $signedIn $statement $sleep commit;") }
        while (LocalSupabaseStack.sql("select count(*) from pg_stat_activity where query = '$sleep' and state = 'active';") == listOf("0")) check(open.isActive) { open.await() }
        block().also { open.await() }
    }

    private var sleeps = 1

    /** Runs both at the same moment, each on its own connection. */
    private suspend fun <T> atOnce(first: suspend () -> T, second: suspend () -> T): List<T> =
        coroutineScope { listOf(async(Dispatchers.IO) { first() }, async(Dispatchers.IO) { second() }).awaitAll() }

    /** One phone per name, each signed in as a new account. */
    private suspend fun phones(vararg names: String): List<Phone> = coroutineScope {
        names.map { async(Dispatchers.IO) { Phone(it).also { p -> p.signIn() } } }.awaitAll().also { phones += it }
    }

    /** What the app has for friends and visits: its client, its requests, and its database in memory. */
    private class Phone(val name: String) {
        val uid: String = UUID.randomUUID().toString()
        private val password = UUID.randomUUID().toString()
        private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db: FitnessDatabase = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java).allowMainThreadQueries().build()
        val client = SupabaseFactory.create(LocalSupabaseStack.URL, LocalSupabaseStack.publishableKey) {
            sessionManager = MemorySessionManager()
            codeVerifierCache = MemoryCodeVerifierCache()
        }
        private val ctx = WriteContext(
            DeviceIdentity(context), "0.0.0-e2e", Clock { Instant.now() }, { ZoneId.of("Europe/Amsterdam") }, UuidV7Generator({ System.currentTimeMillis() }), { uid },
        )
        private val telemetry = TelemetryWriter(db, OutboxWriter(db), ctx, EventRegistry.bundled())
        private val scheduler = SyncScheduler({ error("no sync in this test") }, SyncConfig(), enabled = false)
        val remote = PostgrestFriendsRemote { client }
        val friends = FriendsRepository(db, remote, telemetry, ctx, scheduler)
        val visitsRemote = PostgrestVisitsRemote { client }
        val visits = VisitsRepository(db, visitsRemote, telemetry, ctx, scheduler)
        val push = SupabasePushRemote { client }

        suspend fun signIn() {
            LocalSupabaseStack.createUser(uid, "$uid@fixture.invalid", password)
            client.auth.signInWith(Email) {
                email = "$uid@fixture.invalid"
                password = this@Phone.password
            }
        }

        suspend fun close() {
            client.close()
            db.close()
        }
    }
}
