package dev.fitnessapp.app.account

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import dev.fitnessapp.data.account.AccountAdoption
import dev.fitnessapp.data.account.AccountMode
import dev.fitnessapp.data.account.AccountStore
import dev.fitnessapp.data.account.PendingAdoption
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.db.entity.MuscleGoalEntity
import dev.fitnessapp.data.db.entity.ProfileEntity
import dev.fitnessapp.data.remote.AccessCheck
import dev.fitnessapp.data.repo.GoalRepository
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** D153: when the move into a signed-in account runs, is refused or fails, and how a recorded move resumes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AccountMoverTest {
    private val legacy = "https://legacy.supabase.co"
    private val current = "https://current.supabase.co"
    private val new = "0b0b0b0b-0000-4000-8000-000000000002"
    private val now = 1_795_000_000_000L
    private lateinit var db: FitnessDatabase
    private lateinit var store: AccountStore
    private lateinit var deps: FakeDeps
    private lateinit var mover: AccountMover

    private inner class FakeDeps : AccountMover.Deps {
        override val account: AccountStore get() = store
        override val serverUrl: String = current
        override val adoption = AccountAdoption(db) { now }
        var user: AccountMover.SignedInUser? = AccountMover.SignedInUser(new, "n@b.c")
        var access: AccessCheck.Result = AccessCheck.Result.Allowed
        var profile: () -> Boolean = { false }
        var signedOut = 0
        val adopted = ArrayList<Pair<String, AccountAdoption.Result>>()
        var syncs = 0

        override suspend fun signedInUser() = user
        override suspend fun accessCheck() = access
        override suspend fun hasOwnProfile(userId: String) = profile()
        override suspend fun signOutLocal() {
            signedOut++
        }

        override suspend fun recordAdopted(fromMode: String, result: AccountAdoption.Result) {
            adopted += fromMode to result
        }

        override fun startSync() {
            syncs++
        }
    }

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences("account", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(app, FitnessDatabase::class.java).allowMainThreadQueries().build()
        store = AccountStore(app, legacy)
        deps = FakeDeps()
        mover = AccountMover(deps)
    }

    @After
    fun tearDown() = db.close()

    private fun blocking(block: suspend () -> Unit): Unit = runBlocking { block() }

    private fun count(sql: String, vararg args: Any?): Int =
        db.openHelper.readableDatabase.query(SimpleSQLiteQuery(sql, args)).use { c -> c.moveToFirst(); c.getInt(0) }

    private suspend fun seed(user: String) {
        db.profiles().upsert(ProfileEntity(id = user, user_id = user, client_updated_at = now, device_id = "d", app_version = "t"))
        db.muscleGoals().upsert(
            MuscleGoalEntity(id = GoalRepository.idOf(user, "quads"), user_id = user, client_updated_at = now, device_id = "d", app_version = "t", muscle_group_id = "quads", goal = "improve"),
        )
    }

    private fun rowsOf(user: String) = count("SELECT COUNT(*) FROM profiles WHERE user_id = ?", user) + count("SELECT COUNT(*) FROM muscle_goals WHERE user_id = ?", user)

    @Test
    fun `a local phone moves into a new account and starts syncing`() = blocking {
        val local = store.startLocal()
        seed(local)

        mover.moveIntoSignedInAccount() shouldBe AccountMover.Outcome.Moved(rows = 2, rederived = 2)

        store.mode() shouldBe AccountMode.SERVER
        store.userId() shouldBe new
        store.email() shouldBe "n@b.c"
        store.syncsWith(current) shouldBe true
        store.pendingAdoption().shouldBeNull()
        store.sweepFrom() shouldBe local // the next start sweeps late writes
        rowsOf(local) shouldBe 0
        rowsOf(new) shouldBe 2
        count("SELECT COUNT(*) FROM outbox") shouldBe 2
        deps.adopted.map { it.first } shouldBe listOf("local")
        deps.syncs shouldBe 1
        deps.signedOut shouldBe 0
    }

    @Test
    fun `a moved account moves into the account on the new server`() = blocking {
        store.remember("0a0a0a0a-0000-4000-8000-000000000001", "a@b.c", legacy)
        seed("0a0a0a0a-0000-4000-8000-000000000001")

        (mover.moveIntoSignedInAccount() is AccountMover.Outcome.Moved) shouldBe true

        store.serverUrl() shouldBe current
        store.userId() shouldBe new
        deps.adopted.map { it.first } shouldBe listOf("moved")
    }

    @Test
    fun `a moved account that signed out (D155) still moves, and the new account is signed in`() = blocking {
        store.remember("0a0a0a0a-0000-4000-8000-000000000001", "a@b.c", legacy)
        store.markSignedOut()
        seed("0a0a0a0a-0000-4000-8000-000000000001")

        (mover.moveIntoSignedInAccount() is AccountMover.Outcome.Moved) shouldBe true

        store.userId() shouldBe new
        store.syncsWith(current) shouldBe true
        store.signedOut() shouldBe false
        deps.adopted.map { it.first } shouldBe listOf("moved")
        deps.syncs shouldBe 1
    }

    @Test
    fun `an account with fitness data is refused and signed out, the phone stays as it was`() = blocking {
        val local = store.startLocal()
        seed(local)
        deps.profile = { true }

        mover.moveIntoSignedInAccount() shouldBe AccountMover.Outcome.AccountHasData

        deps.signedOut shouldBe 1
        store.mode() shouldBe AccountMode.LOCAL
        store.userId() shouldBe local
        store.pendingAdoption().shouldBeNull()
        rowsOf(local) shouldBe 2
        count("SELECT COUNT(*) FROM outbox") shouldBe 0
        deps.adopted.shouldBeEmpty()
        deps.syncs shouldBe 0
    }

    @Test
    fun `a failed server check moves nothing and keeps the sign-in for a retry`() = blocking {
        val local = store.startLocal()
        seed(local)
        val cases = listOf(
            AccessCheck.Result.NotAllowed to "not_allowed",
            AccessCheck.Result.SchemaNotExposed to "schema_not_exposed",
            AccessCheck.Result.Failed("network") to "network",
        )
        for ((result, code) in cases) {
            deps.access = result
            mover.moveIntoSignedInAccount() shouldBe AccountMover.Outcome.Failed(code)
        }
        deps.access = AccessCheck.Result.Allowed
        deps.profile = { throw IOException("offline") }
        mover.moveIntoSignedInAccount() shouldBe AccountMover.Outcome.Failed("IOException")

        deps.signedOut shouldBe 0
        store.userId() shouldBe local
        store.pendingAdoption().shouldBeNull()
        rowsOf(local) shouldBe 2

        // The retry succeeds once the server answers.
        deps.profile = { false }
        (mover.moveIntoSignedInAccount() is AccountMover.Outcome.Moved) shouldBe true
    }

    @Test
    fun `the preconditions name what is missing`() = blocking {
        mover.moveIntoSignedInAccount() shouldBe AccountMover.Outcome.Failed("no_account")
        store.remember("0a0a0a0a-0000-4000-8000-000000000001", null, current)
        mover.moveIntoSignedInAccount() shouldBe AccountMover.Outcome.Failed("not_movable")
        store.forget()
        val local = store.startLocal()
        deps.user = null
        mover.moveIntoSignedInAccount() shouldBe AccountMover.Outcome.Failed("not_signed_in")
        deps.user = AccountMover.SignedInUser(local, null)
        mover.moveIntoSignedInAccount() shouldBe AccountMover.Outcome.Failed("same_user")
        store.mode() shouldBe AccountMode.LOCAL
    }

    @Test
    fun `a transaction that fails drops the recorded move`() = blocking {
        val local = store.startLocal()
        seed(local)
        db.close()
        (mover.moveIntoSignedInAccount() is AccountMover.Outcome.Failed) shouldBe true
        store.pendingAdoption().shouldBeNull()
        store.userId() shouldBe local
        store.mode() shouldBe AccountMode.LOCAL
        deps.syncs shouldBe 0
    }

    @Test
    fun `a move recorded before the app died is finished at the next start`() = blocking {
        val local = store.startLocal()
        seed(local)
        store.beginAdoption(new, "n@b.c", current) // the process died here
        store.pendingAdoption() shouldBe PendingAdoption(local, new, "n@b.c", current)

        mover.resumePending()

        store.pendingAdoption().shouldBeNull()
        store.userId() shouldBe new
        store.mode() shouldBe AccountMode.SERVER
        rowsOf(local) shouldBe 0
        rowsOf(new) shouldBe 2
        count("SELECT COUNT(*) FROM outbox") shouldBe 2
        deps.adopted.map { it.first } shouldBe listOf("local")
        deps.syncs shouldBe 1
        // At start no writer can still hold the old id: the sweep is done at once.
        store.sweepFrom().shouldBeNull()

        // Nothing recorded: nothing happens.
        mover.resumePending()
        deps.syncs shouldBe 1
        deps.adopted.size shouldBe 1
    }

    @Test
    fun `a late write with the old id after a move is swept at the next start`() = blocking {
        val local = store.startLocal()
        seed(local)
        (mover.moveIntoSignedInAccount() is AccountMover.Outcome.Moved) shouldBe true
        store.sweepFrom() shouldBe local

        // A writer that read the old id before the switch commits afterwards.
        db.muscleGoals().upsert(
            MuscleGoalEntity(id = GoalRepository.idOf(local, "calves"), user_id = local, client_updated_at = now + 1, device_id = "d", app_version = "t", muscle_group_id = "calves", goal = "maintain"),
        )

        mover.resumePending()

        count("SELECT COUNT(*) FROM muscle_goals WHERE user_id = ?", local) shouldBe 0
        count("SELECT COUNT(*) FROM muscle_goals WHERE id = ?", GoalRepository.idOf(new, "calves")) shouldBe 1
        count("SELECT COUNT(*) FROM outbox WHERE table_name = 'muscle_goals'") shouldBe 2
        store.sweepFrom().shouldBeNull()
        store.userId() shouldBe new
        deps.adopted.size shouldBe 1
    }
}
