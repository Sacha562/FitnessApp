package dev.fitnessapp.app.account

import androidx.room.withTransaction
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.data.account.AccountAdoption
import dev.fitnessapp.data.account.AccountMode
import dev.fitnessapp.data.account.AccountStore
import dev.fitnessapp.data.remote.AccessCheck
import dev.fitnessapp.data.telemetry.EventDraft
import io.github.jan.supabase.auth.SignOutScope
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive

/**
 * D153: moves the phone's rows (a local-only user's, or a moved account's) into the account that is signed in on
 * this build's server, then queues the upload (DATA_MODEL 11.14).
 *
 * **No row with the wrong user id.** Until the move completes, every write still uses the old id (the account store
 * says so) and queues nothing (the phone does not sync yet). The move itself is one Room transaction, and Room runs
 * one write transaction at a time, so a write that commits before it is moved by it. [AccountStore.completeAdoption]
 * follows the commit at once; from then on every write reads the new id. What is left is a writer that read the old
 * id before the completion and commits after the transaction: the rest timer's alarm, the idle watcher, the daily
 * maintenance, a calendar refresh, an estimation run or a telemetry event of another coroutine. Two sweeps catch it:
 * the move runs [AccountAdoption.adopt] again right after the completion (a writer that waited for the transaction's
 * lock has committed by then), and the account store keeps the old id ([AccountStore.sweepFrom]) so the next app
 * start runs it once more in [resumePending], before any other write of that process, when no writer can still hold
 * the old id. A swept row is queued with everything else (the sweep queues every row again). The steps from the
 * recorded move to its completion run non-cancellable, so leaving the screen cannot stop them half-way.
 */
class AccountMover internal constructor(private val d: Deps) {
    constructor(c: AppContainer) : this(ContainerDeps(c))

    sealed interface Outcome {
        /** The rows now belong to the signed-in account and the upload has started. */
        data class Moved(val rows: Int, val rederived: Int) : Outcome

        /** The signed-in account already has fitness data on the server: nothing moved, the auth session is signed out. */
        data object AccountHasData : Outcome

        /** The server check failed (offline, server error); nothing moved, the auth session stays for a retry. */
        data class Failed(val errorClass: String) : Outcome
    }

    /** What the move needs from the app; [ContainerDeps] in the app, fakes in tests. */
    internal interface Deps {
        val account: AccountStore
        val serverUrl: String
        val adoption: AccountAdoption

        /** The user the auth client holds for [serverUrl], or null. */
        suspend fun signedInUser(): SignedInUser?

        suspend fun accessCheck(): AccessCheck.Result

        /** Throws when the server gives no answer. */
        suspend fun hasOwnProfile(userId: String): Boolean

        suspend fun signOutLocal()

        /** `account_adopted {from_mode, rows, rederived}`, written after the completion (new id, queued). */
        suspend fun recordAdopted(fromMode: String, result: AccountAdoption.Result)

        /** The periodic sync and an immediate run. */
        fun startSync()
    }

    internal data class SignedInUser(val id: String, val email: String?)

    private val mutex = Mutex()

