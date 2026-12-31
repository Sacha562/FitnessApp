package dev.fitnessapp.data.remote

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The sign-in behind the app's requests: used by the sync and by the requests about friends and visits. */
internal class AuthSession(private val client: SupabaseClient) {
    fun userId(): String? = client.auth.currentUserOrNull()?.id

    /**
     * Waits until the stored session has been loaded (bounded). Code that cold-starts the process runs before the auth
     * plugin has read its session from storage; without this wait it would see "signed out".
     */
    suspend fun awaitLoaded() {
        withTimeoutOrNull(LOAD_TIMEOUT_MS) { client.auth.sessionStatus.first { it !is SessionStatus.Initializing } }
    }

    /** The session exists but its refresh is failing (offline with an expired token), or it is still loading. */
    fun refreshPending(): Boolean = client.auth.sessionStatus.value.let {
        it is SessionStatus.RefreshFailure || it is SessionStatus.Initializing
    }

    /** Refreshes the session after a 401 (ANDROID 9.5); false when that did not work. */
    suspend fun refresh(): Boolean = try {
        client.auth.refreshCurrentSession()
        true
    } catch (e: RestException) {
        false
    } catch (e: HttpRequestException) {
        false
    } catch (e: java.io.IOException) {
        false
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalStateException) {
        false // the session went away in the meantime
    }

    private companion object {
        /** Loading the session from storage took ~0.9 s on the phone; past this the caller retries. */
        const val LOAD_TIMEOUT_MS = 10_000L
    }
}
