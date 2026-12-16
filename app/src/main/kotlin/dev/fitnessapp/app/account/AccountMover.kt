package dev.fitnessapp.app.account

import dev.fitnessapp.app.AppContainer

/**
 * D153: moves the phone's rows (a local-only user's, or a moved account's) into the account that is signed in on
 * this build's server, then queues the upload.
 */
class AccountMover(private val c: AppContainer) {
    sealed interface Outcome {
        /** The rows now belong to the signed-in account and the upload has started. */
        data class Moved(val rows: Int, val rederived: Int) : Outcome

        /** The signed-in account already has fitness data on the server: nothing moved, the auth session is signed out. */
        data object AccountHasData : Outcome

        /** The server check failed (offline, server error); nothing moved, the auth session stays for a retry. */
        data class Failed(val errorClass: String) : Outcome
    }

    /**
     * Call right after a sign-in or sign-up on [AppContainer.serverUrl] while [dev.fitnessapp.data.account.AccountStore.mode]
     * is `LOCAL`, or `SERVER` with a moved server. Checks the server for fitness data, records the move, rewrites the
     * rows, completes the move in the account store, queues every row and requests a sync.
     */
    suspend fun moveIntoSignedInAccount(): Outcome = TODO("D153: account worker")

    /** Finishes a move recorded before the app died (D153). Call at app start before any write. */
    suspend fun resumePending(): Unit = TODO("D153: account worker")
}
