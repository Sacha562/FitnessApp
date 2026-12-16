package dev.fitnessapp.data.account

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.fitnessapp.algo.core.clock.Clock
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.device.DeviceIdentity
import dev.fitnessapp.data.ids.UuidV7Generator
import dev.fitnessapp.data.outbox.OutboxWriter
import dev.fitnessapp.data.repo.PreferenceRepository
import dev.fitnessapp.data.repo.WriteContext
import dev.fitnessapp.data.sync.RunOutcome
import dev.fitnessapp.data.sync.SyncConfig
import dev.fitnessapp.data.sync.SyncEngine
import dev.fitnessapp.data.sync.SyncRemote
import dev.fitnessapp.data.sync.SyncScheduler
import dev.fitnessapp.data.sync.SyncState
import dev.fitnessapp.data.sync.syncTables
import dev.fitnessapp.data.telemetry.EventRegistry
import dev.fitnessapp.data.telemetry.TelemetryWriter
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.Instant
import java.time.ZoneId

/**
 * D152: a phone without a syncing account (local-only, moved, no account) queues nothing and never reaches the
 * server; the same writes queue as before once the account syncs. D155: a signed-out account still queues its
 * changes, but nothing reaches the server until it signs in again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncGatingTest {
    private lateinit var db: FitnessDatabase
    private lateinit var ctx: WriteContext
    private var syncing = false
    private val uid = "0a0a0a0a-0000-4000-8000-000000000001"
    private val now = 1_795_000_000_000L
    private val touched = ArrayList<String>()

    /** A server that records and refuses every call. */
    private val remote = Proxy.newProxyInstance(SyncRemote::class.java.classLoader, arrayOf(SyncRemote::class.java)) { _, m, _ ->
        touched += m.name
        throw IllegalStateException("the server was reached: ${m.name}")
    } as SyncRemote

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        db = Room.inMemoryDatabaseBuilder(app, FitnessDatabase::class.java).allowMainThreadQueries().build()
        ctx = WriteContext(DeviceIdentity(app), "0.9.0-test", Clock { Instant.ofEpochMilli(now) }, { ZoneId.of("Europe/Amsterdam") }, UuidV7Generator({ now }), { uid })
    }

    @After
    fun tearDown() = db.close()

    private fun blocking(block: suspend () -> Unit): Unit = runBlocking { block() }

    @Test
    fun `the outbox writer queues nothing while the account does not sync`() = blocking {
        val outbox = OutboxWriter(db) { syncing }
        val telemetry = TelemetryWriter(db, outbox, ctx, EventRegistry.bundled())
        val scheduler = SyncScheduler({ error("no WorkManager in this test") }, SyncConfig()) { false }
        val prefs = PreferenceRepository(db, outbox, telemetry, ctx, scheduler)

        prefs.set("ex-1", "dislike", "detail")
        db.outbox().depth() shouldBe 0
        db.exercisePrefs().live().size shouldBe 1 // the write itself happens

        syncing = true
        prefs.set("ex-1", "like", "detail")
        (db.outbox().depth() > 0) shouldBe true
    }

    @Test
    fun `the scheduler enqueues no work while sync is off`() {
        val scheduler = SyncScheduler({ error("WorkManager was reached") }, SyncConfig()) { false }
        scheduler.request(immediate = true)
        scheduler.request()
        scheduler.expedited()
        scheduler.ensurePeriodic()
    }

    @Test
    fun `an inactive sync engine stops without touching the server`() = blocking {
        val outbox = OutboxWriter(db) { false }
        val telemetry = TelemetryWriter(db, outbox, ctx, EventRegistry.bundled())
        val engine = SyncEngine(
            db, remote, syncTables(db), outbox, telemetry, { "device" }, SyncConfig(), { now }, "0".repeat(64),
            active = { false },
        )
        engine.run("foreground") shouldBe RunOutcome.STOPPED
        engine.state.value shouldBe SyncState.Idle
        touched.shouldBeEmpty()
    }

    @Test
    fun `a run stops storing pulled rows once the account stops syncing`() = blocking {
        syncing = true
        val pulling = Proxy.newProxyInstance(SyncRemote::class.java.classLoader, arrayOf(SyncRemote::class.java)) { _, m, _ ->
            when (m.name) {
                "userId" -> uid
                "awaitAuthLoaded" -> Unit
                "authRefreshPending" -> false
                "pullGlobal" -> emptyList<JsonObject>()
                "pullPage" -> {
                    // The sign-out erase forgets the account while this page is on its way.
                    syncing = false
                    listOf(buildJsonObject { put("id", "row-of-the-old-account") })
                }
                else -> error("unexpected call ${m.name}")
            }
        } as SyncRemote
        val outbox = OutboxWriter(db) { syncing }
        val telemetry = TelemetryWriter(db, outbox, ctx, EventRegistry.bundled())
        val engine = SyncEngine(db, pulling, syncTables(db), outbox, telemetry, { "device" }, SyncConfig(), { now }, "0".repeat(64), active = { syncing })

        engine.run("foreground") shouldBe RunOutcome.STOPPED
        engine.state.value shouldBe SyncState.Idle
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM sync_cursor").use { c -> c.moveToFirst(); c.getInt(0) } shouldBe 0
        db.events().ofTypes(listOf("sync_run", "sync_error")).shouldBeEmpty()
    }

    @Test
    fun `a signed-out account queues its changes, but nothing syncs until it signs in again`() = blocking {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        app.getSharedPreferences("account", Context.MODE_PRIVATE).edit().clear().commit()
        val url = "https://current.supabase.co"
        val store = AccountStore(app, "https://legacy.supabase.co")
        store.remember(uid, "a@b.c", url)
        val gate = SyncGate(true, store, url)
        gate.queuesUploads() shouldBe true
        gate.syncActive() shouldBe true

        store.markSignedOut()
        gate.queuesUploads() shouldBe true
        gate.syncActive() shouldBe false
        // The wiring of AppContainer: the outbox writer queues while the scheduler and the engine stop.
        val outbox = OutboxWriter(db) { gate.queuesUploads() }
        val telemetry = TelemetryWriter(db, outbox, ctx, EventRegistry.bundled())
        var workManagerCalls = 0
        val scheduler = SyncScheduler({ workManagerCalls++; error("WorkManager was reached") }, SyncConfig()) { gate.syncActive() }
        val prefs = PreferenceRepository(db, outbox, telemetry, ctx, scheduler)
        prefs.set("ex-1", "dislike", "detail")
        (db.outbox().depth() > 0) shouldBe true
        scheduler.request(immediate = true)
        scheduler.expedited()
        scheduler.ensurePeriodic()
        workManagerCalls shouldBe 0
        val engine = SyncEngine(
            db, remote, syncTables(db), outbox, telemetry, { "device" }, SyncConfig(), { now }, "0".repeat(64),
            active = { gate.syncActive() },
        )
        engine.run("foreground") shouldBe RunOutcome.STOPPED
        engine.state.value shouldBe SyncState.Idle
        touched.shouldBeEmpty()

        // The same account signs in again: the queued changes are there and sync runs again.
        store.remember(uid, "a@b.c", url)
        gate.syncActive() shouldBe true
        shouldThrow<IllegalStateException> { scheduler.request(immediate = true) }
        (workManagerCalls > 0) shouldBe true
        runCatching { engine.run("foreground") }
        touched.isEmpty() shouldBe false
    }

    @Test
    fun `a build without sync neither queues nor syncs, signed in or not`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        app.getSharedPreferences("account", Context.MODE_PRIVATE).edit().clear().commit()
        val url = "https://current.supabase.co"
        val store = AccountStore(app, "https://legacy.supabase.co")
        store.remember(uid, "a@b.c", url)
        val gate = SyncGate(false, store, url)
        gate.queuesUploads() shouldBe false
        gate.syncActive() shouldBe false
        store.markSignedOut()
        gate.queuesUploads() shouldBe false
        gate.syncActive() shouldBe false
    }

    @Test
    fun `the fake server refuses calls, so the inactive test proves the gate`() = blocking {
        val outbox = OutboxWriter(db) { false }
        val telemetry = TelemetryWriter(db, outbox, ctx, EventRegistry.bundled())
        val engine = SyncEngine(db, remote, syncTables(db), outbox, telemetry, { "device" }, SyncConfig(), { now }, "0".repeat(64), active = { true })
        runCatching { engine.run("foreground") }
        touched.isEmpty() shouldBe false
    }
}
