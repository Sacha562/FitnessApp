package dev.fitnessapp.app.ui.equipment

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.fitnessapp.algo.core.clock.Clock
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.db.JsonText
import dev.fitnessapp.data.db.entity.GymEquipmentEntity
import dev.fitnessapp.data.device.DeviceIdentity
import dev.fitnessapp.data.ids.UuidV7Generator
import dev.fitnessapp.data.outbox.OutboxWriter
import dev.fitnessapp.data.repo.EquipmentRepository
import dev.fitnessapp.data.repo.GymDraft
import dev.fitnessapp.data.repo.WriteContext
import dev.fitnessapp.data.sync.SyncConfig
import dev.fitnessapp.data.sync.SyncScheduler
import dev.fitnessapp.data.telemetry.EventRegistry
import dev.fitnessapp.data.telemetry.TelemetryWriter
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/**
 * D154 end to end on Room: the one-tap Basic-Fit gym with and without the own dip belt, on a fresh phone and on the
 * owner's gym; the unchanged checklist saved after it, and [EquipmentUpgrade] at the next start, change no row; the
 * checklist's neutral defaults and its keeping of a gym's keywords and opening hours.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BasicFitSetupTest {
    private lateinit var db: FitnessDatabase
    private lateinit var equipment: EquipmentRepository
    private var now = 1_797_408_000_000L

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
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

    private val types get() = equipment.types
    private val ownerName = "Basic-Fit Amersfoort Ierse Pond"
    private val ownerKeywords = listOf("basic-fit", "basicfit", "ierse pond")
    private val ownerHours =
        """{"mon":[["07:00","22:30"]],"tue":[["07:00","22:30"]],"wed":[["07:00","22:30"]],"thu":[["07:00","22:30"]],"fri":[["07:00","22:30"]],"sat":[["09:00","16:00"]],"sun":[["09:00","16:00"]]}"""

    private suspend fun rows(): Map<String, GymEquipmentEntity> = equipment.equipment().associateBy { it.equipment_type }

    private fun scheme(text: String) = Json.parseToJsonElement(text).jsonObject

    /** The checklist as You > Equipment shows it, saved unchanged ("Save equipment" or onboarding's "Later"). */
    private suspend fun saveUnchanged(confirmed: Boolean) {
        val c = Checklist.fromRows(types, equipment.defaultGym(), equipment.equipment())
        equipment.saveChecklist(c.gym(), c.drafts(types), confirmed)
    }

    @Test
    fun `a fresh phone without a belt gets the 37 stations, the belt off and nothing else`() = blocking {
        BasicFitSetup.apply(equipment, ownBelt = false)

        val gym = equipment.defaultGym()!!
        gym.name shouldBe "Basic-Fit"
        gym.location_keywords shouldBe listOf("basic-fit", "basicfit")
        gym.opening_hours shouldBe "{}"
        val r = rows()
        r.keys shouldBe (equipment.basicFit.equipment.map { it.equipmentType } + listOf("dip_belt", "chalk")).toSet()
        equipment.basicFit.equipment.forEach { d ->
            val row = r.getValue(d.equipmentType)
            row.label shouldBe d.label
            row.available shouldBe d.available
            row.calibration_source shouldBe d.calibrationSource
            row.load_scheme shouldBe JsonText.canonical(d.loadScheme)
        }
        r.values.all { it.confirmed_at == now } shouldBe true
        r.getValue("dip_belt").available shouldBe false
        r.getValue("dip_belt").gym_id shouldBe null
    }

    @Test
    fun `the own belt takes the checklist's belt defaults on the preset's plates`() = blocking {
        BasicFitSetup.apply(equipment, ownBelt = true)

        val belt = rows().getValue("dip_belt")
        belt.available shouldBe true
        belt.load_scheme shouldBe JsonText.canonical(
            scheme(
                """{"type":"belt","unit":"kg","max_kg":60,"max_items":4,"dumbbells_on_belt":true,
                   "plates":[{"kg":20,"count":4},{"kg":10,"count":4},{"kg":5,"count":4},{"kg":2.5,"count":4},{"kg":1.25,"count":4}]}""",
            ),
        )
        Checklist.fromRows(types, equipment.defaultGym(), equipment.equipment()).ownDipBelt shouldBe true
    }

    @Test
    fun `the owner's gym keeps its club name, keywords and hours, and the belt can be switched off`() = blocking {
        val owner = Checklist.defaults(types).copy(gymName = ownerName, locationKeywords = ownerKeywords, openingHoursJson = ownerHours, ownDipBelt = true)
        equipment.saveChecklist(owner.gym(), owner.drafts(types), confirmed = true)
        now += 60_000

        BasicFitSetup.apply(equipment, ownBelt = false)

        val gym = equipment.defaultGym()!!
        gym.name shouldBe ownerName
        gym.location_keywords shouldBe ownerKeywords
        gym.opening_hours shouldBe JsonText.canonical(Json.parseToJsonElement(ownerHours))
        val belt = rows().getValue("dip_belt")
        belt.available shouldBe false
        db.events().exportAll().count { it.event_type == "equipment_changed" && it.entity_id == belt.id } shouldBe 1
    }

    @Test
    fun `saving the unchanged checklist after the preset changes no row`() = blocking {
        BasicFitSetup.apply(equipment, ownBelt = true)
        val gym = equipment.defaultGym()
        val before = equipment.equipment()
        now += 3_600_000

        saveUnchanged(confirmed = true)
        saveUnchanged(confirmed = false)

        equipment.defaultGym() shouldBe gym
        equipment.equipment() shouldBe before
        val r = rows()
        r.values.all { it.calibration_rev == 1 } shouldBe true
        scheme(r.getValue("pec_deck").load_scheme) shouldBe scheme("""{"add_on_steps":[],"max":295,"ratio":1,"start":25,"step":15,"type":"stack","unit":"lb"}""")
        scheme(r.getValue("shoulder_press_machine").load_scheme) shouldBe scheme("""{"add_on_steps":[],"max":200,"ratio":1,"start":10,"step":10,"type":"stack","unit":"lb"}""")
        scheme(r.getValue("leg_press").load_scheme)["base_kg"].toString() shouldBe "75.7"
        scheme(r.getValue("calf_machine_standing").load_scheme)["base_kg"].toString() shouldBe "30.4"
        scheme(r.getValue("landmine").load_scheme) shouldBe scheme("""{"add_on_steps":[],"max":100,"ratio":1,"start":0,"step":1.25,"type":"stack","unit":"kg"}""")
        scheme(r.getValue("dumbbells").load_scheme)["values"].toString() shouldBe
            "[1,2,3,4,5,6,7,8,9,10,12,14,16,18,20,22,24,26,28,30,32,34,36,38,40,42,44,46,48,50]"
        db.events().exportAll().count { it.event_type == "equipment_calibration_changed" || it.event_type == "equipment_changed" } shouldBe 0
    }

    @Test
    fun `the start-up upgrade after the preset changes nothing, and a missing type is added without flips`() = blocking {
        BasicFitSetup.apply(equipment, ownBelt = false)
        val before = equipment.equipment()
        now += 3_600_000

        EquipmentUpgrade.addMissingTypes(equipment)
        equipment.equipment() shouldBe before

        // A type a newer catalog adds (simulated by removing one): only that row is written, from the saved state.
        db.openHelper.writableDatabase.execSQL("DELETE FROM gym_equipment WHERE equipment_type = 'ab_crunch_machine'")
        EquipmentUpgrade.addMissingTypes(equipment)
        val after = rows()
        before.filter { it.equipment_type != "ab_crunch_machine" }.forEach { it shouldBe after.getValue(it.equipment_type) }
        after.getValue("ab_crunch_machine").let { added ->
            added.confirmed_at shouldBe null
            added.load_scheme shouldBe before.first { it.equipment_type == "ab_crunch_machine" }.load_scheme
        }
    }

    @Test
    fun `a new checklist is neutral`() = blocking {
        val c = Checklist.defaults(types)
        c.gymName shouldBe "My gym"
        c.locationKeywords shouldBe emptyList()
        c.openingHoursJson shouldBe "{}"
        c.ownDipBelt shouldBe false
        c.gym() shouldBe GymDraft("My gym", emptyList(), "{}")

        equipment.saveChecklist(c.gym(), c.drafts(types), confirmed = true)

        val gym = equipment.defaultGym()!!
        gym.name shouldBe "My gym"
        gym.location_keywords shouldBe emptyList()
        gym.opening_hours shouldBe "{}"
        rows().getValue("dip_belt").available shouldBe false
    }

    @Test
    fun `saving the checklist keeps a gym's keywords and opening hours`() = blocking {
        val first = Checklist.defaults(types).copy(gymName = ownerName, locationKeywords = ownerKeywords, openingHoursJson = ownerHours)
        equipment.saveChecklist(first.gym(), first.drafts(types), confirmed = true)

        val read = Checklist.fromRows(types, equipment.defaultGym(), equipment.equipment())
        read.locationKeywords shouldBe ownerKeywords
        scheme(read.openingHoursJson) shouldBe scheme(ownerHours)
        val edited = read.copy(gymName = "Basic-Fit Utrecht", stations = read.stations + ("rings" to true))
        equipment.saveChecklist(edited.gym(), edited.drafts(types), confirmed = true)

        val gym = equipment.defaultGym()!!
        gym.name shouldBe "Basic-Fit Utrecht"
        gym.location_keywords shouldBe ownerKeywords
        scheme(gym.opening_hours) shouldBe scheme(ownerHours)
    }

    @Test
    fun `the Basic-Fit card lists what the preset sets up`() {
        BasicFitSetup.summary(equipment.basicFit) shouldBe listOf(
            "34 stations, machines and free weights",
            "Machine stacks in lb",
            "Plates 20, 10, 5, 2.5 and 1.25 kg, a 20 kg bar",
            "Dumbbells 1-50 kg",
            "Assisted pull-up machine",
        )
    }
}
