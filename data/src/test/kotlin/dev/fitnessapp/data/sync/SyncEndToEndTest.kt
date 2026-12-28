package dev.fitnessapp.data.sync

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import dev.fitnessapp.algo.core.clock.Clock
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.db.entity.GymEntity
import dev.fitnessapp.data.db.entity.GymEquipmentEntity
import dev.fitnessapp.data.db.entity.MetricObservationEntity
import dev.fitnessapp.data.db.entity.MuscleGoalEntity
import dev.fitnessapp.data.db.entity.ProfileEntity
import dev.fitnessapp.data.db.entity.SessionBlockEntity
import dev.fitnessapp.data.db.entity.SessionExerciseEntity
import dev.fitnessapp.data.db.entity.SetLogEntity
import dev.fitnessapp.data.db.entity.SyncedRow
import dev.fitnessapp.data.db.entity.WellnessLogEntity
import dev.fitnessapp.data.db.entity.WorkoutSessionEntity
import dev.fitnessapp.data.db.local.DeadLetterEntity
import dev.fitnessapp.data.device.DeviceIdentity
import dev.fitnessapp.data.ids.UuidV7Generator
import dev.fitnessapp.data.outbox.OutboxWriter
import dev.fitnessapp.data.remote.SupabaseFactory
import dev.fitnessapp.data.repo.WriteContext
import dev.fitnessapp.data.repo.withinServerLimits
import dev.fitnessapp.data.telemetry.EventDraft
import dev.fitnessapp.data.telemetry.EventRegistry
import dev.fitnessapp.data.telemetry.TelemetryWriter
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * ANDROID.md 21.6: the real [SyncEngine], [PostgrestSyncRemote] and Supabase client against the local stack, where
 * Postgres, the triggers and PostgREST answer instead of the fake server of [SyncEngineTest]. Synthetic data only: every
 * test signs in as a new account. Run it with `supabase/tests/run_sync_e2e.sh`; every other test run skips it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncEndToEndTest {
    private val uid = UUID.randomUUID().toString()
    private val email = "$uid@fixture.invalid"
    private val password = UUID.randomUUID().toString()
    private val phones = mutableListOf<Phone>()

    @Before
    fun setUp() {
        assumeTrue("needs the local Supabase stack: run supabase/tests/run_sync_e2e.sh", LocalSupabaseStack.publishableKey.isNotEmpty())
        LocalSupabaseStack.reconnect()
        LocalSupabaseStack.createUser(uid, email, password)
    }

    @After
    fun tearDown() {
        if (LocalSupabaseStack.publishableKey.isEmpty()) return
        LocalSupabaseStack.reconnect()
        blocking { phones.forEach { it.close() } }
    }

    private fun blocking(block: suspend () -> Unit): Unit = runBlocking { block() }

    // ---------------------------------------------------------------------------------------------- cases

    @Test
    fun `the server has every column the phone stores for a synced table`() = blocking {
        val a = phone("a")
        val server = LocalSupabaseStack.sql("select table_name || '.' || column_name from information_schema.columns where table_schema = 'fitness';").toSet()
        val phone = a.tables.flatMap { t -> a.columns(t.name).map { "${t.name}.$it" } }
        phone.filter { it !in server }.shouldBeEmpty()
    }

    @Test
    fun `a workout uploads in full, reaches a second phone and comes back edited`() = blocking {
        val a = phone("a")
        val w = a.logWorkout()
        a.run() shouldBe RunOutcome.SUCCESS
        a.engine.state.value.shouldBeInstanceOf<SyncState.Synced>()
        a.errorsOfLastRun().shouldBeEmpty()
        a.db.deadLetters().all().shouldBeEmpty()
        a.pendingTables() shouldBe listOf("session_events") // the sync_run event rides with the next run
        a.shouldBeOnServer()

        val b = phone("b")
        b.run() shouldBe RunOutcome.SUCCESS
        b.errorsOfLastRun().shouldBeEmpty()
        for (t in a.tables.filter { it.pull }) withClue(t.name) { b.wireRows(t.name) shouldBe a.wireRows(t.name) }

        // The second phone corrects a set; the first one gets the correction.
        val set = w.sets.first()
        val corrected = b.set(set.id).copy(reps = 11, client_updated_at = b.ctx.nextClientMs(), device_id = b.device.deviceId())
        b.save("set_logs", corrected)
        b.run() shouldBe RunOutcome.SUCCESS
        a.run() shouldBe RunOutcome.SUCCESS
        a.set(set.id).reps shouldBe 11

        // An older edit never replaces it: the server's trigger drops the row and the phone takes the server's version.
        a.save("set_logs", set.copy(reps = 7, client_updated_at = corrected.client_updated_at - 1))
        a.run() shouldBe RunOutcome.SUCCESS
        a.set(set.id).reps shouldBe 11
        LocalSupabaseStack.sql("select reps from fitness.set_logs where id = '${set.id}';") shouldBe listOf("11")
        a.events("sync_conflict").size shouldBe 1
        a.db.deadLetters().all().shouldBeEmpty()
    }

    @Test
    fun `dead letters upload once their parent exists, also when a row has several`() = blocking {
        val a = phone("a")
        val w = a.logWorkout(queued = false)
        val children = listOf("session_blocks" to w.block.id) + w.exercises.map { "session_exercises" to it.id } + w.sets.map { "set_logs" to it.id }
        for ((table, id) in children) a.deadLetter(table, id)
        repeat(2) { a.deadLetter("session_blocks", w.block.id) }
        repeat(3) { a.deadLetter("set_logs", w.sets.last().id) }

        // Without the session the server refuses every one of them, and each row keeps a single dead letter.
        a.run() shouldBe RunOutcome.SUCCESS
        a.db.deadLetters().all().map { it.table_name to it.row_id }.toSet() shouldBe children.toSet()
        a.db.deadLetters().all().size shouldBe children.size
        a.db.deadLetters().all().map { it.http_status to it.error_code }.toSet() shouldBe setOf(409 to "23503")
        LocalSupabaseStack.ids("session_blocks", uid).shouldBeEmpty()

        // The parents arrive; the daily retry is what uploads the children.
        for ((table, row) in w.parents) a.save(table, row)
        a.run() shouldBe RunOutcome.SUCCESS
        LocalSupabaseStack.ids("workout_sessions", uid) shouldBe setOf(w.session.id)
        LocalSupabaseStack.ids("set_logs", uid).shouldBeEmpty()
        a.passOneDay()
        a.run() shouldBe RunOutcome.SUCCESS
        a.errorsOfLastRun().shouldBeEmpty()
        a.db.deadLetters().all().shouldBeEmpty()
        a.shouldBeOnServer("session_blocks", "session_exercises", "set_logs")
        a.events("sync_dead_letter_resolved").size shouldBe children.size
        a.events("sync_dead_letter").shouldBeEmpty()
    }

    @Test
    fun `three overlapping runs send every row once and file one dead letter per refused row`() = blocking {
        val a = phone("a")
        val w = a.logWorkout()
        val refused = w.sets[1].copy(reps = REPS_OVER_LIMIT, client_updated_at = a.ctx.nextClientMs())
        a.save("set_logs", refused)
        coroutineScope { listOf("write", "expedited", "periodic").map { async(Dispatchers.IO) { a.engine.run(it) } }.awaitAll() } shouldBe
            List(3) { RunOutcome.SUCCESS }
        a.db.deadLetters().all().map { it.row_id } shouldBe listOf(refused.id)
        a.events("sync_dead_letter").size shouldBe 1
        a.shouldBeOnServer(except = setOf(refused.id))
        val pushed = a.events("sync_run").map { it.getValue("pushed_by_table").jsonObject }
        for (t in a.tables.filter { it.name != "session_events" }) withClue(t.name) {
            pushed.sumOf { it[t.name]?.jsonPrimitive?.int ?: 0 } shouldBe a.ids(t.name).count { it != refused.id }
        }
    }

    @Test
    fun `an edited row that also has a dead letter uploads its edit once`() = blocking {
        val a = phone("a")
        val w = a.logWorkout()
        val bad = w.sets[1].copy(reps = REPS_OVER_LIMIT, client_updated_at = a.ctx.nextClientMs())
        a.save("set_logs", bad)
        a.run() shouldBe RunOutcome.SUCCESS
        a.db.deadLetters().all().single().let { (it.row_id to it.error_code) shouldBe (bad.id to "23514") }

        // The user corrects the set on the day its retry is due: the row is in the outbox and in the dead letters.
        a.passOneDay()
        a.save("set_logs", bad.copy(reps = 9, client_updated_at = a.ctx.nextClientMs()))
        a.run() shouldBe RunOutcome.SUCCESS
        a.errorsOfLastRun().shouldBeEmpty()
        a.db.deadLetters().all().shouldBeEmpty()
        LocalSupabaseStack.sql("select reps from fitness.set_logs where id = '${bad.id}';") shouldBe listOf("9")
        a.events("sync_run").last().getValue("pushed_by_table").jsonObject["set_logs"]?.jsonPrimitive?.int shouldBe 1
        a.events("sync_dead_letter_resolved").size shouldBe 1
    }

    @Test
    fun `a check violation and a trigger's HTTP 500 hold back only their own rows`() = blocking {
        val a = phone("a")
        val w = a.logWorkout(sets = 7)
        val check = w.sets[1].copy(reps = REPS_OVER_LIMIT, client_updated_at = a.ctx.nextClientMs())
        a.save("set_logs", check)
        val trigger = w.sets[4]
        LocalSupabaseStack.refuse(trigger.id)

        a.run() shouldBe RunOutcome.SUCCESS
        a.answers() shouldBe mapOf(check.id to (400 to "23514"), trigger.id to (500 to "P0002"))
        a.shouldBeOnServer(except = setOf(check.id, trigger.id)) // the other sets and the tables behind them

        // The daily retry gets the same two answers and still uploads the row between them.
        val extra = a.setLog(w.exercises.first(), index = 8)
        a.store("set_logs", extra)
        a.deadLetter("set_logs", extra.id)
        a.passOneDay()
        a.run() shouldBe RunOutcome.SUCCESS
        a.answers() shouldBe mapOf(check.id to (400 to "23514"), trigger.id to (500 to "P0002"))
        LocalSupabaseStack.ids("set_logs", uid) shouldContain extra.id

        // Once the server is fixed, the next daily retry uploads the row.
        LocalSupabaseStack.accept(trigger.id)
        a.passOneDay()
        a.run() shouldBe RunOutcome.SUCCESS
        a.answers().keys shouldBe setOf(check.id)
        a.shouldBeOnServer(except = setOf(check.id))
    }

    @Test
    fun `the same row twice in one request is a row error, not an unreachable server`() = blocking {
        // What every run on 0.0.257 sent. The engine no longer does; the classification must hold if it ever does again.
        val a = phone("a")
        val w = a.logWorkout()
        a.run() shouldBe RunOutcome.SUCCESS
        val row = a.wire("gyms", w.gym.copy(client_updated_at = a.ctx.nextClientMs()))
        val failure = shouldThrow<SyncRemoteException> { a.remote.upsertMerge("gyms", listOf(row, row)) }.failure
        (failure.httpStatus to failure.code) shouldBe (500 to "21000")
        ErrorClassifier.classify(failure) shouldBe SyncErrorClass.ROW_PERMANENT
    }

    @Test
    fun `a lost connection keeps every row and the next run uploads them`() = blocking {
        val a = phone("a")
        val w = a.logWorkout()
        val extra = a.setLog(w.exercises.first(), index = 8)
        a.store("set_logs", extra)
        a.deadLetter("set_logs", extra.id)
        val queued = a.db.outbox().depth()

        LocalSupabaseStack.disconnect()
        a.run() shouldBe RunOutcome.RETRY
        a.engine.state.value shouldBe SyncState.Offline
        a.db.outbox().depth() shouldBe queued + 1 // and the sync_run event of the failed run
        a.db.deadLetters().all().single().next_retry_at_ms shouldBe 0L

        LocalSupabaseStack.reconnect()
        a.run() shouldBe RunOutcome.SUCCESS
        a.errorsOfLastRun().shouldBeEmpty()
        a.db.deadLetters().all().shouldBeEmpty()
        a.shouldBeOnServer()
    }

    @Test
    fun `a connection lost during the upload continues where it stopped`() = blocking {
        val a = phone("a")
        a.logWorkout()
        // The sets reach the server's socket but no answer comes back, so the phone cannot know whether they were stored.
        a.beforeUpsert = { table -> if (table == "set_logs") LocalSupabaseStack.disconnect() }
        a.run() shouldBe RunOutcome.RETRY
        a.pendingTables().toSet() shouldBe setOf("set_logs", "wellness_logs", "metric_observations", "session_events")
        a.beforeUpsert = {}
        LocalSupabaseStack.reconnect()
        a.run() shouldBe RunOutcome.SUCCESS
        a.errorsOfLastRun().shouldBeEmpty()
        a.shouldBeOnServer()
        a.db.deadLetters().all().shouldBeEmpty()
        a.events("sync_conflict").shouldBeEmpty()
        val b = phone("b")
        b.run() shouldBe RunOutcome.SUCCESS
        b.wireRows("set_logs") shouldBe a.wireRows("set_logs")
    }

    @Test
    fun `a set at every limit of the app is accepted`() = blocking {
        val a = phone("a")
        val w = a.logWorkout()
        // Far outside the limits, as a workout left open for days or a clock set back would give it (D165).
        fun raw(index: Int) = a.setLog(w.exercises.first(), index).copy(rest_timer_planned_s = 180, rest_timer_overridden = true, rest_source = "estimated", rest_end_reason = "elapsed")
        val high = raw(4).let { it.copy(reps = 5_000, duration_s = 9_999_999, ecc_s_actual = 99_999, rest_before_s = 99_999_999, rest_adjust_s = 5_000, started_at = it.completed_at + 60_000) }
        val low = raw(5).copy(reps = -1, duration_s = -1, ecc_s_actual = -1, rest_before_s = -300, rest_adjust_s = -5_000)
        for (row in listOf(high, low)) a.save("set_logs", row.withinServerLimits())
        a.run() shouldBe RunOutcome.SUCCESS
        a.errorsOfLastRun().shouldBeEmpty()
        a.db.deadLetters().all().shouldBeEmpty()
        a.shouldBeOnServer()
        LocalSupabaseStack.sql("select reps, duration_s, ecc_s_actual, rest_before_s, rest_adjust_s from fitness.set_logs where id = '${high.id}';") shouldBe
            listOf("100|3600.0|60.0|99999.9|900")
    }

    // ---------------------------------------------------------------------------------------------- phones

    private suspend fun phone(name: String): Phone = Phone(name).also {
        phones += it
        it.client.auth.signInWith(Email) {
            email = this@SyncEndToEndTest.email
            password = this@SyncEndToEndTest.password
        }
    }

    /** One workout of synthetic rows; [parents] in push order, without the children of [session]. */
    private class Workout(
        val profile: ProfileEntity,
        val gym: GymEntity,
        val session: WorkoutSessionEntity,
        val block: SessionBlockEntity,
        val exercises: List<SessionExerciseEntity>,
        val sets: List<SetLogEntity>,
        private val equipment: GymEquipmentEntity,
    ) {
        val parents: List<Pair<String, SyncedRow>> = listOf("gyms" to gym, "gym_equipment" to equipment, "profiles" to profile, "workout_sessions" to session)
    }

    /** One install of the app, signed in as the test's account: its own database, device id and client. */
    private inner class Phone(name: String) {
        private val context = PhoneContext(ApplicationProvider.getApplicationContext(), name)
        private val offsetMs = java.util.concurrent.atomic.AtomicLong()
        val device = DeviceIdentity(context)

        // The app's file-backed database; TRUNCATE because Robolectric's SQLite does not share a WAL between connections.
        val db: FitnessDatabase = FitnessDatabase.builder(context)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE).allowMainThreadQueries().build()
        val client = SupabaseFactory.create(LocalSupabaseStack.URL, LocalSupabaseStack.publishableKey) {
            sessionManager = MemorySessionManager()
            codeVerifierCache = MemoryCodeVerifierCache()
            enableLifecycleCallbacks = false
        }
        val remote = PostgrestSyncRemote(client)
        val ctx = WriteContext(
            device, "0.0.0-e2e", Clock { Instant.ofEpochMilli(nowMs()) }, { ZoneId.of("Europe/Amsterdam") }, UuidV7Generator(::nowMs), { uid },
        )
        private val outbox = OutboxWriter(db)
        private val telemetry = TelemetryWriter(db, outbox, ctx, EventRegistry.bundled())
        val tables = syncTables(db)

        /** Runs right before an upsert is sent. */
        var beforeUpsert: (String) -> Unit = {}
        private val watched = object : SyncRemote by remote {
            override suspend fun upsertMerge(table: String, rows: List<JsonObject>): List<JsonObject> {
                beforeUpsert(table)
                return remote.upsertMerge(table, rows)
            }
        }
        val engine = SyncEngine(db, watched, tables, outbox, telemetry, device::deviceId, SyncConfig(), ::nowMs, "0".repeat(64))

        fun nowMs(): Long = System.currentTimeMillis() + offsetMs.get()

        /** Moves the phone's clock past the daily retry (D160). */
        fun passOneDay() {
            offsetMs.addAndGet(SyncConfig().deadLetterRetryH * 3_600_000L)
        }

        suspend fun run(): RunOutcome = engine.run("write")

        suspend fun close() {
            client.close()
            db.close()
        }

        fun table(name: String): SyncTable<out SyncedRow> = tables.single { it.name == name }

        /** Writes a row without queueing it. */
        suspend fun store(table: String, row: SyncedRow) = table(table).upsertAny(row)

        /** Writes a row as the app does: with its outbox entry, in one transaction. */
        suspend fun save(table: String, row: SyncedRow) = db.withTransaction {
            store(table, row)
            outbox.enqueue(table, row.id, nowMs())
        }

        /** A due dead letter of a stored row, as the push files it. */
        suspend fun deadLetter(table: String, rowId: String) = db.deadLetters().insert(
            DeadLetterEntity(
                table_name = table, row_id = rowId, http_status = 409, error_code = "23503", message = null, payload_json = null,
                first_failed_at_ms = nowMs() - 86_400_000L, attempts = 5, next_retry_at_ms = 0,
            ),
        )

        suspend fun set(id: String): SetLogEntity = db.setLogs().byIds(listOf(id)).single()

        suspend fun ids(table: String): Set<String> = table(table).dao.allIds().toSortedSet()

        /** The stored rows as they go over the wire, without `server_updated_at`. */
        suspend fun wireRows(table: String): List<JsonObject> = table(table).dao.exportAll().map { wire(table, it) }

        @Suppress("UNCHECKED_CAST")
        fun wire(table: String, row: SyncedRow): JsonObject = (table(table) as SyncTable<SyncedRow>).toPush(row)

        fun columns(table: String): List<String> = db.openHelper.readableDatabase.query("PRAGMA table_info(`$table`)").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
        }

        /** The tables with queued rows, in push order. */
        suspend fun pendingTables(): List<String> = tables.map { it.name }.filter { db.outbox().batch(it, Long.MAX_VALUE, 1).isNotEmpty() }

        /** The payloads of the stored events of [type], oldest first. */
        suspend fun events(type: String): List<JsonObject> =
            db.events().exportAll().filter { it.event_type == type }.map { Json.parseToJsonElement(it.payload).jsonObject }

        suspend fun errorsOfLastRun(): Map<String, Any> = events("sync_run").last().getValue("errors").jsonObject

        /** Row id to the status and code of its dead letter. */
        suspend fun answers(): Map<String, Pair<Int?, String?>> = db.deadLetters().all().associate { it.row_id to (it.http_status to it.error_code) }

        /** The server has exactly the phone's rows (in [names], or in every table but the still growing event stream). */
        suspend fun shouldBeOnServer(vararg names: String, except: Set<String> = emptySet()) {
            val server = LocalSupabaseStack.ids(names.toList().ifEmpty { tables.map { it.name } - "session_events" }, uid)
            for ((table, ids) in server) withClue(table) { ids shouldBe (ids(table) - except) }
        }

        // ------------------------------------------------------------------------------------------ rows

        suspend fun logWorkout(sets: Int = 3, queued: Boolean = true): Workout {
            val gym = GymEntity(
                id = ctx.ids.next(), user_id = uid, client_updated_at = ctx.nextClientMs(), device_id = device.deviceId(), app_version = ctx.appVersion,
                name = "Test gym", location_keywords = listOf("test", "gym, with a comma"), is_default = true,
            )
            val equipment = GymEquipmentEntity(
                id = ctx.ids.next(), user_id = uid, client_updated_at = ctx.nextClientMs(), device_id = device.deviceId(), app_version = ctx.appVersion,
                gym_id = gym.id, equipment_type = "barbell", label = "Test bar", scheme_type = "fixed", load_scheme = """{"type":"fixed","weight_kg":20.5}""",
            )
            val profile = ProfileEntity(
                id = uid, user_id = uid, client_updated_at = ctx.nextClientMs(), device_id = device.deviceId(), app_version = ctx.appVersion,
                bodyweight_fallback_kg = 7050, default_gym_id = gym.id,
            )
            val session = WorkoutSessionEntity(
                id = ctx.ids.next(), user_id = uid, client_updated_at = ctx.nextClientMs(), device_id = device.deviceId(), app_version = ctx.appVersion,
                status = "finished", template_source = "empty", families = listOf("pull"), local_date = "2026-01-05", timezone = "Europe/Amsterdam",
                iso_week = "2026-W02", gym_id = gym.id, started_at = STARTED_AT, finished_at = STARTED_AT + 3_600_000L, bodyweight_kg = 7050,
                bodyweight_source = "fallback", engine_version = "1.0.0", params_hash = "a".repeat(64), catalog_version = "1.0.0", completion_ratio = 10_000,
            )
            val block = SessionBlockEntity(
                id = ctx.ids.next(), user_id = uid, client_updated_at = ctx.nextClientMs(), device_id = device.deviceId(), app_version = ctx.appVersion,
                session_id = session.id, position = 0, block_kind = "general", origin = "user_built", status = "done",
            )
            val first = SessionExerciseEntity(
                id = ctx.ids.next(), user_id = uid, client_updated_at = ctx.nextClientMs(), device_id = device.deviceId(), app_version = ctx.appVersion,
                session_id = session.id, block_id = block.id, exercise_id = EXERCISE_ID, position = 10_000, origin = "user_added", status = "done",
                load_mode = "external", equipment_id = equipment.id, progression_mode = "double", rep_scheme = "range", planned_sets = sets,
                planned_rep_min = 8, planned_rep_max = 10, planned_rir = 20,
            )
            val substitute = first.copy(id = ctx.ids.next(), client_updated_at = ctx.nextClientMs(), position = 15_000, origin = "substitute", substitutes_id = first.id)
            val w = Workout(profile, gym, session, block, listOf(first, substitute), (1..sets).map { setLog(first, it) }, equipment)
            val children = listOf("session_blocks" to block) + w.exercises.map { "session_exercises" to it } + w.sets.map { "set_logs" to it }
            val rest: List<Pair<String, SyncedRow>> = listOf(
                "muscle_goals" to MuscleGoalEntity(
                    id = ctx.ids.next(), user_id = uid, client_updated_at = ctx.nextClientMs(), device_id = device.deviceId(), app_version = ctx.appVersion,
                    muscle_group_id = "lats", goal = "improve", focus = true,
                ),
                "wellness_logs" to WellnessLogEntity(
                    id = ctx.ids.next(), user_id = uid, client_updated_at = ctx.nextClientMs(), device_id = device.deviceId(), app_version = ctx.appVersion,
                    kind = "srpe", phase = "post", observed_at = STARTED_AT + 3_600_000L, local_date = "2026-01-05", session_id = session.id, srpe = 7,
                ),
                "metric_observations" to MetricObservationEntity(
                    id = ctx.ids.next(), user_id = uid, client_updated_at = ctx.nextClientMs(), device_id = device.deviceId(), app_version = ctx.appVersion,
                    metric_code = "bw", value_num = 70_500, unit = "kg", observed_at = STARTED_AT, local_date = "2026-01-05", source = "manual",
                ),
            )
            if (queued) {
                // Children first: the push order must not depend on the order of the writes.
                for ((table, row) in children + rest + w.parents) save(table, row)
                db.withTransaction { telemetry.write(EventDraft("session_minimised", sessionId = session.id, entityType = "session", entityId = session.id)) }
            } else {
                for ((table, row) in w.parents + children) store(table, row)
            }
            return w
        }

        fun setLog(exercise: SessionExerciseEntity, index: Int) = SetLogEntity(
            id = ctx.ids.next(), user_id = uid, client_updated_at = ctx.nextClientMs(), device_id = device.deviceId(), app_version = ctx.appVersion,
            session_id = exercise.session_id, session_exercise_id = exercise.id, exercise_id = exercise.exercise_id, set_index = index,
            load_mode = "external", input_value = 6250, input_unit = "kg", added_kg = 6250, effective_load_kg = 6250, reps = 8, rir_reported = 15,
            flags = listOf("jerky"), completed_at = STARTED_AT + index * 180_000L,
        )
    }

    /** Separate preferences and database files per phone. */
    private class PhoneContext(base: Context, private val name: String) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(prefs: String, mode: Int): SharedPreferences = super.getSharedPreferences("$name-$prefs", mode)
        override fun getDatabasePath(file: String): File = super.getDatabasePath("$name-$file")
    }

    private companion object {
        /** `barbell_row_pronated` of the catalog. */
        const val EXERCISE_ID = "75bb6e21-e927-5dd8-bc0a-16a6627d74b7"
        const val STARTED_AT = 1_767_600_000_000L

        /** `set_logs.reps` is at most 100 on the server (`23514`). */
        const val REPS_OVER_LIMIT = 101
    }
}
