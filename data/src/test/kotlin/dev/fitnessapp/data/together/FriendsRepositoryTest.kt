package dev.fitnessapp.data.together

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.fitnessapp.algo.core.clock.Clock
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.db.local.FriendEntity
import dev.fitnessapp.data.db.local.VisitEntity
import dev.fitnessapp.data.device.DeviceIdentity
import dev.fitnessapp.data.ids.UuidV7Generator
import dev.fitnessapp.data.outbox.OutboxWriter
import dev.fitnessapp.data.repo.WriteContext
import dev.fitnessapp.data.sync.SyncConfig
import dev.fitnessapp.data.sync.SyncScheduler
import dev.fitnessapp.data.telemetry.EventRegistry
import dev.fitnessapp.data.telemetry.TelemetryWriter
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/** D170, UX 28.2: the phone's copy of the friend list, the open code and what an entered code gives. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FriendsRepositoryTest {
    private lateinit var db: FitnessDatabase
    private lateinit var friends: FriendsRepository
    private var me: String? = "11111111-1111-4111-8111-111111111111"
    private val server = Server()
    private var now = 1_798_650_000_000L

    /** Answers as the server does; what it may answer is tested against the real one in [TogetherEndToEndTest]. */
    private inner class Server : FriendsRemote {
        var friends = listOf<FriendRow>()
        var open: FriendCodeRow? = null
        var use: () -> CodeUseRow = { CodeUseRow("wrong") }
        var failure: TogetherFailure? = null
        var onFriends: () -> Unit = {}
        var made = 0
        val removed = mutableListOf<String>()
        var signedIn: String? = me

        private fun <T> answer(value: () -> T): T = failure?.let { throw TogetherException(it) } ?: value()

        override fun userId(): String? = signedIn
        override suspend fun friends(): List<FriendRow> = answer { friends.also { onFriends() } }
        override suspend fun remove(friendId: String) = answer { removed += friendId }
        override suspend fun openCode(): FriendCodeRow? = answer { open }
        override suspend fun makeCode(name: String): FriendCodeRow = answer {
            made++
            FriendCodeRow("ABCD234$made", name, now + DAY).also { open = it }
        }
        override suspend fun useCode(id: String, name: String, code: String): CodeUseRow = answer { use() }
    }

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        db = Room.inMemoryDatabaseBuilder(app, FitnessDatabase::class.java).allowMainThreadQueries().build()
        val ctx = WriteContext(
            DeviceIdentity(app), "0.1.0-test", Clock { Instant.ofEpochMilli(now) }, { ZoneId.of("Europe/Amsterdam") }, UuidV7Generator({ now }), { me },
        )
        val telemetry = TelemetryWriter(db, OutboxWriter(db), ctx, EventRegistry.bundled())
        friends = FriendsRepository(db, server, telemetry, ctx, SyncScheduler({ error("sync disabled in this test") }, SyncConfig(), enabled = false))
    }

    @After
    fun tearDown() = db.close()

    private suspend fun events(): List<String> =
        db.events().ofTypes(listOf("friend_added", "friend_code_refused", "friend_removed")).map { it.event_type + it.payload }

    @Test
    fun `the list is kept on the phone and follows the server`(): Unit = runBlocking {
        server.friends = listOf(FriendRow(SANNE, "Sanne", 5), FriendRow(TIM, "tim", 9), FriendRow(ALI, "Ali", 7))
        friends.refresh()
        friends.observe().first().map { it.name } shouldBe listOf("Ali", "Sanne", "tim")
        server.failure = TogetherFailure.Offline
        shouldThrow<TogetherException> { friends.refresh() }.failure shouldBe TogetherFailure.Offline
        friends.observe().first().size shouldBe 3
        server.failure = null
        server.friends = listOf(FriendRow(SANNE, "Sanne V.", 5))
        friends.refresh()
        friends.observe().first() shouldBe listOf(FriendEntity(SANNE, "Sanne V.", 5))
    }

    @Test
    fun `an answer for an account that left the phone is not kept`(): Unit = runBlocking {
        server.friends = listOf(FriendRow(SANNE, "Sanne", 5))
        // Erased while the request was under way (D155), and then another account signed in.
        server.onFriends = { me = null }
        friends.refresh()
        db.friends().all().shouldBeEmpty()
        me = TIM
        server.onFriends = {}
        friends.refresh() // the auth client still has the first account
        db.friends().all().shouldBeEmpty()
        server.signedIn = TIM
        friends.refresh()
        db.friends().all().size shouldBe 1
    }

    @Test
    fun `an open code is shown again until it nearly expires or the name changes`(): Unit = runBlocking {
        val first = friends.code("Robin")
        first shouldBe OpenCode("ABCD2341", "Robin", now + DAY)
        friends.code("Robin") shouldBe first
        now += DAY - 31 * MINUTE
        friends.code("Robin") shouldBe first
        now += 2 * MINUTE
        friends.code("Robin").code shouldBe "ABCD2342"
        friends.code("Sach").code shouldBe "ABCD2343"
        server.made shouldBe 3
    }

    @Test
    fun `a code on the screen is open, used by a new friend, or gone`(): Unit = runBlocking {
        server.friends = listOf(FriendRow(ALI, "Ali", 1))
        val known = friends.refresh().map { it.friend_id }.toSet()
        val code = friends.code("Robin")
        friends.check(code, known) shouldBe ShownCode.Open

        server.open = null
        server.friends += FriendRow(SANNE, "Sanne", 2)
        friends.check(code, known) shouldBe ShownCode.Used(FriendEntity(SANNE, "Sanne", 2))
        events() shouldBe listOf("""friend_added{"via":"shown"}""")

        // Somebody who already was a friend used it, or it expired.
        friends.check(friends.code("Robin").also { server.open = null }, known + SANNE) shouldBe ShownCode.Gone
        // Another phone of the same account made a newer one.
        val old = friends.code("Robin")
        server.makeCode("Robin")
        friends.check(old, known + SANNE) shouldBe ShownCode.Gone
        events().size shouldBe 1
    }

    @Test
    fun `an entered code gives a friend, or says why not`(): Unit = runBlocking {
        friends.enter("1", "Robin", "K7QM2XRD", CodeVia.TYPED) shouldBe CodeResult.Wrong
        server.use = { CodeUseRow("own") }
        friends.enter("2", "Robin", "K7QM2XRD", CodeVia.SCAN) shouldBe CodeResult.Own
        server.use = { throw TogetherException(TogetherFailure.Refused("too_many_codes")) }
        shouldThrow<TogetherException> { friends.enter("3", "Robin", "K7QM2XRD", CodeVia.TYPED) }.failure shouldBe TogetherFailure.Refused("too_many_codes")
        server.use = { CodeUseRow("friend", SANNE) }
        server.friends = listOf(FriendRow(SANNE, "Sanne", 2))
        friends.enter("4", "Robin", "K7QM2XRD", CodeVia.SCAN) shouldBe CodeResult.Added(FriendEntity(SANNE, "Sanne", 2))
        db.friends().all().map { it.name } shouldBe listOf("Sanne")
        events() shouldBe listOf(
            """friend_code_refused{"reason":"wrong","via":"typed"}""", """friend_code_refused{"reason":"own","via":"scan"}""",
            """friend_code_refused{"reason":"too_many_codes","via":"typed"}""", """friend_added{"via":"scan"}""",
        )
    }

    @Test
    fun `without a connection nothing is logged and the friend stays`(): Unit = runBlocking {
        server.friends = listOf(FriendRow(SANNE, "Sanne", 2))
        friends.refresh()
        db.visits().upsert(listOf(VisitEntity("1", SANNE, now, "{}"), VisitEntity("2", TIM, now, "{}")))
        server.failure = TogetherFailure.Offline
        shouldThrow<TogetherException> { friends.enter("1", "Robin", "K7QM2XRD", CodeVia.TYPED) }
        shouldThrow<TogetherException> { friends.remove(SANNE) }
        db.friends().all().size shouldBe 1
        db.visits().all().size shouldBe 2
        events().shouldBeEmpty()
        server.failure = null
        friends.remove(SANNE)
        server.removed shouldBe listOf(SANNE)
        db.friends().all().shouldBeEmpty()
        db.visits().all().map { it.friend_id } shouldBe listOf(TIM)
        events() shouldBe listOf("friend_removed{}")
    }

    private companion object {
        const val SANNE = "22222222-2222-4222-8222-222222222222"
        const val TIM = "33333333-3333-4333-8333-333333333333"
        const val ALI = "44444444-4444-4444-8444-444444444444"
        const val MINUTE = 60_000L
        const val DAY = 86_400_000L
    }
}
