package dev.fitnessapp.data.repo

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.fitnessapp.algo.core.clock.Clock
import dev.fitnessapp.algo.core.load.LoadMode
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.db.Scaled
import dev.fitnessapp.data.db.entity.SetLogEntity
import dev.fitnessapp.data.device.DeviceIdentity
import dev.fitnessapp.data.ids.UuidV7Generator
import dev.fitnessapp.data.outbox.OutboxWriter
import dev.fitnessapp.data.sync.SyncConfig
import dev.fitnessapp.data.sync.SyncScheduler
import dev.fitnessapp.data.telemetry.EventDraft
import dev.fitnessapp.data.telemetry.EventRegistry
import dev.fitnessapp.data.telemetry.TelemetryWriter
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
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
 * Logging through the repository writes rows that pass the `set_logs` CHECK constraints of migration 013
 * (mirrored below), with the LOAD-1 identity on the session's BW snapshot.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SessionRepositoryTest {
    private lateinit var db: FitnessDatabase
    private lateinit var sessions: SessionRepository
    private lateinit var equipment: EquipmentRepository
    private lateinit var bodyweight: BodyweightRepository
    private val catalog = CatalogRepository.bundled()
    private val params = ParamView.fromParamsFile(
        requireNotNull(javaClass.getResource("/fitness/params/default-params-1.0.2.json")).readText(Charsets.UTF_8),
    )
    private var now = 1_791_482_280_000L

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        db = Room.inMemoryDatabaseBuilder(app, FitnessDatabase::class.java).allowMainThreadQueries().build()
        val ctx = WriteContext(
            DeviceIdentity(app), "0.1.0-test", Clock { Instant.ofEpochMilli(now) }, { ZoneId.of("Europe/Amsterdam") },
            UuidV7Generator({ now }), { "11111111-1111-4111-8111-111111111111" },
        )
        val outbox = OutboxWriter(db)
        val telemetry = TelemetryWriter(db, outbox, ctx, EventRegistry.bundled())
        val scheduler = SyncScheduler({ error("sync disabled in this test") }, SyncConfig(), enabled = false)
        equipment = EquipmentRepository(db, outbox, telemetry, ctx, scheduler)
        bodyweight = BodyweightRepository(db, outbox, ctx, scheduler)
        val profiles = ProfileRepository(db, outbox, telemetry, ctx, scheduler)
        sessions = SessionRepository(db, outbox, telemetry, ctx, scheduler, catalog, equipment, bodyweight, profiles)
    }

    @After
    fun tearDown() = db.close()

    private fun blocking(block: suspend () -> Unit): Unit = runBlocking { block() }

    private fun scheme(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    private suspend fun setUpGym() {
        equipment.saveChecklist(
            GymDraft("Basic-Fit", listOf("basic-fit"), "{}"),
            listOf(
                EquipmentDraft("assisted_pullup_machine", "Assisted machine", true, scheme("""{"type":"pin_assist","unit":"lb","step":5,"min":0,"max":100,"offset_kg":6.5,"ratio":1.0}""")),
                EquipmentDraft("dip_belt", "Dip belt", true, scheme("""{"type":"belt","unit":"kg","plates":[{"kg":20,"count":2},{"kg":10,"count":2},{"kg":5,"count":2},{"kg":2.5,"count":2}],"max_kg":60,"max_items":4,"dumbbells_on_belt":false}""")),
                EquipmentDraft("dumbbells", "Dumbbells", true, scheme("""{"type":"dumbbells","unit":"kg","values":[10,12.5,15],"per":"hand"}""")),
            ),
            confirmed = true,
        )
    }

    @Test
    fun `sets pass the server checks for every load type`() = blocking {
        setUpGym()
        bodyweight.logWeighIn(70.7)
        now += 60_000
        val sid = sessions.start(params)
        sessions.session(sid)!!.bodyweight_kg shouldBe 7070L

        val cases = listOf(
            Triple("pullup_weighted", LoadMode.BODYWEIGHT_PLUS_EXTERNAL, 22.5),
            Triple("assisted_pullup_machine", LoadMode.ASSISTED_MACHINE, 40.0),
            Triple("db_bench_press", LoadMode.EXTERNAL, 12.5),
        )
        for ((slug, mode, native) in cases) {
            val ex = requireNotNull(catalog.bySlug(slug) ?: catalog.exercises.firstOrNull { it.slug.startsWith(slug.substringBefore('_')) && mode.code in it.allowedLoadModes }) { slug }
            val seId = sessions.addExercise(sid, ex, mode)
            val (_, points) = equipment.loadables(ex, mode, 70.7, params)
            val p = points.first { (it.assistPinNative ?: it.nativeValue) == native }
            now += 90_000
            sessions.logSet(
                LogSetCommand(
                    sid, seId, catalog.idOf(ex), 1, "both", "working", p, reps = 5, durationS = null, rir = 2.0,
                    rirLowerBound = false, holdReserveS = null, holdReserveLowerBound = false, flags = emptyList(),
                    deviationReason = null, planned = null, rest = null, startedAtMs = null, completedAtMs = now, telemetry = emptyMap(),
                ),
            )
        }
        val sets = sessions.sets(sid)
        sets.size shouldBe 3
        sets.forEach { serverChecks(it) shouldBe emptyList() }
        sets.first { it.load_mode == "bodyweight_plus_external" }.effective_load_kg shouldBe 9320L
        sets.first { it.load_mode == "assisted_machine" }.let {
            it.assist_kg shouldBe 2464L
            it.effective_load_kg shouldBe 4606L
            it.assist_pin_native shouldBe 4000L
            it.assist_unit shouldBe "lb"
        }
        sets.first { it.load_mode == "external" }.let {
            it.implement_count shouldBe 2
            it.added_kg shouldBe 2500L
        }
    }

    @Test
    fun `a set is stored within the server's limits, also after days in an open workout (D165)`() = blocking {
        setUpGym()
        bodyweight.logWeighIn(70.7)
        val sid = sessions.start(params)
        val ex = catalog.exercises.first { it.slug == "db_bench_press" }
        val seId = sessions.addExercise(sid, ex, LoadMode.EXTERNAL)
        val point = equipment.loadables(ex, LoadMode.EXTERNAL, 70.7, params).second.first()
        suspend fun log(index: Int, reps: Int?, durationS: Double?, eccS: Double?, beforeS: Double, adjustS: Int, startedBeforeEndMs: Long): SetLogEntity {
            now += 90_000
            val id = sessions.logSet(
                LogSetCommand(
                    sid, seId, catalog.idOf(ex), index, "both", "working", point, reps = reps, durationS = durationS, rir = null,
                    rirLowerBound = false, holdReserveS = null, holdReserveLowerBound = false, flags = emptyList(), deviationReason = null, planned = null,
                    rest = RestColumns(180, adjustS, true, beforeS, "estimated", "elapsed"), startedAtMs = now - startedBeforeEndMs, completedAtMs = now,
                    telemetry = emptyMap(), eccSActual = eccS,
                ),
            )
            return sessions.sets(sid).single { it.id == id }.also { serverChecks(it) shouldBe emptyList() }
        }

        // The rest of the set the server refused on 22 December (7 h 13 min) is stored as it was.
        log(1, 10, null, null, beforeS = 25_977.2, adjustS = 0, startedBeforeEndMs = 1_000).rest_before_s shouldBe 259_772L
        val high = log(2, 150, 4_000.0, 90.0, beforeS = 8 * 86_400.0, adjustS = 1_020, startedBeforeEndMs = 1_000)
        listOf(high.reps?.toLong(), high.duration_s, high.ecc_s_actual, high.rest_before_s, high.rest_adjust_s?.toLong()) shouldBe
            listOf(100L, 36_000L, 600L, 999_999L, 900L)
        // The phone's clock was set back during the rest.
        val back = log(3, 10, null, null, beforeS = -30.0, adjustS = -915, startedBeforeEndMs = -5_000)
        listOf(back.rest_before_s, back.rest_adjust_s?.toLong(), back.started_at) shouldBe listOf(0L, -900L, back.completed_at)
    }

    @Test
    fun `an entity type the server refuses is written as none`() = blocking {
        sessions.event(EventDraft(type = "settings_changed", entityType = "rep_preference", entityId = "x", screen = "you.preferences"))
        sessions.event(EventDraft(type = "settings_changed", entityType = "session", entityId = "y", screen = "you.preferences"))
        db.events().exportAll().filter { it.event_type == "settings_changed" }.map { it.entity_type to it.entity_id }.toSet() shouldBe
            setOf("none" to null, "session" to "y")
    }

    @Test
    fun `finish marks pending exercises and computes completion`() = blocking {
        setUpGym()
        val sid = sessions.start(params)
        val ex = catalog.exercises.first { it.loadMode == "bodyweight" && it.measure == "reps" && it.laterality == "bilateral" }
        val seId = sessions.addExercise(sid, ex)
        val other = sessions.addExercise(sid, catalog.exercises.first { it.slug != ex.slug && it.loadMode == "bodyweight" && it.measure == "reps" })
        val (_, points) = equipment.loadables(ex, LoadMode.BODYWEIGHT, null, params)
        sessions.logSet(
            LogSetCommand(sid, seId, catalog.idOf(ex), 1, "both", "working", points.single(), 10, null, 1.0, false, null, false, emptyList(), null, null, null, null, now, emptyMap()),
        )
        sessions.finish(sid, "no_time")
        val s = sessions.session(sid)!!
        s.status shouldBe "finished"
        s.end_reason_code shouldBe "no_time"
        s.completion_ratio shouldBe Scaled.fromDouble(1.0 / 6.0, 4)
        sessions.exercises(sid).associate { it.id to it.status } shouldBe mapOf(seId to "done", other to "not_done")
        sessions.sets(sid).forEach { serverChecks(it) shouldBe emptyList() }
    }

    @Test
    fun `finish counts a top-hold round once per arm, not once per attempt`() = blocking {
        setUpGym()
        val sid = sessions.start(params)
        val ex = catalog.bySlug("oa_top_hold")!!
        val top = sessions.addExercise(sid, ex)
        db.sessionExercises().upsert(db.sessionExercises().get(top)!!.copy(planned_sets = 2))
        val p = equipment.loadables(ex, LoadMode.BODYWEIGHT, null, params).second.single()
        for (side in listOf("L", "R")) {
            now += 60_000
            sessions.logSets(
                listOf(1.0, 0.5, 2.0, 0.0).mapIndexed { i, s ->
                    LogSetCommand(
                        sid, top, catalog.idOf(ex), 1, side, "working", p, reps = null, durationS = s, rir = null,
                        rirLowerBound = false, holdReserveS = 2.0, holdReserveLowerBound = false, flags = emptyList(),
                        deviationReason = null, planned = null, rest = null, startedAtMs = null, completedAtMs = now,
                        telemetry = emptyMap(), roundIndex = 1, attemptIndex = i + 1,
                    )
                },
            )
        }
        sessions.finish(sid, "no_time")
        sessions.session(sid)!!.completion_ratio shouldBe Scaled.fromDouble(0.5, 4)
        val payload = db.events().exportAll().single { it.event_type == "session_finished" }.payload
        Json.parseToJsonElement(payload).jsonObject["working_sets_done"]!!.jsonPrimitive.content.toDouble() shouldBe 1.0
    }

    @Test
    fun `negatives, top-hold rounds and finger assistance pass the server checks`() = blocking {
        setUpGym()
        bodyweight.logWeighIn(70.7)
        now += 60_000
        val sid = sessions.start(params)
        fun cmd(seId: String, slug: String, p: dev.fitnessapp.algo.core.load.LoadPoint?, side: String) = LogSetCommand(
            sid, seId, catalog.idOf(catalog.bySlug(slug)!!), 1, side, "working", p, reps = null, durationS = null, rir = null,
            rirLowerBound = false, holdReserveS = null, holdReserveLowerBound = false, flags = emptyList(),
            deviationReason = null, planned = null, rest = null, startedAtMs = null, completedAtMs = now, telemetry = emptyMap(),
        )
        suspend fun bw(slug: String) =equipment.loadables(catalog.bySlug(slug)!!, LoadMode.BODYWEIGHT, 70.7, params).second.single()

        // A negative: the shortest lowering and an effort chip, never an RIR (C66).
        val neg = sessions.addExercise(sid, catalog.bySlug("oa_negative")!!)
        now += 60_000
        sessions.logSet(
            cmd(neg, "oa_negative", bw("oa_negative"), "L").copy(
                reps = 1, holdReserveS = 5.0, eccSActual = 5.4, eccSTarget = 5.0, flags = listOf("hand_shift"),
                planned = PlannedValues(reps = 1, eccS = 5.0, source = "engine"),
            ),
        )
        // Top-hold rounds: four attempt rows per arm and round, counted as one set per arm.
        val top = sessions.addExercise(sid, catalog.bySlug("oa_top_hold")!!)
        db.sessionExercises().upsert(db.sessionExercises().get(top)!!.copy(planned_sets = 3))
        for (side in listOf("L", "R")) {
            now += 60_000
            sessions.logSets(
                listOf(1.0, 0.5, 2.0, 0.0).mapIndexed { i, s ->
                    cmd(top, "oa_top_hold", bw("oa_top_hold"), side).copy(durationS = s, holdReserveS = 2.0, roundIndex = 1, attemptIndex = i + 1)
                },
            )
        }
        // Finger assistance: the fingers are the load.
        val fingers = sessions.addExercise(sid, catalog.bySlug("oap_finger_assisted")!!, LoadMode.ASSISTED_ORDINAL)
        now += 60_000
        sessions.logSet(cmd(fingers, "oap_finger_assisted", null, "L").copy(reps = 1, rir = 1.0, assistOrdinal = 2, planned = PlannedValues(reps = 1, assistOrdinal = 2, source = "engine")))

        val sets = sessions.sets(sid)
        sets.forEach { serverChecks(it) shouldBe emptyList() }
        sets.map { listOf(it.session_exercise_id, it.set_index, it.side, it.round_index, it.attempt_index) }.distinct().size shouldBe sets.size
        sets.first { it.session_exercise_id == neg }.let {
            it.ecc_s_actual shouldBe 54L
            it.ecc_s_target shouldBe 50L
            it.planned_ecc_s shouldBe 50L
            it.rir_reported shouldBe null
        }
        sets.filter { it.session_exercise_id == top }.mapNotNull { it.attempt_index }.sorted() shouldBe listOf(1, 1, 2, 2, 3, 3, 4, 4)
        db.sessionExercises().get(top)!!.status shouldBe "active" // one round per arm is one of three sets, not four
        sets.first { it.session_exercise_id == fingers }.let {
            it.load_mode shouldBe "assisted_ordinal"
            it.assist_ordinal shouldBe 2
            it.planned_assist_ordinal shouldBe 2
            it.effective_load_kg shouldBe null
        }
    }

    @Test
    fun `a swap replaces the row in place, logs the event and undoes cleanly`() = blocking {
        setUpGym()
        val sid = sessions.start(params)
        val press = sessions.addExercise(sid, catalog.bySlug("machine_chest_press")!!)
        val after = sessions.addExercise(sid, catalog.bySlug("db_lateral_raise")!!)
        now += 60_000
        val (newId, eventId) = sessions.swap(press, catalog.bySlug("db_bench_press")!!, "occupied", rank = 1, similarity = 1.0, via = "list")!!
        val old = db.sessionExercises().get(press)!!
        old.status shouldBe "removed"
        old.status_reason_code shouldBe "occupied"
        val new = db.sessionExercises().get(newId)!!
        new.origin shouldBe "substitute"
        new.substitutes_id shouldBe press
        new.substitution_reason_code shouldBe "occupied"
        new.position shouldBe old.position
        new.planned_sets shouldBe old.planned_sets
        (new.position < db.sessionExercises().get(after)!!.position) shouldBe true
        val ev = db.events().exportAll().single { it.event_type == "exercise_swapped" }
        ev.id shouldBe eventId
        Json.parseToJsonElement(ev.payload).jsonObject.keys shouldBe setOf("from_exercise_id", "to_exercise_id", "rank", "similarity", "via", "reason_code")

        // An occupied swap is external: PREF-1 sees only the manual add (+w_add, 11.3).
        val facts = dev.fitnessapp.data.engine.SelectionFacts(db, { catalog }, params)
        val today = Instant.ofEpochMilli(now).atZone(ZoneId.of("Europe/Amsterdam")).toLocalDate()
        val added = facts.prefs(today).getValue("machine_chest_press").z
        added shouldBe 0.1

        now += 5_000
        sessions.undoSwap(newId, eventId, 5_000)
        db.sessionExercises().get(newId)!!.deleted_at shouldBe now
        db.sessionExercises().get(press)!!.let { it.status shouldBe "pending"; it.status_reason_code shouldBe null }
        db.events().exportAll().single { it.event_type == "action_undone" }.payload.contains(eventId) shouldBe true

        // A menu swap without a reason counts against the exercise, unless it was undone.
        val (second, secondEvent) = sessions.swap(press, catalog.bySlug("db_bench_press")!!, null, rank = null, similarity = null, via = "search")!!
        facts.prefs(today).getValue("machine_chest_press").z shouldBe -0.05
        sessions.undoSwap(second, secondEvent, 1_000)
        facts.prefs(today).getValue("machine_chest_press").z shouldBe added
    }

    @Test
    fun `a skip without a reason says nothing about the exercise and undoes cleanly (D176)`() = blocking {
        setUpGym()
        val sid = sessions.start(params)
        val press = sessions.addExercise(sid, catalog.bySlug("machine_chest_press")!!)
        val raise = sessions.addExercise(sid, catalog.bySlug("db_lateral_raise")!!)
        val facts = dev.fitnessapp.data.engine.SelectionFacts(db, { catalog }, params)
        val today = Instant.ofEpochMilli(now).atZone(ZoneId.of("Europe/Amsterdam")).toLocalDate()
        val added = facts.prefs(today).getValue("machine_chest_press").z

        val skipped = sessions.skip(press)!!
        // The server needs a reason on a skipped row; the event has none, so PREF-1 does not count it.
        db.sessionExercises().get(press)!!.let { it.status shouldBe "skipped"; it.status_reason_code shouldBe "other"; it.completed_at shouldBe now }
        val ev = db.events().exportAll().single { it.event_type == "exercise_skipped" }
        ev.id shouldBe skipped.eventId
        Json.parseToJsonElement(ev.payload).jsonObject.keys shouldBe setOf("sets_done")
        facts.prefs(today).getValue("machine_chest_press").z shouldBe added

        now += 5_000
        sessions.undoStop(skipped, 5_000)
        db.sessionExercises().get(press)!!.let { it.status shouldBe "pending"; it.status_reason_code shouldBe null; it.completed_at shouldBe null }
        db.events().exportAll().single { it.event_type == "action_undone" }.payload.contains(skipped.eventId) shouldBe true
        sessions.undoStop(skipped, 6_000) // a second undo changes nothing
        db.events().exportAll().count { it.event_type == "action_undone" } shouldBe 1

        // A deferred exercise is deferred again; a reason that was chosen stays on the event.
        sessions.reorder(sid, listOf(raise, press), press, deferred = true, via = "do_later")
        val again = sessions.skip(press, "occupied")!!
        db.sessionExercises().get(press)!!.status_reason_code shouldBe "occupied"
        db.events().exportAll().last { it.event_type == "exercise_skipped" }.payload.contains("occupied") shouldBe true
        sessions.undoStop(again, 1_000)
        db.sessionExercises().get(press)!!.status shouldBe "deferred"

        // End without a reason: an exercise with a set is done, the event has no reason; Undo makes it active again.
        db.sessionExercises().upsert(db.sessionExercises().get(raise)!!.copy(status = "active"))
        val (_, points) = equipment.loadables(catalog.bySlug("db_lateral_raise")!!, LoadMode.EXTERNAL, null, params)
        sessions.logSet(
            LogSetCommand(
                sid, raise, catalog.idOf(catalog.bySlug("db_lateral_raise")!!), 1, "both", "working", points.first(), reps = 12, durationS = null, rir = 2.0,
                rirLowerBound = false, holdReserveS = null, holdReserveLowerBound = false, flags = emptyList(),
                deviationReason = null, planned = null, rest = null, startedAtMs = null, completedAtMs = now, telemetry = emptyMap(),
            ),
        )
        val ended = sessions.end(raise)!!
        db.sessionExercises().get(raise)!!.let { it.status shouldBe "done"; it.status_reason_code shouldBe "other" }
        Json.parseToJsonElement(db.events().exportAll().single { it.event_type == "exercise_ended" }.payload).jsonObject.keys shouldBe setOf("sets_done", "sets_planned")
        sessions.undoStop(ended, 1_000)
        db.sessionExercises().get(raise)!!.let { it.status shouldBe "active"; it.status_reason_code shouldBe null; it.completed_at shouldBe null }
        db.setLogs().bySession(sid).count { it.session_exercise_id == raise && it.deleted_at == null } shouldBe 1

        // Once the session is over, the skip stays.
        val last = sessions.skip(press)!!
        sessions.abandon(sid)
        sessions.undoStop(last, 1_000)
        db.sessionExercises().get(press)!!.status shouldBe "skipped"
    }

    @Test
    fun `a bodyweight lift loaded last time starts with the belt again, an unloaded one does not (D80)`() = blocking {
        setUpGym()
        bodyweight.logWeighIn(70.7)
        now += 60_000
        val back = catalog.bySlug("back_extension_45")!!
        val first = sessions.start(params)
        val seId = sessions.addExercise(first, back, LoadMode.BODYWEIGHT_PLUS_EXTERNAL)
        val (_, points) = equipment.loadables(back, LoadMode.BODYWEIGHT_PLUS_EXTERNAL, 70.7, params)
        now += 90_000
        sessions.logSet(
            LogSetCommand(
                first, seId, catalog.idOf(back), 1, "both", "working", points.first { it.nativeValue == 20.0 }, reps = 10, durationS = null, rir = 3.0,
                rirLowerBound = false, holdReserveS = null, holdReserveLowerBound = false, flags = emptyList(),
                deviationReason = null, planned = null, rest = null, startedAtMs = null, completedAtMs = now, telemetry = emptyMap(),
            ),
        )
        sessions.finish(first, null)
        now += 2 * 86_400_000L
        val next = sessions.start(params)
        db.sessionExercises().get(sessions.addExercise(next, back))!!.let {
            it.load_mode shouldBe "bodyweight_plus_external"
            // D102: the back extension's plates are held, so no dip belt row is attached.
            it.equipment_id shouldBe null
        }
        db.sessionExercises().get(sessions.addExercise(next, catalog.bySlug("dip_chest")!!))!!.load_mode shouldBe "bodyweight"
    }

    @Test
    fun `an added exercise gets the default set count, not last session's (D125)`() = blocking {
        setUpGym()
        val press = catalog.bySlug("machine_chest_press")!!
        val first = sessions.start(params)
        val seId = sessions.addExercise(first, press)
        now += 60_000
        sessions.logSet(
            LogSetCommand(
                first, seId, catalog.idOf(press), 1, "both", "working", null, reps = 10, durationS = null, rir = 2.0,
                rirLowerBound = false, holdReserveS = null, holdReserveLowerBound = false, flags = emptyList(),
                deviationReason = null, planned = null, rest = null, startedAtMs = null, completedAtMs = now, telemetry = emptyMap(),
            ),
        )
        sessions.finish(first, null)
        now += 2 * 86_400_000L
        val next = sessions.start(params)
        db.sessionExercises().get(sessions.addExercise(next, press))!!.planned_sets shouldBe SessionRepository.DEFAULT_SETS
    }

    @Test
    fun `add or remove sets never goes below the sets done, ends at it and reopens above it (D132)`() = blocking {
        setUpGym()
        val ex = catalog.exercises.first { it.loadMode == "bodyweight" && it.measure == "reps" && it.laterality == "bilateral" }
        val sid = sessions.start(params)
        val seId = sessions.addExercise(sid, ex)
        val p = equipment.loadables(ex, LoadMode.BODYWEIGHT, null, params).second.single()
        sessions.setSets(seId, 5)
        db.sessionExercises().get(seId)!!.planned_sets shouldBe 5
        for (i in 1..2) {
            now += 60_000
            sessions.logSet(
                LogSetCommand(sid, seId, catalog.idOf(ex), i, "both", "working", p, 10, null, 2.0, false, null, false, emptyList(), null, null, null, null, now, emptyMap()),
            )
        }
        sessions.setSets(seId, 1)
        db.sessionExercises().get(seId)!!.let {
            it.planned_sets shouldBe 2
            it.status shouldBe "done"
            (it.completed_at != null) shouldBe true
        }
        sessions.setSets(seId, 4)
        db.sessionExercises().get(seId)!!.let {
            it.planned_sets shouldBe 4
            it.status shouldBe "active"
            it.completed_at shouldBe null
        }
        db.events().exportAll().filter { it.event_type == "override_applied" }.map {
            Json.parseToJsonElement(it.payload).jsonObject.let { o -> o["from"]!!.jsonPrimitive.content + ">" + o["to"]!!.jsonPrimitive.content }
        } shouldBe listOf("3>5", "5>2", "2>4")
    }

    @Test
    fun `a load-mode switch or a stack change re-plans an exercise without working sets (D80)`() = blocking {
        setUpGym()
        val sid = sessions.start(params)
        val dips = sessions.addExercise(sid, catalog.bySlug("dip_chest")!!)
        db.sessionExercises().upsert(db.sessionExercises().get(dips)!!.copy(recommendation_id = "rx-old", planned_effective_load_kg = 6978L))
        sessions.setLoadMode(dips, LoadMode.BODYWEIGHT_PLUS_EXTERNAL)
        db.sessionExercises().get(dips)!!.let {
            it.load_mode shouldBe "bodyweight_plus_external"
            it.recommendation_id shouldBe null
            it.planned_effective_load_kg shouldBe null
        }
        val belt = db.sessionExercises().get(dips)!!.equipment_id!!
        db.sessionExercises().upsert(db.sessionExercises().get(dips)!!.copy(recommendation_id = "rx-belt"))
        sessions.replanOnEquipment(sid, belt) shouldBe listOf(dips)
        db.sessionExercises().get(dips)!!.recommendation_id shouldBe null

        // With a working set logged, the prescription stays (AUTO-1 adjusts the rest of the exercise).
        val ex = catalog.bySlug("db_bench_press")!!
        val bench = sessions.addExercise(sid, ex)
        val (_, points) = equipment.loadables(ex, LoadMode.EXTERNAL, null, params)
        now += 60_000
        sessions.logSet(
            LogSetCommand(
                sid, bench, catalog.idOf(ex), 1, "both", "working", points.first(), reps = 8, durationS = null, rir = 2.0,
                rirLowerBound = false, holdReserveS = null, holdReserveLowerBound = false, flags = emptyList(),
                deviationReason = null, planned = null, rest = null, startedAtMs = null, completedAtMs = now, telemetry = emptyMap(),
            ),
        )
        val dumbbells = db.sessionExercises().get(bench)!!.equipment_id!!
        db.sessionExercises().upsert(db.sessionExercises().get(bench)!!.copy(recommendation_id = "rx-bench"))
        sessions.replanOnEquipment(sid, dumbbells) shouldBe emptyList()
        db.sessionExercises().get(bench)!!.recommendation_id shouldBe "rx-bench"
    }

    @Test
    fun `a challenge item or an exercise with working sets is not swapped`() = blocking {
        setUpGym()
        val sid = sessions.start(params)
        val ex = catalog.bySlug("db_bench_press")!!
        val seId = sessions.addExercise(sid, ex)
        val (_, points) = equipment.loadables(ex, LoadMode.EXTERNAL, null, params)
        now += 60_000
        sessions.logSet(
            LogSetCommand(
                sid, seId, catalog.idOf(ex), 1, "both", "working", points.first(), reps = 8, durationS = null, rir = 2.0,
                rirLowerBound = false, holdReserveS = null, holdReserveLowerBound = false, flags = emptyList(),
                deviationReason = null, planned = null, rest = null, startedAtMs = null, completedAtMs = now, telemetry = emptyMap(),
            ),
        )
        sessions.swap(seId, catalog.bySlug("machine_chest_press")!!, "occupied", 1, 1.0, "list") shouldBe null
        db.sessionExercises().get(seId)!!.status shouldBe "active"
    }

    private fun serverChecks(r: SetLogEntity): List<String> = SetChecks.of(r)
}