    /**
     * Call right after a sign-in or sign-up on [AppContainer.serverUrl] while [dev.fitnessapp.data.account.AccountStore.mode]
     * is `LOCAL`, or `SERVER` with a moved server. Checks the server for fitness data, records the move, rewrites the
     * rows, completes the move in the account store, queues every row and requests a sync.
     *
     * Do not call [AccountStore.remember] for the new account before this: the move reads the old id from the store.
     * [Outcome.Failed] codes besides the access check's: `no_account` (nothing to move), `not_movable` (the account
     * already syncs with this server), `not_signed_in` (no auth user), `same_user` (the auth client still holds the
     * old account, e.g. a stale session of the old server), or the class of the exception that stopped the check or the
     * transaction (nothing moved then either).
     */
    suspend fun moveIntoSignedInAccount(): Outcome = mutex.withLock {
        val account = d.account
        val from = account.userId() ?: return@withLock Outcome.Failed("no_account")
        val fromMode = when {
            account.mode() == AccountMode.LOCAL -> FROM_LOCAL
            account.serverMoved(d.serverUrl) -> FROM_MOVED
            else -> return@withLock Outcome.Failed("not_movable")
        }
        val user = d.signedInUser() ?: return@withLock Outcome.Failed("not_signed_in")
        if (user.id == from) return@withLock Outcome.Failed("same_user")
        when (val r = d.accessCheck()) {
            AccessCheck.Result.Allowed -> Unit
            AccessCheck.Result.NotAllowed -> return@withLock Outcome.Failed("not_allowed")
            AccessCheck.Result.SchemaNotExposed -> return@withLock Outcome.Failed("schema_not_exposed")
            is AccessCheck.Result.Failed -> return@withLock Outcome.Failed(r.errorClass)
        }
        val hasData = try {
            d.hasOwnProfile(user.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withLock Outcome.Failed(errorClass(e))
        }
        if (hasData) {
            // D153: an account with fitness data is refused; the phone stays as it was.
            runCatching { d.signOutLocal() }
            return@withLock Outcome.AccountHasData
        }
        withContext(NonCancellable) {
            account.beginAdoption(user.id, user.email, d.serverUrl)
            val result = try {
                d.adoption.adopt(from, user.id)
            } catch (e: Exception) {
                // The transaction rolled back: nothing moved, the phone stays as it was.
                account.cancelAdoption()
                return@withContext Outcome.Failed(errorClass(e))
            }
            finish(fromMode, from, user.id, result)
            Outcome.Moved(result.rowsMoved, result.idsRederived)
        }
    }

    /**
     * Finishes a move recorded before the app died (D153), and sweeps the rows a late writer wrote with the old id
     * after a finished move. Call at app start before any write. A failing transaction leaves the move recorded for
     * the next start; nothing else changes.
     */
    suspend fun resumePending(): Unit = mutex.withLock {
        withContext(NonCancellable) {
            val account = d.account
            account.pendingAdoption()?.let { p ->
                val fromMode = if (account.mode() == AccountMode.LOCAL) FROM_LOCAL else FROM_MOVED
                val result = d.adoption.adopt(p.fromUserId, p.toUserId)
                finish(fromMode, p.fromUserId, p.toUserId, result)
            }
            val from = account.sweepFrom()
            val to = account.userId()
            if (from != null && to != null) {
                d.adoption.adopt(from, to)
                // This process has written nothing before this point, so no writer can still hold the old id.
                account.clearSweep()
            }
        }
    }

    private suspend fun finish(fromMode: String, from: String, to: String, result: AccountAdoption.Result) {
        d.account.completeAdoption()
        // A writer that read the old id before the completion and waited for the transaction has committed by now.
        runCatching { d.adoption.adopt(from, to) }
        runCatching { d.recordAdopted(fromMode, result) }
        runCatching { d.startSync() }
    }

    private fun errorClass(e: Throwable): String = e::class.simpleName ?: "unknown"

    private class ContainerDeps(private val c: AppContainer) : Deps {
        override val account: AccountStore get() = c.account
        override val serverUrl: String get() = c.serverUrl
        override val adoption: AccountAdoption by lazy { AccountAdoption(c.db) { c.clock.now().toEpochMilli() } }

        override suspend fun signedInUser(): SignedInUser? {
            runCatching { c.supabase.auth.awaitInitialization() }
            return c.supabase.auth.currentUserOrNull()?.let { SignedInUser(it.id, it.email) }
        }

        override suspend fun accessCheck(): AccessCheck.Result = c.accessCheck.run()

        override suspend fun hasOwnProfile(userId: String): Boolean = c.accessCheck.hasOwnProfile(userId)

        override suspend fun signOutLocal() = c.supabase.auth.signOut(SignOutScope.LOCAL)

        override suspend fun recordAdopted(fromMode: String, result: AccountAdoption.Result) {
            c.db.withTransaction {
                c.telemetry.write(
                    EventDraft(
                        type = "account_adopted", entityType = "none",
                        payload = mapOf(
                            "from_mode" to JsonPrimitive(fromMode), "rows" to JsonPrimitive(result.rowsMoved),
                            "rederived" to JsonPrimitive(result.idsRederived),
                        ),
                    ),
                )
            }
        }

        override fun startSync() {
            c.syncScheduler.ensurePeriodic()
            c.syncScheduler.request(trigger = "account_adopted", immediate = true)
        }
    }

    private companion object {
        const val FROM_LOCAL = "local"
        const val FROM_MOVED = "moved"
    }
}
