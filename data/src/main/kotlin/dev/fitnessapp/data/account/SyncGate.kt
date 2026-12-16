package dev.fitnessapp.data.account

/**
 * The two sync predicates of the app (D152, D155; ANDROID 9.9), read per call.
 *
 * - [queuesUploads]: the build syncs at all ([enabled], false in the sandbox, F27) and the phone holds a `SERVER`
 *   account on [serverUrl] (not local-only, not moved). The outbox writer uses it, so a change made while the account
 *   is signed out is still queued and uploads once the same account signs in again.
 * - [syncActive]: [queuesUploads] and the account is not signed out. The sync scheduler, the sync engine, the app
 *   start's cancel of earlier work and the daily N-SYNC notice use it, so nothing reaches the server while signed out.
 */
class SyncGate(private val enabled: Boolean, private val account: AccountStore, private val serverUrl: String) {
    fun queuesUploads(): Boolean = enabled && account.syncsWith(serverUrl)

    fun syncActive(): Boolean = queuesUploads() && !account.signedOut()
}
