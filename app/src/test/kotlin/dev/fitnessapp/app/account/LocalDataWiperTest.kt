package dev.fitnessapp.app.account

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import dev.fitnessapp.data.account.AccountMode
import dev.fitnessapp.data.account.AccountStore
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.db.entity.CalendarInstanceEntity
import dev.fitnessapp.data.db.entity.ChallengeDefinitionEntity
import dev.fitnessapp.data.db.entity.MuscleGoalEntity
import dev.fitnessapp.data.db.entity.ProfileEntity
import dev.fitnessapp.data.db.local.CrashLogEntity
import dev.fitnessapp.data.db.local.OutboxEntity
import dev.fitnessapp.data.device.DeviceIdentity
import dev.fitnessapp.data.repo.GoalRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant

/**
 * D155: the sign-out erase empties the phone, gives it a new device id and keeps the LWW clock; it is recorded so an
 * unfinished one is finished; and a phone without an account erases rows left on it before it gets one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LocalDataWiperTest {
    private val current = "https://current.supabase.co"
    private val uid = "0b0b0b0b-0000-4000-8000-000000000002"
    private val now = 1_795_000_000_000L
    private lateinit var app: Application
    private lateinit var db: FitnessDatabase
    private lateinit var store: AccountStore
    private lateinit var identity: DeviceIdentity
    private lateinit var deps: FakeDeps
    private lateinit var wiper: LocalDataWiper

    private inner class FakeDeps : LocalDataWiper.Deps {
        override val context: Context get() = app
        override val account: AccountStore get() = store
        override val device: DeviceIdentity get() = identity
        override val db: FitnessDatabase get() = this@LocalDataWiperTest.db
        var stops = 0
        var settingsForgotten = 0

        /** The next [forgetSettings] throws: the erase stops half-way, as if the app died there. */
        var failSettings = false

        override suspend fun stopAccountWork() {
            stops++
        }

        override fun forgetSettings() {
            if (failSettings) {
                failSettings = false
                error("storage failed")
            }
            settingsForgotten++
        }

        override suspend fun recalibrate() = Unit
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        for (name in listOf("account", "device_identity") + LocalDataWiper.ACCOUNT_PREFS) {
            app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        db = Room.inMemoryDatabaseBuilder(app, FitnessDatabase::class.java).allowMainThreadQueries().build()
        store = AccountStore(app, current)
        identity = DeviceIdentity(app)
        deps = FakeDeps()
        wiper = LocalDataWiper(deps)
    }

    @After
    fun tearDown() = db.close()

    private fun blocking(block: suspend () -> Unit): Unit = runBlocking { block() }

    private fun count(sql: String): Int = db.openHelper.readableDatabase.query(SimpleSQLiteQuery(sql)).use { c -> c.moveToFirst(); c.getInt(0) }

    private fun accountRows() = count("SELECT COUNT(*) FROM profiles") + count("SELECT COUNT(*) FROM muscle_goals") + count("SELECT COUNT(*) FROM outbox")

    private suspend fun seed(user: String) {
        db.profiles().upsert(ProfileEntity(id = user, user_id = user, client_updated_at = now, device_id = identity.deviceId(), app_version = "t"))
        db.muscleGoals().upsert(
            MuscleGoalEntity(
                id = GoalRepository.idOf(user, "quads"), user_id = user, client_updated_at = now, device_id = identity.deviceId(), app_version = "t",
                muscle_group_id = "quads", goal = "improve",
            ),
        )
        db.outbox().insertIgnore(OutboxEntity(table_name = "profiles", row_id = user, op = "upsert", enqueued_at_ms = now, next_attempt_at_ms = now))
    }

    private fun onboarding() = app.getSharedPreferences("onboarding", Context.MODE_PRIVATE)

    @Test
    fun `sign-out empties the phone, rotates the device id and keeps the clock`() = blocking {
        store.remember(uid, "n@b.c", current)
        seed(uid)
        onboarding().edit().putInt("step", 3).commit()
        val backups = File(app.filesDir, "db-backups").apply { mkdirs() }
        File(backups, "fitness-v11.db").writeText("old rows")
        val oldId = identity.deviceId()
        val issued = identity.nextClientTimestamp(Instant.ofEpochMilli(now)).toEpochMilli()

        wiper.wipe()

        accountRows() shouldBe 0
        onboarding().all.isEmpty() shouldBe true
        backups.exists() shouldBe false
        identity.deviceId() shouldNotBe oldId
        identity.isThisDevice(oldId) shouldBe true
        identity.lastIssuedMs() shouldBe issued
        store.mode() shouldBe AccountMode.NONE
        store.wipePending() shouldBe false
        deps.stops shouldBe 1
        deps.settingsForgotten shouldBe 1
    }

    @Test
    fun `an erase that stops half-way stays recorded, and running it again finishes it`() = blocking {
        store.remember(uid, "n@b.c", current)
        seed(uid)
        onboarding().edit().putInt("step", 3).commit()
        deps.failSettings = true

        shouldThrow<IllegalStateException> { wiper.wipe() }

        // The account is gone and the erase recorded; the per-account preferences went before the tables.
        store.wipePending() shouldBe true
        store.mode() shouldBe AccountMode.NONE
        onboarding().all.isEmpty() shouldBe true
        accountRows() shouldBe 3
        // Nothing can give the phone an account before the erase finishes.
        shouldThrow<IllegalStateException> { store.startLocal() }
        store.remember(uid, "n@b.c", current)
        store.userId() shouldBe null

        // The welcome screen's choices finish it first (the app start runs wipe() itself).
        wiper.clearLeftovers() shouldBe true
        accountRows() shouldBe 0
        store.wipePending() shouldBe false
        store.startLocal()
        store.mode() shouldBe AccountMode.LOCAL
    }

    @Test
    fun `a phone without an account and without account rows keeps what it has`() = blocking {
        // Rows written without an account: the bundled challenge definition, a crash record, the calendar cache.
        db.challengeDefinitions().upsert(
            ChallengeDefinitionEntity(
                id = "def-1", slug = "oap", version = "1.0.0", status = "published", schema_version = "1", engine_range = ">=1",
                title_en = "OAP", definition = "{}", jcs_sha256 = "0".repeat(64), source = "bundled",
            ),
        )
        db.crashes().insert(CrashLogEntity(at_ms = now, exception_class = "E", stack_sha256 = "0".repeat(64), top_frame = "f", app_version = "t"))
        db.calendarInstances().upsertAll(
            listOf(
                CalendarInstanceEntity(
                    instance_key = "k", series_key = "s", calendar_identity_sha256 = "c", calendar_id = 1, event_id = 1, begin_ms = now, end_ms = now,
                    title = "Gym", description = null, location = null, all_day = false, status = "confirmed", declined = false,
                    classified_kind = "gym", last_seen_ms = now,
                ),
            ),
        )
        val id = identity.deviceId()

        wiper.hasLeftovers() shouldBe false
        wiper.clearLeftovers() shouldBe false
        identity.deviceId() shouldBe id
        deps.stops shouldBe 0
        count("SELECT COUNT(*) FROM challenge_definitions") shouldBe 1
    }

    @Test
    fun `rows a late writer left after the erase are erased before the phone gets an account`() = blocking {
        val old = "0a0a0a0a-0000-4000-8000-000000000001"
        seed(old) // e.g. an estimation run that read the old id before the erase and committed after it
        onboarding().edit().putInt("step", 4).commit()
        val id = identity.deviceId()

        wiper.hasLeftovers() shouldBe true
        wiper.clearLeftovers() shouldBe true

        accountRows() shouldBe 0
        onboarding().all.isEmpty() shouldBe true
        identity.deviceId() shouldNotBe id
        deps.stops shouldBe 1
        wiper.clearLeftovers() shouldBe false
    }

    @Test
    fun `an outbox entry alone is a leftover`() = blocking {
        db.outbox().insertIgnore(OutboxEntity(table_name = "profiles", row_id = "p", op = "upsert", enqueued_at_ms = now, next_attempt_at_ms = now))
        wiper.hasLeftovers() shouldBe true
    }

    @Test
    fun `a phone with an account keeps its rows`() = blocking {
        val local = store.startLocal()
        seed(local)
        wiper.clearLeftovers() shouldBe false
        accountRows() shouldBe 3
    }
}
