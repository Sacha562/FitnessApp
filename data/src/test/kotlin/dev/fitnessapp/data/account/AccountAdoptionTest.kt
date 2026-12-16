package dev.fitnessapp.data.account

import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import dev.fitnessapp.algo.core.calendar.Anchor
import dev.fitnessapp.algo.core.calendar.AnchorKind
import dev.fitnessapp.algo.core.calendar.CalendarInstance
import dev.fitnessapp.algo.core.calendar.MatchMethod
import dev.fitnessapp.algo.core.clock.Clock
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.selection.catalog.Catalog
import dev.fitnessapp.algo.selection.catalog.Taxonomy
import dev.fitnessapp.algo.targets.GoalPresets
import dev.fitnessapp.algo.targets.GroupGoal
import dev.fitnessapp.data.calendar.CalendarRepository
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.db.Scaled
import dev.fitnessapp.data.db.entity.SetLogEntity
import dev.fitnessapp.data.db.entity.WorkoutSessionEntity
import dev.fitnessapp.data.db.local.DeadLetterEntity
import dev.fitnessapp.data.db.local.OutboxEntity
import dev.fitnessapp.data.db.local.SyncCursorEntity
import dev.fitnessapp.data.device.DeviceIdentity
import dev.fitnessapp.data.engine.EngineFacts
import dev.fitnessapp.data.engine.EstimationRunner
import dev.fitnessapp.data.ids.UuidV7Generator
import dev.fitnessapp.data.outbox.OutboxWriter
import dev.fitnessapp.data.repo.CatalogRepository
import dev.fitnessapp.data.repo.GoalRepository
import dev.fitnessapp.data.repo.PreferenceRepository
import dev.fitnessapp.data.repo.ProfileRepository
import dev.fitnessapp.data.repo.RepPrefValues
import dev.fitnessapp.data.repo.RepPreferenceRepository
import dev.fitnessapp.data.repo.WriteContext
import dev.fitnessapp.data.sync.SYNC_TABLE_ORDER
import dev.fitnessapp.data.sync.SyncConfig
import dev.fitnessapp.data.sync.SyncScheduler
import dev.fitnessapp.data.telemetry.EventRegistry
import dev.fitnessapp.data.telemetry.TelemetryWriter
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * D153 (DATA_MODEL 11.14): a local-only phone's rows, written through the real repositories, move into a new account
 * in one transaction: no row of the old id is left, every id that contains the user id equals what the repositories
 * compute for the new id, references follow, every pushed row is queued, a second run does nothing, and the rows of
 * a third id stay as they were.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccountAdoptionTest {
    private lateinit var db: FitnessDatabase
    private lateinit var ctx: WriteContext
    private lateinit var profiles: ProfileRepository
    private lateinit var goals: GoalRepository
    private lateinit var prefs: PreferenceRepository
    private lateinit var repPrefs: RepPreferenceRepository
    private lateinit var calendar: CalendarRepository
    private lateinit var estimation: EstimationRunner
    private lateinit var adoption: AccountAdoption

    private val old = "0a0a0a0a-0000-4000-8000-000000000001"
    private val new = "0b0b0b0b-0000-4000-8000-000000000002"
    private val third = "0c0c0c0c-0000-4000-8000-000000000003"
    private var uid: String? = old

    /** Off for a local-only phone (D152): the repositories queue nothing. */
    private var outboxOn = false

    private val zone = ZoneId.of("Europe/Amsterdam")
    private var now = Instant.parse("2026-11-20T20:00:00Z").toEpochMilli()
    private val params = ParamView.fromParamsFile(resource("params/default-params-1.0.2.json"))
    private val catalog = CatalogRepository.bundled()
    private val wpu = catalog.idOf(catalog.bySlug("chinup_weighted")!!)
    private val presets = GoalPresets.parse(resource("presets/goal-presets-1.0.0.json"))
    private val instanceKey = "4711:1795800600000"

    private fun resource(path: String): String =
        requireNotNull(javaClass.getResource("/fitness/$path")) { "missing $path" }.readText(Charsets.UTF_8)

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        db = Room.inMemoryDatabaseBuilder(app, FitnessDatabase::class.java).allowMainThreadQueries().build()
        ctx = WriteContext(DeviceIdentity(app), "0.9.0-test", Clock { Instant.ofEpochMilli(now) }, { zone }, UuidV7Generator({ now }), { uid })
        val outbox = OutboxWriter(db) { outboxOn }
        val telemetry = TelemetryWriter(db, outbox, ctx, EventRegistry.bundled())
        val scheduler = SyncScheduler({ error("sync disabled in this test") }, SyncConfig(), enabled = false)
        profiles = ProfileRepository(db, outbox, telemetry, ctx, scheduler)
        goals = GoalRepository(db, outbox, telemetry, ctx, scheduler, profiles)
        prefs = PreferenceRepository(db, outbox, telemetry, ctx, scheduler)
        repPrefs = RepPreferenceRepository(db, outbox, telemetry, ctx, scheduler)
        calendar = CalendarRepository(db, outbox, telemetry, ctx, scheduler)
        val model = Catalog(catalog.doc, Taxonomy.parse(resource("reference/muscle_groups.json"), resource("reference/muscle_regions.json")))
        estimation = EstimationRunner(db, outbox, ctx, scheduler, catalog, { model }, params, "1.0.2")
        adoption = AccountAdoption(db) { now }
    }

    @After
    fun tearDown() = db.close()

    private fun blocking(block: suspend () -> Unit): Unit = runBlocking { block() }

    private fun strings(sql: String, vararg args: Any?): List<String> {
        val out = ArrayList<String>()
        db.openHelper.readableDatabase.query(SimpleSQLiteQuery(sql, args)).use { c -> while (c.moveToNext()) out += c.getString(0) }
        return out
    }

    private fun count(sql: String, vararg args: Any?): Int =
        db.openHelper.readableDatabase.query(SimpleSQLiteQuery(sql, args)).use { c -> c.moveToFirst(); c.getInt(0) }

    private fun userTables(): List<String> = AccountAdoption.userTables(db.openHelper.readableDatabase)

    private fun rowsOf(user: String): Int = userTables().sumOf { t -> count("SELECT COUNT(*) FROM `$t` WHERE user_id = ?", user) }

    /** table -> sorted ids of [user]'s rows. */
    private fun idsOf(user: String): Map<String, List<String>> =
        userTables().associateWith { t -> strings("SELECT id FROM `$t` WHERE user_id = ? ORDER BY id", user) }.filterValues { it.isNotEmpty() }

    private suspend fun session(user: String, id: String, startIso: String) {
        val start = Instant.parse(startIso)
        val date = Week.localDate(start, zone)
        db.sessions().upsert(
            WorkoutSessionEntity(
                id = id, user_id = user, client_updated_at = start.toEpochMilli(), device_id = "d", app_version = "t",
                status = "finished", template_source = "empty",
                local_date = date.toString(), timezone = zone.id, iso_week = Week.isoWeek(date),
                started_at = start.toEpochMilli(), finished_at = start.toEpochMilli() + 3_600_000L,
                bodyweight_kg = Scaled.fromDouble(70.7, 2), engine_version = "1.7.0", params_hash = params.hash, catalog_version = catalog.version,
            ),
        )
    }

    private suspend fun set(user: String, id: String, sessionId: String, atIso: String, w: Double, reps: Int, rir: Double, index: Int) {
        db.setLogs().upsert(
            SetLogEntity(
                id = id, user_id = user, client_updated_at = Instant.parse(atIso).toEpochMilli(), device_id = "d", app_version = "t",
                session_id = sessionId, session_exercise_id = "$sessionId-se", exercise_id = wpu, set_index = index, set_kind = "working",
                load_mode = "bodyweight_plus_external", effective_load_kg = Scaled.fromDouble(w, 2), added_kg = Scaled.fromDouble(w - 70.7, 2),
                reps = reps, rir_reported = Scaled.fromDouble(rir, 1), rest_before_s = if (index == 1) null else Scaled.fromDouble(150.0, 1),
                completed_at = Instant.parse(atIso).toEpochMilli(),
            ),
        )
    }

    private fun anchor(): Pair<CalendarInstance, Anchor> {
        val begin = Instant.parse("2026-11-28T09:30:00Z")
        val end = begin.plusSeconds(3_600)
        val inst = CalendarInstance(
            instanceKey = instanceKey, seriesKey = "4711", eventId = 4711, calendarId = 7, calendarName = "Personal", calendarWritable = true,
            beginUtc = begin, endUtc = end, allDay = false, title = "Gym", description = null, location = "Basic-Fit",
            status = "confirmed", declined = false, availabilityFree = false,
        )
        val date = Week.localDate(begin, zone)
        val a = Anchor(
            instanceKey = instanceKey, seriesKey = "4711", eventId = 4711, calendarId = 7, beginUtc = begin, endUtc = end,
            localDate = date, startLocal = LocalTime.of(10, 30), endLocal = LocalTime.of(11, 30), kind = AnchorKind.PLANNED_GYM,
            method = MatchMethod.SCORE, score = 80, features = listOf("title_gym"), classifierVersion = "1.0.0",
        )
        return inst to a
    }

    /** A realistic local-only phone: profile, goals, preferences, a calendar event with a correction, two sessions, an estimation run. */
    private suspend fun seedOld() {
        uid = old
        profiles.ensure()
        profiles.acceptDisclaimer()
        goals.applyPreset(presets, "balanced")
        prefs.set(wpu, "dislike", "detail")
        repPrefs.save("global", RepPrefValues(setsPref = 3, repMin = 6, repMax = 10))
        val (inst, a) = anchor()
        val day = 86_400_000L
        calendar.storeRefresh(listOf(inst), mapOf(7L to "c".repeat(64)), listOf(a), inst.beginUtc.toEpochMilli() - day, inst.beginUtc.toEpochMilli() + day)
        calendar.setOverride(a, db.calendarInstances().get(instanceKey)!!, "run", null, null, null, "instance", "planned_gym")
        session(old, "s1", "2026-10-08T17:45:00Z")
        set(old, "a1", "s1", "2026-10-08T17:50:00Z", 93.2, 5, 2.0, 1)
        set(old, "a2", "s1", "2026-10-08T17:53:00Z", 93.2, 5, 1.0, 2)
        session(old, "s2", "2026-10-15T17:45:00Z")
        set(old, "b1", "s2", "2026-10-15T17:50:00Z", 93.2, 5, 2.0, 1)
        estimation.run().shouldNotBeNull().snapshotsAdded shouldBe 4
    }

    /** Rows of another user on the same phone (the second account of a shared phone): never touched. */
    private suspend fun seedThird() {
        uid = third
        prefs.set(wpu, "like", "detail")
        session(third, "t1", "2026-10-09T17:45:00Z")
        set(third, "t1a", "t1", "2026-10-09T17:50:00Z", 80.0, 8, 2.0, 1)
        uid = old
    }

    @Test
    fun `the move rewrites every row, derives the ids again and queues every pushed row`() = blocking {
        seedOld()
        seedThird()
        // Leftovers of the old server: all of them go.
        db.outbox().insertIgnore(OutboxEntity(table_name = "set_logs", row_id = "ghost", op = "upsert", enqueued_at_ms = 1, next_attempt_at_ms = 1))
        db.deadLetters().insert(DeadLetterEntity(table_name = "set_logs", row_id = "ghost", http_status = 403, error_code = "42501", message = null, payload_json = null, first_failed_at_ms = 1, attempts = 1))
        db.cursors().put(SyncCursorEntity("set_logs", "2026-10-01T00:00:00Z", "x", 1))

        val before = rowsOf(old)
        val thirdBefore = idsOf(third)
        val recIds = strings("SELECT id FROM recommendations ORDER BY id")
        val derivedRows = AccountAdoption.REDERIVED_TABLES.sumOf { t -> count("SELECT COUNT(*) FROM `$t` WHERE user_id = ?", old) }
        (before > 40) shouldBe true

        val r = adoption.adopt(old, new)

        r.rowsMoved shouldBe before
        r.idsRederived shouldBe derivedRows
        rowsOf(old) shouldBe 0
        rowsOf(new) shouldBe before
        idsOf(third) shouldBe thirdBefore

        // The profile's id is the user id.
        db.profiles().get(old).shouldBeNull()
        db.profiles().get(new).shouldNotBeNull().user_id shouldBe new

        // Every id that contains the user id equals what the repositories derive for the new id.
        val goalRows = db.muscleGoals().live()
        goalRows.size shouldBe 18
        goalRows.forEach { it.id shouldBe GoalRepository.idOf(new, it.muscle_group_id) }
        goals.current().size shouldBe 18
        val prefRows = db.exercisePrefs().exportAll().filter { it.user_id == new }
        prefRows.single().id shouldBe PreferenceRepository.idOf(new, wpu)
        db.repPreferences().active().single().id shouldBe RepPreferenceRepository.idOf(new, "global")
        val event = db.calendarEvents().byInstanceKey(instanceKey).shouldNotBeNull()
        event.id shouldBe CalendarRepository.eventId(new, instanceKey)
        event.override_kind shouldBe "run"
        db.paramsSnapshots().exportAll().single().id shouldBe EngineFacts.paramsSnapshotId(new, params.hash)
        val states = db.modelStates().live()
        states.size shouldBe 2
        states.forEach { it.id shouldBe EstimationRunner.stateId(new, it.model, it.exercise_id, it.side, it.class_key) }

        // Recommendation ids stay (D153).
        strings("SELECT id FROM recommendations ORDER BY id") shouldBe recIds

        // References follow: the calendar telemetry names the event by its new id.
        val calendarRefs = strings("SELECT entity_id FROM session_events WHERE entity_type = 'calendar_event' AND entity_id IS NOT NULL")
        calendarRefs.shouldNotBeEmpty()
        calendarRefs.forEach { it shouldBe event.id }

        // Synced rows wait for the new server.
        for (t in SYNC_TABLE_ORDER) count("SELECT COUNT(*) FROM `$t` WHERE user_id = ? AND server_updated_at IS NOT NULL", new) shouldBe 0

        // The outbox holds exactly the new id's rows of every pushed table; the old server's state is gone.
        for (t in SYNC_TABLE_ORDER) {
            strings("SELECT row_id FROM outbox WHERE table_name = ? ORDER BY row_id", t) shouldBe strings("SELECT id FROM `$t` WHERE user_id = ? ORDER BY id", new)
        }
        count("SELECT COUNT(*) FROM outbox") shouldBe r.rowsQueued
        strings("SELECT DISTINCT op FROM outbox WHERE table_name = 'session_events'") shouldBe listOf("insert_ignore")
        strings("SELECT DISTINCT op FROM outbox WHERE table_name = 'muscle_goals'") shouldBe listOf("upsert")
        db.deadLetters().all().shouldBeEmpty()
        db.cursors().get("set_logs").shouldBeNull()
    }

    @Test
    fun `a second run finds nothing to move and changes nothing`() = blocking {
        seedOld()
        val first = adoption.adopt(old, new)
        val outbox = strings("SELECT table_name || '/' || row_id FROM outbox ORDER BY seq")
        val ids = idsOf(new)

        adoption.adopt(old, new) shouldBe AccountAdoption.Result(0, 0, 0)
        adoption.adopt(new, new) shouldBe AccountAdoption.Result(0, 0, 0)
        strings("SELECT table_name || '/' || row_id FROM outbox ORDER BY seq") shouldBe outbox
        idsOf(new) shouldBe ids
        first.moved shouldBe true
    }

    @Test
    fun `a straggler written with the old id after the move is swept by the next run`() = blocking {
        seedOld()
        adoption.adopt(old, new)
        // A writer that read the old id before the account switched commits afterwards.
        uid = old
        prefs.set(wpu, "like", "detail")
        rowsOf(old) shouldBe 2 // the preference and its telemetry event

        val sweep = adoption.adopt(old, new)
        sweep.rowsMoved shouldBe 2
        rowsOf(old) shouldBe 0
        // The straggler's preference met the moved row with the same new id: the newer one (the straggler) stays.
        db.exercisePrefs().exportAll().single().let {
            it.id shouldBe PreferenceRepository.idOf(new, wpu)
            it.preference shouldBe "like"
        }
        count("SELECT COUNT(*) FROM outbox WHERE table_name = 'user_exercise_prefs'") shouldBe 1
    }

    @Test
    fun `a row the new account already has on the phone meets the moved one by last write wins`() = blocking {
        seedOld()
        val quads = db.muscleGoals().live().single { it.muscle_group_id == "quads" }
        val calves = db.muscleGoals().live().single { it.muscle_group_id == "calves" }
        // The new id's rows: an older one for quads (the moved row wins), a newer one for calves (it stays).
        db.muscleGoals().upsert(quads.copy(id = GoalRepository.idOf(new, "quads"), user_id = new, client_updated_at = quads.client_updated_at - 1, goal = "maintain"))
        db.muscleGoals().upsert(calves.copy(id = GoalRepository.idOf(new, "calves"), user_id = new, client_updated_at = calves.client_updated_at + 1, goal = "improve"))

        adoption.adopt(old, new)

        val live = db.muscleGoals().live().associateBy { it.muscle_group_id }
        live.size shouldBe 18
        live.getValue("quads").goal shouldBe quads.goal
        live.getValue("calves").goal shouldBe "improve"
        db.muscleGoals().live().forEach { it.user_id shouldBe new }
    }

    @Test
    fun `a later estimation run under the new id adds superseding snapshots and no duplicate state`() = blocking {
        seedOld()
        val oldRecs = strings("SELECT id FROM recommendations ORDER BY id")
        adoption.adopt(old, new)
        uid = new
        outboxOn = true

        val r = estimation.run().shouldNotBeNull()

        r.snapshotsAdded shouldBe oldRecs.size
        r.statesWritten shouldBe 0
        db.modelStates().live().size shouldBe 2
        db.paramsSnapshots().exportAll().size shouldBe 1
        val added = db.recommendations().exportAll().filter { it.id !in oldRecs }
        added.map { it.supersedes_id } shouldContainExactlyInAnyOrder oldRecs
        // Nothing changes on the run after.
        estimation.run().shouldNotBeNull().snapshotsAdded shouldBe 0
    }

    @Test
    fun `every table with a user id column is moved`() {
        // A new table with a user_id column is found from the schema; this list documents which ones exist today.
        userTables().toSet() shouldBe (SYNC_TABLE_ORDER + "challenge_definitions").toSet()
    }

    @Test
    fun `goal rows of the moved account read through the repositories`() = blocking {
        seedOld()
        adoption.adopt(old, new)
        uid = new
        outboxOn = true
        goals.set("quads", GroupGoal("maintain"), goals.current())
        db.muscleGoals().live().single { it.muscle_group_id == "quads" }.let {
            it.id shouldBe GoalRepository.idOf(new, "quads")
            it.goal shouldBe "maintain"
        }
        db.muscleGoals().live().size shouldBe 18
        db.muscleGoals().live().none { it.user_id == old } shouldBe true
    }
}
