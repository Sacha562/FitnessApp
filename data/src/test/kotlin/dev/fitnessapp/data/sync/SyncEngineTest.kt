package dev.fitnessapp.data.sync

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import dev.fitnessapp.algo.core.clock.Clock
import dev.fitnessapp.data.account.AccountAdoption
import dev.fitnessapp.data.account.AccountStore
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.db.entity.GymEntity
import dev.fitnessapp.data.db.entity.SessionBlockEntity
import dev.fitnessapp.data.db.entity.WorkoutSessionEntity
import dev.fitnessapp.data.db.local.DeadLetterEntity
import dev.fitnessapp.data.device.DeviceIdentity
import dev.fitnessapp.data.ids.UuidV7Generator
import dev.fitnessapp.data.outbox.OutboxWriter
import dev.fitnessapp.data.repo.WriteContext
import dev.fitnessapp.data.telemetry.EventRegistry
import dev.fitnessapp.data.telemetry.EventDraft
import dev.fitnessapp.data.telemetry.TelemetryWriter
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/**
 * ANDROID.md 9 / DATA_MODEL 11 against a fake PostgREST that applies the server's LWW drop rule (7.1):
 * push order, stale-write detection, bisection, foreign-key deferral, the outbox generation guard, pull merge.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncEngineTest {
    private lateinit var db: FitnessDatabase
    private lateinit var remote: FakeRemote
    private lateinit var engine: SyncEngine
    private lateinit var ctx: WriteContext
    private lateinit var outbox: OutboxWriter
    private lateinit var telemetry: TelemetryWriter
    private var now = 1_791_482_280_000L
    private val uid = "11111111-1111-4111-8111-111111111111"

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        db = Room.inMemoryDatabaseBuilder(app, FitnessDatabase::class.java).allowMainThreadQueries().build()
        val device = DeviceIdentity(app)
        ctx = WriteContext(device, "0.1.0-test", Clock { Instant.ofEpochMilli(now) }, { ZoneId.of("Europe/Amsterdam") }, UuidV7Generator({ now }), { uid })
        outbox = OutboxWriter(db)
        remote = FakeRemote(uid)
        telemetry = TelemetryWriter(db, outbox, ctx, EventRegistry.bundled())
        engine = SyncEngine(
            db, remote, syncTables(db), outbox, telemetry,
            { device.deviceId() }, SyncConfig(pushBatchRows = 50), { now }, "0".repeat(64),
        )
    }

    @After
    fun tearDown() = db.close()

    private fun blocking(block: suspend () -> Unit): Unit = runBlocking { block() }

    private fun session(id: String, cms: Long = ctx.nextClientMs(), device: String = ctx.device.deviceId()) = WorkoutSessionEntity(
        id = id, user_id = uid, client_updated_at = cms, device_id = device, app_version = "0.1.0-test",
        template_source = "empty", local_date = "2026-10-08", timezone = "Europe/Amsterdam", iso_week = "2026-W41",
        started_at = now, engine_version = "1.0.0", params_hash = "a".repeat(64), catalog_version = "1.0.0",
    )

    private fun block(id: String, sessionId: String) = SessionBlockEntity(
        id = id, user_id = uid, client_updated_at = ctx.nextClientMs(), device_id = ctx.device.deviceId(),
        app_version = "0.1.0-test", session_id = sessionId, position = 0, block_kind = "general", origin = "user_built",
    )

    private suspend fun writeSession(s: WorkoutSessionEntity) = db.withTransaction {
        db.sessions().upsert(s)
        outbox.enqueue("workout_sessions", s.id, now)
    }

    @Test
    fun `an expired token that cannot refresh offline retries instead of stopping`() = blocking {
        writeSession(session("s9"))
        remote.signedIn = false
        remote.refreshPending = true
        engine.run("test") shouldBe RunOutcome.RETRY
        engine.state.value shouldBe SyncState.Offline
        db.outbox().pendingCount("workout_sessions", "s9") shouldBe 1
        remote.refreshPending = false
        engine.run("test") shouldBe RunOutcome.STOPPED
        engine.state.value shouldBe SyncState.NeedsSignIn
    }

    @Test
    fun `a cold-start run waits for the stored session instead of asking to sign in`() = blocking {
        writeSession(session("s8"))
        remote.signedIn = false
        remote.sessionLoading = true
        engine.run("test") shouldBe RunOutcome.SUCCESS
        engine.state.value::class shouldBe SyncState.Synced::class
        db.outbox().pendingCount("workout_sessions", "s8") shouldBe 0
    }

    @Test
    fun `what the app does along with the periodic run is done then only, and cannot spoil it`() = blocking {
        var looks = 0
        val factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker =
                SyncWorker(appContext, workerParameters, engine) {
                    looks++
                    error("no answer")
                }
        }
        suspend fun run(trigger: String) =
            TestListenableWorkerBuilder<SyncWorker>(ApplicationProvider.getApplicationContext(), workDataOf(SyncWorker.KEY_TRIGGER to trigger)).setWorkerFactory(factory).build().doWork()
        run("app_start") shouldBe ListenableWorker.Result.success()
        looks shouldBe 0
        run(SyncWorker.PERIODIC) shouldBe ListenableWorker.Result.success()
        looks shouldBe 1
    }

    @Test
    fun `a write to an earlier table during the run is pushed in the same run`() = blocking {
        writeSession(session("s1"))
        db.withTransaction {
            val b = block("b1", "s1")
            db.blocks().upsert(b)
            outbox.enqueue("session_blocks", b.id, now)
        }
        // While session_blocks is pushed, a new session is written; workout_sessions was already drained this pass
        // and the write's own request() would be dropped by KEEP.
        lateinit var hook: () -> Unit
        hook = { if (remote.pushLog.last() == "session_blocks") runBlocking { writeSession(session("s2")) } else remote.duringUpsert = hook }
        remote.duringUpsert = hook
        engine.run("test") shouldBe RunOutcome.SUCCESS
        remote.rows("workout_sessions").keys shouldBe sortedSetOf("s1", "s2")
        db.outbox().pendingCount("workout_sessions", "s2") shouldBe 0
    }

    @Test
    fun `pushes children after parents and clears the outbox`() = blocking {
        db.withTransaction {
            val b = block("b1", "s1")
            db.blocks().upsert(b)
            outbox.enqueue("session_blocks", b.id, now) // enqueued first ...
        }
        writeSession(session("s1")) // ... but its parent table is pushed first
        engine.run("test") shouldBe RunOutcome.SUCCESS
        remote.pushLog.take(2) shouldBe listOf("workout_sessions", "session_blocks")
        db.outbox().depth() shouldBe 1 // the sync_run event rides with the next run
        remote.rows("workout_sessions").getValue("s1")["params_hash"]!!.jsonPrimitive.content shouldBe "a".repeat(64)
        db.sessions().get("s1")!!.server_updated_at shouldBe remote.rows("workout_sessions").getValue("s1")["server_updated_at"]!!.jsonPrimitive.content
    }

    @Test
    fun `a stale local version is replaced by the newer server row`() = blocking {
        val local = session("s2", cms = now - 10_000)
        writeSession(local)
        remote.seed("workout_sessions", SyncJson.encodeToJsonElement(WorkoutSessionEntity.serializer(), local.copy(client_updated_at = now, device_id = "ffffffff-ffff-ffff-ffff-ffffffffffff", notes = "edited on server")) as JsonObject)
        engine.run("test")
        db.sessions().get("s2")!!.notes shouldBe "edited on server"
        db.outbox().pendingCount("workout_sessions", "s2") shouldBe 0
        db.events().allIds().size shouldBe 2 // sync_conflict + sync_run
    }

    @Test
    fun `a bad row is isolated by bisection and dead-lettered`() = blocking {
        for (i in 1..3) writeSession(session("s$i"))
        remote.failRow["s2"] = SyncFailure(400, "23514")
        engine.run("test") shouldBe RunOutcome.SUCCESS
        remote.rows("workout_sessions").keys shouldBe setOf("s1", "s3")
        db.deadLetters().all().map { it.row_id } shouldBe listOf("s2")
        db.outbox().pendingCount("workout_sessions", "s2") shouldBe 0
    }

    @Test
    fun `a dead letter whose row a migration repaired on the server is removed after the pull`() = blocking {
        writeSession(session("s1"))
        remote.failRow["s1"] = SyncFailure(400, "23514")
        engine.run("test")
        db.deadLetters().all().map { it.row_id } shouldBe listOf("s1")
        // D120: a data migration writes the fixed row as the migration device; the next pull brings it to the phone
        // and the dead letter is cleared, because the server now holds the phone's version.
        remote.failRow.clear()
        val fixed = db.sessions().get("s1")!!.copy(client_updated_at = now + 60_000, device_id = "ffffffff-ffff-ffff-ffff-ffffffffffff", notes = "repaired")
        remote.seed("workout_sessions", SyncJson.encodeToJsonElement(WorkoutSessionEntity.serializer(), fixed) as JsonObject)
        engine.run("test") shouldBe RunOutcome.SUCCESS
        db.sessions().get("s1")!!.notes shouldBe "repaired"
        db.deadLetters().all() shouldBe emptyList()
        db.events().exportAll().filter { it.event_type == "sync_dead_letter_resolved" }.map { it.payload }.single().let {
            it.contains("\"table\":\"workout_sessions\"") shouldBe true
            it.contains("\"row_id\":\"s1\"") shouldBe true
        }
    }

    @Test
    fun `a dead letter stays while the server has an older version or no row`() = blocking {
        writeSession(session("s1"))
        engine.run("test")
        // s1 is on the server; a later local edit of it is rejected. The server never had s3.
        db.withTransaction {
            db.sessions().upsert(db.sessions().get("s1")!!.copy(notes = "bad edit", client_updated_at = ctx.nextClientMs()))
            outbox.enqueue("workout_sessions", "s1", now)
            writeSession(session("s3"))
        }
        remote.failRow["s1"] = SyncFailure(400, "23514")
        remote.failRow["s3"] = SyncFailure(400, "23514")
        engine.run("test")
        repeat(2) { engine.run("test") }
        db.deadLetters().all().map { it.row_id }.sorted() shouldBe listOf("s1", "s3")
        db.events().exportAll().count { it.event_type == "sync_dead_letter_resolved" } shouldBe 0
    }

    /** A dead letter as the push writes it, for a row that is already in the local database. */
    private suspend fun deadLetter(table: String, rowId: String, dueAt: Long = 0) = db.deadLetters().insert(
        DeadLetterEntity(
            table_name = table, row_id = rowId, http_status = 409, error_code = "23503", message = null, payload_json = null,
            first_failed_at_ms = now - 86_400_000L, attempts = 5, next_retry_at_ms = dueAt,
        ),
    )

    private suspend fun events(type: String) = db.events().exportAll().filter { it.event_type == type }

    @Test
    fun `a failed upload goes in on its daily retry once the server takes it`() = blocking {
        writeSession(session("s1"))
        remote.failRow["s1"] = SyncFailure(400, "23514")
        engine.run("test")
        db.deadLetters().all().single().next_retry_at_ms shouldBe now + 24 * 3_600_000L
        // D160: the server is fixed (not the row), so D120 cannot clear it; nothing is sent before the retry is due.
        remote.failRow.clear()
        engine.run("test")
        db.deadLetters().all().map { it.row_id } shouldBe listOf("s1")
        remote.rows("workout_sessions").keys.shouldBeEmpty()
        now += 24 * 3_600_000L
        engine.run("test") shouldBe RunOutcome.SUCCESS
        remote.rows("workout_sessions").keys shouldBe setOf("s1")
        db.deadLetters().all().shouldBeEmpty()
        events("sync_dead_letter_resolved").single().payload.contains("\"row_id\":\"s1\"") shouldBe true
    }

    @Test
    fun `a retry that fails again keeps the dead letter, with its new error and no new event`() = blocking {
        writeSession(session("s1"))
        remote.failRow["s1"] = SyncFailure(400, "23514")
        engine.run("test")
        val first = db.deadLetters().all().single()
        remote.failRow["s1"] = SyncFailure(400, "23502")
        now += 24 * 3_600_000L
        engine.run("test") shouldBe RunOutcome.SUCCESS
        db.deadLetters().all().single().let {
            it.id shouldBe first.id
            it.error_code shouldBe "23502"
            it.attempts shouldBe first.attempts + 1
            it.first_failed_at_ms shouldBe first.first_failed_at_ms
            it.next_retry_at_ms shouldBe now + 24 * 3_600_000L
        }
        events("sync_dead_letter").size shouldBe 1
        events("sync_dead_letter_resolved").shouldBeEmpty()
        // "Retry failed uploads" makes it due at once.
        remote.failRow.clear()
        db.deadLetters().makeAllDue()
        engine.run("test")
        db.deadLetters().all().shouldBeEmpty()
        remote.rows("workout_sessions").keys shouldBe setOf("s1")
    }

    @Test
    fun `a row with several dead letters is sent once and loses them all`() = blocking {
        // Two overlapping runs of an older version each filed the same rejection (0.0.255, 17-18 December).
        for (id in listOf("s1", "s2")) {
            db.sessions().upsert(session(id))
            repeat(2) { deadLetter("workout_sessions", id) }
        }
        remote.failRow["s2"] = SyncFailure(400, "23514")
        engine.run("test") shouldBe RunOutcome.SUCCESS
        remote.rows("workout_sessions").keys shouldBe setOf("s1")
        db.deadLetters().all().map { it.row_id } shouldBe listOf("s2")
        events("sync_dead_letter_resolved").size shouldBe 1
    }

    @Test
    fun `a row the server answers with a 500 of its own does not hold up the others`() = blocking {
        // A trigger or a limit that refuses one row: PostgREST sends 500, which is not an unreachable server.
        for (id in listOf("s1", "s2", "s3")) {
            db.sessions().upsert(session(id))
            deadLetter("workout_sessions", id)
        }
        writeSession(session("s4"))
        writeSession(session("s5"))
        remote.failRow["s2"] = SyncFailure(500, "P0002")
        remote.failRow["s4"] = SyncFailure(500, "54000")
        engine.run("test") shouldBe RunOutcome.SUCCESS
        remote.rows("workout_sessions").keys shouldBe setOf("s1", "s3", "s5")
        db.deadLetters().all().map { it.row_id }.toSet() shouldBe setOf("s2", "s4")
    }

    @Test
    fun `a row that is rejected again keeps one dead letter and its first failure time`() = blocking {
        writeSession(session("s1"))
        remote.failRow["s1"] = SyncFailure(400, "23514")
        engine.run("test")
        val first = db.deadLetters().all().single()
        now += 60_000
        db.withTransaction { outbox.enqueue("workout_sessions", "s1", now) } // an edit, or "Re-push all data"
        engine.run("test")
        db.deadLetters().all().single().first_failed_at_ms shouldBe first.first_failed_at_ms
    }

    @Test
    fun `runs do not overlap`() = blocking {
        writeSession(session("s1"))
        remote.failRow["s1"] = SyncFailure(400, "23514")
        var running = 0
        var most = 0
        remote.inFlight = {
            most = maxOf(most, ++running)
            delay(50)
            running--
        }
        // The one-time and the periodic work are separate WorkManager jobs and can start together.
        coroutineScope { listOf("write", "periodic").map { async { engine.run(it) } }.awaitAll() } shouldBe
            listOf(RunOutcome.SUCCESS, RunOutcome.SUCCESS)
        most shouldBe 1
        db.deadLetters().all().map { it.row_id } shouldBe listOf("s1")
        events("sync_dead_letter").size shouldBe 1
    }

    @Test
    fun `the retry sends parents before children`() = blocking {
        // The block's dead letter is older than its session's, as after a move that re-uploaded both.
        db.sessions().upsert(session("s1"))
        db.blocks().upsert(block("b1", "s1"))
        remote.parent["b1"] = "workout_sessions" to "s1"
        deadLetter("session_blocks", "b1")
        deadLetter("workout_sessions", "s1")
        engine.run("test") shouldBe RunOutcome.SUCCESS
        remote.pushLog.take(2) shouldBe listOf("workout_sessions", "session_blocks")
        remote.rows("session_blocks").keys shouldBe setOf("b1")
        db.deadLetters().all().shouldBeEmpty()
        events("sync_dead_letter_resolved").size shouldBe 2
    }

    @Test
    fun `a second pass uploads a row whose parent in the same table went in on the first`() = blocking {
        db.sessions().upsert(session("s1"))
        remote.seed("workout_sessions", SyncJson.encodeToJsonElement(WorkoutSessionEntity.serializer(), session("s1")) as JsonObject)
        for (id in listOf("b2", "b1", "b3")) {
            db.blocks().upsert(block(id, "s1"))
            deadLetter("session_blocks", id)
        }
        // b2 refers to b1 (like a substitute exercise); bisection sends b2 alone before b1 is on the server.
        remote.parent["b2"] = "session_blocks" to "b1"
        remote.failRow["b3"] = SyncFailure(400, "23514")
        engine.run("test") shouldBe RunOutcome.SUCCESS
        remote.rows("session_blocks").keys shouldBe setOf("b1", "b2")
        db.deadLetters().all().map { it.row_id to it.error_code } shouldBe listOf("b3" to "23514")
    }

    @Test
    fun `the retry drops a dead letter without a local row and postpones another account's row`() = blocking {
        val other = "22222222-2222-4222-8222-222222222222"
        db.sessions().upsert(session("s2").copy(user_id = other))
        deadLetter("workout_sessions", "gone")
        deadLetter("workout_sessions", "s2")
        engine.run("test") shouldBe RunOutcome.SUCCESS
        db.deadLetters().all().map { it.row_id to it.next_retry_at_ms } shouldBe listOf("s2" to now + 24 * 3_600_000L)
        remote.rows("workout_sessions").keys.shouldBeEmpty()
    }

    @Test
    fun `an offline retry keeps the dead letters due for the next run`() = blocking {
        db.sessions().upsert(session("s1"))
        deadLetter("workout_sessions", "s1")
        remote.failRow["s1"] = SyncFailure(null, null, network = true) // the pull works, the upload does not
        engine.run("test") shouldBe RunOutcome.RETRY
        db.deadLetters().all().single().next_retry_at_ms shouldBe 0L
        remote.failRow.clear()
        engine.run("test") shouldBe RunOutcome.SUCCESS
        db.deadLetters().all().shouldBeEmpty()
    }

    @Test
    fun `a read-only server stops the retry and keeps the dead letters due`() = blocking {
        db.sessions().upsert(session("s1"))
        deadLetter("workout_sessions", "s1")
        remote.failRow["s1"] = SyncFailure(400, "25006")
        engine.run("test") shouldBe RunOutcome.STOPPED
        engine.state.value shouldBe SyncState.ServerReadOnly
        db.deadLetters().all().single().let {
            it.next_retry_at_ms shouldBe 0L
            it.error_code shouldBe "23503"
        }
    }

    @Test
    fun `foreign-key errors are deferred, not dead-lettered`() = blocking {
        writeSession(session("s1"))
        remote.failRow["s1"] = SyncFailure(409, "23503")
        engine.run("test")
        db.deadLetters().all() shouldBe emptyList()
        val entry = db.outbox().batch("workout_sessions", Long.MAX_VALUE, 10).single()
        entry.attempts shouldBe 1
        (entry.next_attempt_at_ms > now) shouldBe true
    }

    @Test
    fun `an edit during the push is pushed too (generation guard)`() = blocking {
        writeSession(session("s1"))
        remote.duringUpsert = {
            runBlocking {
                db.withTransaction {
                    db.sessions().upsert(db.sessions().get("s1")!!.copy(notes = "edited mid-push", client_updated_at = ctx.nextClientMs()))
                    outbox.enqueue("workout_sessions", "s1", now)
                }
            }
        }
        engine.run("test")
        // Without the (seq, gen) guard the entry would be deleted after the first upsert and the edit lost.
        remote.rows("workout_sessions").getValue("s1")["notes"]!!.jsonPrimitive.content shouldBe "edited mid-push"
        db.outbox().pendingCount("workout_sessions", "s1") shouldBe 0
    }

    @Test
    fun `transient failures keep the outbox and ask for a retry`() = blocking {
        writeSession(session("s1"))
        remote.failTable["workout_sessions"] = SyncFailure(null, null, network = true)
        engine.run("test") shouldBe RunOutcome.RETRY
        db.outbox().pendingCount("workout_sessions", "s1") shouldBe 1
        engine.state.value shouldBe SyncState.Offline
    }

    @Test
    fun `a push sent without the token refreshes and retries instead of dead-lettering`() = blocking {
        writeSession(session("s1"))
        remote.failTable["workout_sessions"] = SyncFailure(401, "42501")
        engine.run("test") shouldBe RunOutcome.RETRY
        engine.state.value shouldBe SyncState.Offline
        remote.refreshes shouldBe 1
        db.outbox().pendingCount("workout_sessions", "s1") shouldBe 1
        db.deadLetters().all() shouldBe emptyList()
        db.events().exportAll().count { it.event_type == "sync_error" } shouldBe 1
        remote.failTable.clear()
        engine.run("test") shouldBe RunOutcome.SUCCESS
        remote.rows("workout_sessions").keys shouldBe sortedSetOf("s1")
    }

    @Test
    fun `a 401 whose refresh fails asks to sign in and keeps the outbox`() = blocking {
        writeSession(session("s1"))
        remote.failTable["workout_sessions"] = SyncFailure(401, "PGRST303")
        remote.refreshOk = false
        engine.run("test") shouldBe RunOutcome.STOPPED
        engine.state.value shouldBe SyncState.NeedsSignIn
        db.outbox().pendingCount("workout_sessions", "s1") shouldBe 1
    }

    @Test
    fun `an access error on one pulled table is logged and the other tables are still pulled`() = blocking {
        val other = "22222222-2222-4222-8222-222222222222"
        remote.seed("workout_sessions", SyncJson.encodeToJsonElement(WorkoutSessionEntity.serializer(), session("s7", device = other)) as JsonObject)
        remote.failTable["gyms"] = SyncFailure(403, "42501")
        engine.run("test") shouldBe RunOutcome.SUCCESS
        db.sessions().get("s7") shouldNotBe null
        db.events().exportAll().filter { it.event_type == "sync_error" }.map { it.payload }.single().let {
            it.contains("\"table\":\"gyms\"") shouldBe true
            it.contains("\"error_class\":\"access\"") shouldBe true
        }
    }

    @Test
    fun `an account that is not allowlisted yet keeps its outbox instead of dead-lettering`() = blocking {
        writeSession(session("s1"))
        telemetry.write(EventDraft(type = "app_opened", payload = mapOf("cold_start" to JsonPrimitive(true))))
        remote.failTable["workout_sessions"] = SyncFailure(403, "42501")
        remote.failTable["session_events"] = SyncFailure(403, "42501")
        remote.allowed = false
        repeat(3) { engine.run("test") shouldBe RunOutcome.STOPPED }
        engine.state.value shouldBe SyncState.NotAllowed
        db.deadLetters().all() shouldBe emptyList()
        db.outbox().pendingCount("workout_sessions", "s1") shouldBe 1
        // Once the owner adds the account, everything uploads.
        remote.failTable.clear()
        remote.allowed = true
        engine.run("test") shouldBe RunOutcome.SUCCESS
        remote.rows("workout_sessions").keys shouldBe setOf("s1")
        remote.rows("session_events").values.any { it["event_type"]?.jsonPrimitive?.content == "app_opened" } shouldBe true
    }

    @Test
    fun `a failing access check retries later and dead-letters nothing`() = blocking {
        writeSession(session("s1"))
        remote.failTable["workout_sessions"] = SyncFailure(403, "42501")
        remote.probeFails = true
        engine.run("test") shouldBe RunOutcome.RETRY
        db.deadLetters().all() shouldBe emptyList()
        db.outbox().pendingCount("workout_sessions", "s1") shouldBe 1
    }

    @Test
    fun `an RLS error of an allowed account dead-letters, and a failed telemetry row adds no event`() = blocking {
        telemetry.write(EventDraft(type = "app_opened", payload = mapOf("cold_start" to JsonPrimitive(true))))
        remote.failTable["session_events"] = SyncFailure(403, "42501")
        engine.run("test")
        db.deadLetters().all().map { it.table_name } shouldBe listOf("session_events")
        // Later runs dead-letter at most the run's own sync event: no cascade of sync_dead_letter events.
        repeat(3) {
            val before = db.deadLetters().all().size
            engine.run("test")
            (db.deadLetters().all().size - before <= 1) shouldBe true
        }
        db.events().exportAll().count { it.event_type == "sync_dead_letter" } shouldBe 0
    }

    @Test
    fun `pull inserts rows of other devices and keeps newer local rows`() = blocking {
        val other = "22222222-2222-4222-8222-222222222222"
        val g = GymEntity(id = "g1", user_id = uid, client_updated_at = now, device_id = other, app_version = "x", name = "Basic-Fit")
        remote.seed("gyms", SyncJson.encodeToJsonElement(GymEntity.serializer(), g) as JsonObject)
        val mine = session("s9", cms = now + 5_000)
        db.sessions().upsert(mine) // newer local row, not queued
        remote.seed("workout_sessions", SyncJson.encodeToJsonElement(WorkoutSessionEntity.serializer(), mine.copy(client_updated_at = now, device_id = other, notes = "old")) as JsonObject)
        engine.run("test")
        db.gyms().all().map { it.name } shouldBe listOf("Basic-Fit")
        db.sessions().get("s9")!!.notes shouldBe null
        db.cursors().get("gyms")!!.server_updated_at shouldBe remote.rows("gyms").getValue("g1")["server_updated_at"]!!.jsonPrimitive.content
        // the newer local row was re-enqueued, so the next run pushes it over the older server row
        engine.run("test")
        remote.rows("workout_sessions").getValue("s9")["notes"].toString() shouldBe "null"
    }

    @Test
    fun `after the sign-out erase rotates the device id, rows this phone wrote come back`() = blocking {
        val old = ctx.device.deviceId()
        val mine = session("s5", device = old) // stamped by this phone's clock
        remote.seed("workout_sessions", SyncJson.encodeToJsonElement(WorkoutSessionEntity.serializer(), mine) as JsonObject)
        // The pull skips rows that carry the phone's own device id (it wrote them, so it has them).
        engine.run("test")
        db.sessions().get("s5") shouldBe null

        // D155: the erase empties the database and gives the phone a new device id; the engine reads it per run.
        db.clearAllTables()
        ctx.device.rotate()
        engine.run("test")
        db.sessions().get("s5")!!.device_id shouldBe old
        // The clock's high-water mark stayed: a new edit wins the LWW tuple over the row the old id wrote.
        (ctx.nextClientMs() > mine.client_updated_at) shouldBe true
    }

    @Test
    fun `a late row with the id of a finished move is moved before the push, not dead-lettered`() = blocking {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        app.getSharedPreferences("account", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        val account = AccountStore(app, "https://legacy.supabase.co")
        val local = account.startLocal()
        account.beginAdoption(uid, "n@b.c", "https://current.supabase.co")
        account.completeAdoption() // the move finished; the store keeps the old id for the sweep
        val adoption = AccountAdoption(db) { now }
        val sweeping = SyncEngine(
            db, remote, syncTables(db), outbox, telemetry, { ctx.device.deviceId() }, SyncConfig(pushBatchRows = 50), { now }, "0".repeat(64),
            beforePush = { adoption.sweep(account) },
        )
        // A writer that read the old id before the move completed commits afterwards.
        writeSession(session("s7").copy(user_id = local))

        sweeping.run("test") shouldBe RunOutcome.SUCCESS
        db.deadLetters().all().shouldBeEmpty()
        db.sessions().get("s7")!!.user_id shouldBe uid
        remote.rows("workout_sessions").getValue("s7")["user_id"]!!.jsonPrimitive.content shouldBe uid

        // Without the sweep the same row is refused as another account's.
        writeSession(session("s8").copy(user_id = local))
        engine.run("test")
        db.deadLetters().all().map { it.row_id } shouldBe listOf("s8")
    }

    /** In-memory PostgREST with the LWW trigger and injectable failures. */
    private class FakeRemote(private val uid: String) : SyncRemote {
        var signedIn = true
        var refreshPending = false
        /** Simulates the auth plugin still reading its session from storage when the run starts. */
        var sessionLoading = false

        override suspend fun awaitAuthLoaded() {
            if (sessionLoading) {
                sessionLoading = false
                signedIn = true
            }
        }

        override fun authRefreshPending() = refreshPending

        /** The allowlist answer of the access check; [probeFails] makes the probe itself fail. */
        var allowed = true
        var probeFails = false

        override suspend fun accountAllowed(): Boolean {
            if (probeFails) throw SyncRemoteException(SyncFailure(null, null, network = true))
            return allowed
        }

        /** Whether a refresh after a 401 succeeds; [refreshes] counts the attempts. */
        var refreshOk = true
        var refreshes = 0

        override suspend fun refreshSession(): Boolean {
            refreshes++
            return refreshOk
        }

        private val tables = sortedMapOf<String, java.util.TreeMap<String, JsonObject>>()
        private var tick = 0
        val pushLog = mutableListOf<String>()
        val failRow = mutableMapOf<String, SyncFailure>()
        val failTable = mutableMapOf<String, SyncFailure>()
        /** Row id -> (table, id) it refers to: `23503` unless that row is on the server or in the same statement. */
        val parent = mutableMapOf<String, Pair<String, String>>()
        var duringUpsert: (() -> Unit)? = null

        fun rows(t: String) = tables.getOrPut(t) { java.util.TreeMap() }

        private fun stamp(): String {
            tick++
            return "2026-10-08T18:00:%02d.%06d+00:00".format(java.util.Locale.ROOT, tick / 1000, tick % 1_000_000)
        }

        fun seed(t: String, obj: JsonObject) {
            rows(t)[obj["id"]!!.jsonPrimitive.content] = JsonObject(obj + ("server_updated_at" to JsonPrimitive(stamp())))
        }

        override fun userId() = uid.takeIf { signedIn }

        private fun check(t: String, rows: List<JsonObject>) {
            failTable[t]?.let { throw SyncRemoteException(it) }
            rows.firstNotNullOfOrNull { failRow[it["id"]!!.jsonPrimitive.content] }?.let { throw SyncRemoteException(it) }
            val sent = rows.map { it["id"]!!.jsonPrimitive.content }.toSet()
            for (id in sent) {
                val (pt, pid) = parent[id] ?: continue
                if (pid !in rows(pt) && !(pt == t && pid in sent)) throw SyncRemoteException(SyncFailure(409, "23503"))
            }
        }

        private fun tuple(o: JsonObject) = LwwTuple(
            dev.fitnessapp.data.db.EpochMsIso.parse(o["client_updated_at"]!!.jsonPrimitive.content),
            o["device_id"]!!.jsonPrimitive.content,
        )

        /** Runs while an upsert is in flight, before the server answers. */
        var inFlight: suspend () -> Unit = {}

        override suspend fun upsertMerge(table: String, rows: List<JsonObject>): List<JsonObject> {
            inFlight()
            // Postgres: "ON CONFLICT DO UPDATE command cannot affect row a second time", which PostgREST answers with 500.
            if (rows.distinctBy { it["id"] }.size < rows.size) throw SyncRemoteException(SyncFailure(500, "21000"))
            check(table, rows)
            pushLog += table
            val hook = duringUpsert
            duringUpsert = null // one-shot; a hook may re-arm itself
            hook?.invoke()
            val out = mutableListOf<JsonObject>()
            for (r in rows) {
                val id = r["id"]!!.jsonPrimitive.content
                val old = rows(table)[id]
                if (old != null && tuple(r) <= tuple(old)) continue // the trigger drops it
                val stored = JsonObject(r + ("server_updated_at" to JsonPrimitive(stamp())))
                rows(table)[id] = stored
                out += stored
            }
            return out
        }

        override suspend fun insertIgnore(table: String, rows: List<JsonObject>) {
            check(table, rows)
            pushLog += table
            for (r in rows) rows(table).putIfAbsent(r["id"]!!.jsonPrimitive.content, JsonObject(r + ("server_updated_at" to JsonPrimitive(stamp()))))
        }

        override suspend fun selectByIds(table: String, ids: List<String>) = ids.mapNotNull { rows(table)[it] }

        override suspend fun pullPage(table: String, userId: String, excludeDeviceId: String, since: String?, afterTs: String?, afterId: String?, limit: Int): List<JsonObject> {
            failTable[table]?.let { throw SyncRemoteException(it) }
            return rows(table).values
                .filter { it["device_id"]!!.jsonPrimitive.content != excludeDeviceId }
                .filter { o ->
                    val ts = o["server_updated_at"]!!.jsonPrimitive.content
                    val id = o["id"]!!.jsonPrimitive.content
                    when {
                        afterTs != null -> SyncEngine.compareTs(ts, afterTs) > 0 || (ts == afterTs && id > afterId!!)
                        since != null -> SyncEngine.compareTs(ts, since) >= 0
                        else -> true
                    }
                }
                .sortedWith(compareBy<JsonObject>({ it["server_updated_at"]!!.jsonPrimitive.contentOrNull }, { it["id"]!!.jsonPrimitive.content }))
                .take(limit)
        }
    }
}
