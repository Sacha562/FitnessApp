package dev.fitnessapp.data.account

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * D152/D153/D155: account modes, the server an account belongs to, the lifecycle of a move and the sign-out that keeps
 * the account (DATA_MODEL 11.2, 11.10, 11.14).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccountStoreTest {
    private val legacy = "https://legacy.supabase.co"
    private val current = "https://current.supabase.co"
    private val old = "0a0a0a0a-0000-4000-8000-000000000001"
    private val new = "0b0b0b0b-0000-4000-8000-000000000002"
    private lateinit var app: Context
    private lateinit var store: AccountStore

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("account", Context.MODE_PRIVATE).edit().clear().commit()
        store = AccountStore(app, legacy)
    }

    @Test
    fun `a new install has no account and syncs with nothing`() {
        store.mode() shouldBe AccountMode.NONE
        store.userId().shouldBeNull()
        store.serverUrl().shouldBeNull()
        store.syncsWith(current) shouldBe false
        store.serverMoved(current) shouldBe false
    }

    @Test
    fun `an install from before D152 is a server account on the legacy server`() {
        // What the old app stored: a user id and an email, no mode and no URL.
        app.getSharedPreferences("account", Context.MODE_PRIVATE).edit().putString("user_id", old).putString("email", "a@b.c").commit()
        store.mode() shouldBe AccountMode.SERVER
        store.serverUrl() shouldBe legacy
        store.syncsWith(legacy) shouldBe true
        store.syncsWith("$legacy/") shouldBe true
        store.syncsWith("HTTPS://LEGACY.supabase.co") shouldBe true
        store.serverMoved(legacy) shouldBe false
        // A build that points at another server: the account moved and does not sync until its data moves (D153).
        store.syncsWith(current) shouldBe false
        store.serverMoved(current) shouldBe true
    }

    @Test
    fun `remember stores a server account on the given server`() {
        store.remember(new, "n@b.c", "$current/")
        store.mode() shouldBe AccountMode.SERVER
        store.userId() shouldBe new
        store.email() shouldBe "n@b.c"
        store.serverUrl() shouldBe current
        store.syncsWith(current) shouldBe true
        store.isLocal() shouldBe false
    }

    @Test
    fun `use without an account starts a fresh local id that never syncs`() {
        store.remember(old, "a@b.c", current)
        val id = store.startLocal()
        store.userId() shouldBe id
        id shouldNotBe old
        store.mode() shouldBe AccountMode.LOCAL
        store.isLocal() shouldBe true
        store.email().shouldBeNull()
        store.serverUrl().shouldBeNull()
        store.syncsWith(current) shouldBe false
        store.serverMoved(current) shouldBe false
        store.startLocal() shouldNotBe id
    }

    @Test
    fun `remember does not switch a phone whose rows must move first`() {
        val local = store.startLocal()
        store.remember(new, "n@b.c", current)
        store.userId() shouldBe local
        store.mode() shouldBe AccountMode.LOCAL

        store.forget()
        store.remember(old, "a@b.c", legacy)
        store.remember(new, "n@b.c", current) // moved server, another id: the move does this
        store.userId() shouldBe old
        store.serverUrl() shouldBe legacy
        store.remember(old, "a@b.c", current) // the same id on the new server is no move
        store.serverUrl() shouldBe current
    }

    @Test
    fun `a move is recorded, completed into the new account and leaves a sweep`() {
        val local = store.startLocal()
        store.beginAdoption(new, "n@b.c", current)
        // Until the rows have moved, the phone still writes with the old id and does not sync.
        store.pendingAdoption() shouldBe PendingAdoption(local, new, "n@b.c", current)
        store.userId() shouldBe local
        store.mode() shouldBe AccountMode.LOCAL
        store.syncsWith(current) shouldBe false
        store.sweepFrom().shouldBeNull()

        store.completeAdoption()
        store.pendingAdoption().shouldBeNull()
        store.userId() shouldBe new
        store.email() shouldBe "n@b.c"
        store.mode() shouldBe AccountMode.SERVER
        store.syncsWith(current) shouldBe true
        store.sweepFrom() shouldBe local

        store.clearSweep()
        store.sweepFrom().shouldBeNull()
        store.completeAdoption() // nothing pending: no change
        store.userId() shouldBe new
    }

    @Test
    fun `a moved account's move ends on the new server`() {
        store.remember(old, "a@b.c", legacy)
        store.beginAdoption(new, "n@b.c", current)
        store.serverMoved(current) shouldBe true
        store.completeAdoption()
        store.serverMoved(current) shouldBe false
        store.syncsWith(current) shouldBe true
        store.sweepFrom() shouldBe old
    }

    @Test
    fun `a cancelled move leaves the phone as it was`() {
        val local = store.startLocal()
        store.beginAdoption(new, null, current)
        store.cancelAdoption()
        store.pendingAdoption().shouldBeNull()
        store.userId() shouldBe local
        store.mode() shouldBe AccountMode.LOCAL
        store.sweepFrom().shouldBeNull()
    }

    @Test
    fun `forget clears the account, a pending move and a sweep`() {
        store.startLocal()
        store.beginAdoption(new, null, current)
        store.completeAdoption()
        store.sweepFrom().shouldNotBeNull()
        store.forget()
        store.mode() shouldBe AccountMode.NONE
        store.userId().shouldBeNull()
        store.pendingAdoption().shouldBeNull()
        store.sweepFrom().shouldBeNull()
    }

    @Test
    fun `an erase forgets the account and stays recorded until it ends`() {
        store.remember(new, "n@b.c", current)
        store.beginWipe()
        store.wipePending() shouldBe true
        store.mode() shouldBe AccountMode.NONE
        store.userId().shouldBeNull()
        store.syncsWith(current) shouldBe false
        // Survives a process death (a new store over the same preferences).
        AccountStore(app, legacy).wipePending() shouldBe true

        store.endWipe()
        store.wipePending() shouldBe false
        store.mode() shouldBe AccountMode.NONE
    }

    @Test
    fun `no account can start while an erase is pending`() {
        store.beginWipe()
        shouldThrow<IllegalStateException> { store.startLocal() }
        store.remember(new, "n@b.c", current)
        store.mode() shouldBe AccountMode.NONE
        store.userId().shouldBeNull()
        // forget() (the auth sign-out's) keeps the record; only the erase itself ends it.
        store.forget()
        store.wipePending() shouldBe true
        store.endWipe()
        store.startLocal()
        store.mode() shouldBe AccountMode.LOCAL
    }

    @Test
    fun `beginning an erase also drops a recorded move and a sweep`() {
        store.startLocal()
        store.beginAdoption(new, null, current)
        store.completeAdoption()
        store.beginAdoption("0c0c0c0c-0000-4000-8000-000000000003", null, current)
        store.beginWipe()
        store.pendingAdoption().shouldBeNull()
        store.sweepFrom().shouldBeNull()
    }

    @Test
    fun `only a local-only or moved account needs a move`() {
        store.needsMove(current) shouldBe false
        store.startLocal()
        store.needsMove(current) shouldBe true
        store.forget()
        store.remember(old, "a@b.c", legacy)
        store.needsMove(current) shouldBe true
        // An account on the build's server needs no move, whether or not the build syncs (the sandbox does not, F27).
        store.needsMove(legacy) shouldBe false
    }

    @Test
    fun `sign-out keeps the account and its server and sets the flag`() {
        store.remember(old, "a@b.c", current)
        store.signedOut() shouldBe false
        store.markSignedOut()
        store.signedOut() shouldBe true
        store.mode() shouldBe AccountMode.SERVER
        store.userId() shouldBe old
        store.email() shouldBe "a@b.c"
        store.serverUrl() shouldBe current
        // The rows still belong to an account on this server (they queue); the flag stops the sync itself (SyncGate).
        store.syncsWith(current) shouldBe true
        // Survives a process death.
        AccountStore(app, legacy).signedOut() shouldBe true
    }

    @Test
    fun `only a server account can sign out`() {
        store.markSignedOut()
        store.signedOut() shouldBe false
        store.mode() shouldBe AccountMode.NONE
        store.startLocal()
        store.markSignedOut()
        store.signedOut() shouldBe false
        store.mode() shouldBe AccountMode.LOCAL
    }

    @Test
    fun `the same account signing in again clears the sign-out`() {
        store.remember(old, "a@b.c", current)
        store.markSignedOut()
        // Same id, email and server: before D155 this returned early; now it must clear the flag.
        store.remember(old, "a@b.c", current)
        store.signedOut() shouldBe false
        store.userId() shouldBe old
        store.syncsWith(current) shouldBe true
    }

    @Test
    fun `another account cannot take a signed-in phone either, only a phone without an account`() {
        store.remember(old, "a@b.c", current)
        store.remember(new, "n@b.c", current) // e.g. a D94 sign-in with another account that died half-way
        store.userId() shouldBe old
        store.email() shouldBe "a@b.c"
        store.forget()
        store.remember(new, "n@b.c", current)
        store.userId() shouldBe new
    }

    @Test
    fun `another account cannot take a signed-out phone without the erase`() {
        store.remember(old, "a@b.c", current)
        store.markSignedOut()
        store.remember(new, "n@b.c", current)
        store.userId() shouldBe old
        store.email() shouldBe "a@b.c"
        store.signedOut() shouldBe true

        // The erase forgets the account with the flag; then the other account is remembered, signed in.
        store.beginWipe()
        store.signedOut() shouldBe false
        store.endWipe()
        store.remember(new, "n@b.c", current)
        store.userId() shouldBe new
        store.signedOut() shouldBe false
    }

    @Test
    fun `forget drops the sign-out`() {
        store.remember(old, "a@b.c", current)
        store.markSignedOut()
        store.forget()
        store.signedOut() shouldBe false
        store.remember(new, "n@b.c", current)
        store.userId() shouldBe new
        store.signedOut() shouldBe false
    }

    @Test
    fun `a moved account that signed out can still move, and the move signs it in`() {
        store.remember(old, "a@b.c", legacy)
        store.markSignedOut()
        store.signedOut() shouldBe true
        store.needsMove(current) shouldBe true
        store.serverMoved(current) shouldBe true
        store.beginAdoption(new, "n@b.c", current)
        store.completeAdoption()
        store.userId() shouldBe new
        store.syncsWith(current) shouldBe true
        store.signedOut() shouldBe false
    }

    @Test
    fun `the state survives a new store over the same preferences`() {
        val local = store.startLocal()
        store.beginAdoption(new, "n@b.c", current)
        val again = AccountStore(app, legacy)
        again.pendingAdoption() shouldBe PendingAdoption(local, new, "n@b.c", current)
        again.mode() shouldBe AccountMode.LOCAL
    }
}
