package dev.fitnessapp.data.repo

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.fitnessapp.algo.core.clock.Clock
import dev.fitnessapp.algo.core.load.LoadScheme
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.db.JsonText
import dev.fitnessapp.data.device.DeviceIdentity
import dev.fitnessapp.data.ids.UuidV7Generator
import dev.fitnessapp.data.outbox.OutboxWriter
import dev.fitnessapp.data.sync.SyncConfig
import dev.fitnessapp.data.sync.SyncScheduler
import dev.fitnessapp.data.telemetry.EventRegistry
import dev.fitnessapp.data.telemetry.TelemetryWriter
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/**
 * D154: the bundled Basic-Fit preset parses and validates, and [EquipmentRepository.applyPreset] writes it through the
 * checklist's save: a new gym takes the preset's name, keywords and hours, an existing one keeps its own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EquipmentRepositoryPresetTest {
    private lateinit var db: FitnessDatabase
    private lateinit var equipment: EquipmentRepository
    private var now = 1_797_408_000_000L

    private val file: JsonObject = Json.parseToJsonElement(
        requireNotNull(javaClass.getResource(GymPreset.BASIC_FIT)).readText(Charsets.UTF_8),
    ).jsonObject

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
    }

    @After
    fun tearDown() = db.close()

    private fun blocking(block: suspend () -> Unit): Unit = runBlocking { block() }

    private val ownerHours =
        """{"mon":[["07:00","22:30"]],"tue":[["07:00","22:30"]],"wed":[["07:00","22:30"]],"thu":[["07:00","22:30"]],"fri":[["07:00","22:30"]],"sat":[["09:00","16:00"]],"sun":[["09:00","16:00"]]}"""

    @Test
    fun `the Basic-Fit preset has 37 known stations with valid schemes and no portable items`() {
        val p = equipment.basicFit
        p.preset shouldBe "basic-fit"
        p.version shouldBe "1.0.0"
        p.gym shouldBe GymDraft("Basic-Fit", listOf("basic-fit", "basicfit"), "{}")
        p.equipment.size shouldBe 37
        val types = equipment.types.associateBy { it.key }
        p.equipment.forEach { d ->
            val t = requireNotNull(types[d.equipmentType]) { d.equipmentType }
            t.portable shouldBe false
            LoadScheme.parse(d.loadScheme) // throws on an invalid scheme
            d.changedFromDefault shouldBe false
        }
        p.equipment.map { it.equipmentType }.distinct().size shouldBe 37
        p.equipment.count { !it.available } shouldBe 3
        p.equipment.filter { !it.available }.map { it.equipmentType }.sorted() shouldBe listOf("dip_machine", "rings", "wide_bar")
    }

    @Test
    fun `a broken preset is refused`() {
        val types = equipment.types
        fun preset(row: String) = """{"preset":"x","version":"1.0.0","gym":{"name":"G","location_keywords":[],"opening_hours":{}},"equipment":[$row]}"""
        val bodyweight = """"available":true,"calibration_source":"default","load_scheme":{"type":"bodyweight"}"""
        GymPreset.parse(preset("""{"equipment_type":"pullup_bar","label":"Bar",$bodyweight}"""), types).equipment.size shouldBe 1
        assertThrows(IllegalArgumentException::class.java) { GymPreset.parse(preset("""{"equipment_type":"jetpack","label":"J",$bodyweight}"""), types) }
        assertThrows(IllegalArgumentException::class.java) { GymPreset.parse(preset("""{"equipment_type":"dip_belt","label":"Belt",$bodyweight}"""), types) }
        assertThrows(IllegalArgumentException::class.java) {
            GymPreset.parse(preset("""{"equipment_type":"cable_station","label":"C","available":true,"calibration_source":"default","load_scheme":{"type":"stack","unit":"lb"}}"""), types)
        }
        assertThrows(IllegalArgumentException::class.java) {
            GymPreset.parse(preset("""{"equipment_type":"pullup_bar","label":"Bar","available":true,"calibration_source":"guessed","load_scheme":{"type":"bodyweight"}}"""), types)
        }
    }

    @Test
    fun `a fresh phone gets the gym Basic-Fit and 37 confirmed rows equal to the file`() = blocking {
        equipment.applyPreset(equipment.basicFit, emptyList())

        val gym = equipment.defaultGym()!!
        gym.name shouldBe "Basic-Fit"
        gym.location_keywords shouldBe listOf("basic-fit", "basicfit")
        gym.opening_hours shouldBe "{}"
        gym.is_default shouldBe true
        val rows = equipment.equipment().associateBy { it.equipment_type }
        rows.size shouldBe 37
        file.getValue("equipment").jsonArray.map { it.jsonObject }.forEach { e ->
            val key = e.getValue("equipment_type").jsonPrimitive.content
            val row = rows.getValue(key)
            row.label shouldBe e.getValue("label").jsonPrimitive.content
            row.available shouldBe e.getValue("available").jsonPrimitive.content.toBoolean()
            row.calibration_source shouldBe e.getValue("calibration_source").jsonPrimitive.content
            row.load_scheme shouldBe JsonText.canonical(e.getValue("load_scheme"))
            row.scheme_type shouldBe e.getValue("load_scheme").jsonObject.getValue("type").jsonPrimitive.content
            row.calibration_rev shouldBe 1
            row.confirmed_at shouldBe now
            row.gym_id shouldBe gym.id
        }
        db.events().exportAll().count { it.event_type == "equipment_confirmed" } shouldBe 1
    }

    @Test
    fun `an existing gym keeps its name, keywords and hours, and changed stations are versioned`() = blocking {
        val ownStack = """{"type":"stack","unit":"kg","start":2.5,"step":2.5,"max":100,"add_on_steps":[],"ratio":1}"""
        equipment.saveChecklist(
            GymDraft("Basic-Fit Amersfoort Ierse Pond", listOf("basic-fit", "basicfit", "ierse pond"), ownerHours),
            listOf(EquipmentDraft("cable_station", "Cable station", true, Json.parseToJsonElement(ownStack).jsonObject, "measured")),
            confirmed = false,
        )
        val before = equipment.defaultGym()!!
        now += 60_000

        equipment.applyPreset(equipment.basicFit, emptyList())

        val gym = equipment.defaultGym()!!
        gym.id shouldBe before.id
        gym.name shouldBe "Basic-Fit Amersfoort Ierse Pond"
        gym.location_keywords shouldBe listOf("basic-fit", "basicfit", "ierse pond")
        gym.opening_hours shouldBe JsonText.canonical(Json.parseToJsonElement(ownerHours))
        val cable = equipment.equipment().first { it.equipment_type == "cable_station" }
        cable.calibration_rev shouldBe 2
        cable.calibration_source shouldBe "default"
        cable.confirmed_at shouldBe now
        db.events().exportAll().count { it.event_type == "equipment_calibration_changed" } shouldBe 1
    }

    @Test
    fun `an existing gym without keywords or hours takes the preset's keywords`() = blocking {
        equipment.saveChecklist(GymDraft("My gym", emptyList(), "{}"), emptyList(), confirmed = false)

        equipment.applyPreset(equipment.basicFit, emptyList())

        val gym = equipment.defaultGym()!!
        gym.name shouldBe "My gym"
        gym.location_keywords shouldBe listOf("basic-fit", "basicfit")
        gym.opening_hours shouldBe "{}"
    }

    @Test
    fun `only portable rows may join a preset, and they are stored without a gym`() = blocking {
        val belt = Json.parseToJsonElement(
            """{"type":"belt","unit":"kg","plates":[{"kg":20,"count":4}],"max_kg":60,"max_items":4,"dumbbells_on_belt":true}""",
        ).jsonObject
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { equipment.applyPreset(equipment.basicFit, listOf(EquipmentDraft("pullup_bar", "Bar", true, JsonObject(mapOf("type" to kotlinx.serialization.json.JsonPrimitive("bodyweight")))))) }
        }
        equipment.applyPreset(equipment.basicFit, listOf(EquipmentDraft("dip_belt", "Dip belt", true, belt)))
        val row = equipment.equipment().first { it.equipment_type == "dip_belt" }
        row.gym_id shouldBe null
        row.available shouldBe true
        row.confirmed_at shouldBe now
    }

    @Test
    fun `applying the same preset again and re-confirming touch no row`() = blocking {
        equipment.applyPreset(equipment.basicFit, emptyList())
        val gym = equipment.defaultGym()!!
        val rows = equipment.equipment()
        suspend fun queued() = listOf("gyms", "gym_equipment").flatMap { db.outbox().batch(it, Long.MAX_VALUE, 1000) }
        val outbox = queued()
        now += 3_600_000

        equipment.applyPreset(equipment.basicFit, emptyList())
        equipment.saveChecklist(equipment.basicFit.gym, equipment.basicFit.equipment, confirmed = true)

        equipment.defaultGym() shouldBe gym
        equipment.equipment() shouldBe rows
        queued() shouldBe outbox // nothing queued again
    }

    @Test
    fun `rows stamped by another phone, an older build or a migration still count as unchanged`() = blocking {
        equipment.applyPreset(equipment.basicFit, emptyList())
        // As pulled from another device: same content, other device id, app version and times.
        val pulled = equipment.equipment().map {
            it.copy(device_id = "ffffffff-ffff-ffff-ffff-ffffffffffff", app_version = "migration", client_updated_at = it.client_updated_at - 5_000)
        }
        pulled.forEach { db.gymEquipment().upsert(it) }
        now += 3_600_000

        equipment.applyPreset(equipment.basicFit, emptyList())
        equipment.saveChecklist(equipment.basicFit.gym, equipment.basicFit.equipment, confirmed = true)

        equipment.equipment().sortedBy { it.id } shouldBe pulled.sortedBy { it.id }
    }
}
