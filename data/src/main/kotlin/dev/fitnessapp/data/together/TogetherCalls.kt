package dev.fitnessapp.data.together

import dev.fitnessapp.data.remote.AuthSession
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.exception.TokenExpiredException
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerializationException

/** Why a request about friends or a visit did not work (DATA_MODEL 9.10.2). */
sealed interface TogetherFailure {
    /** The server refused this step; [code] is its word for it, such as `too_many_codes` or `terms_changed`. */
    data class Refused(val code: String) : TogetherFailure

    /** No answer from the server. */
    data object Offline : TogetherFailure

    /** Nobody is signed in, or the sign-in is no longer valid. */
    data object SignedOut : TogetherFailure

    /** The server does not have these tables: it is older than this app. */
    data object OldServer : TogetherFailure

    /** Anything else; [what] is a code or class name for the log, never a row. */
    data class Other(val what: String) : TogetherFailure
}

class TogetherException(val failure: TogetherFailure, cause: Throwable? = null) : Exception(failure.toString(), cause)

/**
 * One request to the tables of two people (class PAIR, DATA_MODEL 6.1): it needs a sign-in, is never queued, and every
 * way it can fail becomes a [TogetherFailure]. The client is made by the first request: a phone that only reads its own copy,
 * or that has no account at all, never needs one.
 */
internal class TogetherCalls(client: () -> SupabaseClient) {
    private val client by lazy(client)
    private val session by lazy { AuthSession(this.client) }

    fun userId(): String? = session.userId()

    /** Runs [block] with the id of the signed-in account; once more after a refresh when the server says 401. */
    suspend fun <T> call(block: suspend SupabaseClient.(me: String) -> T): T {
        session.awaitLoaded()
        val me = session.userId() ?: throw TogetherException(signedOutOrOffline())
        return try {
            attempt(me, block)
        } catch (e: TogetherException) {
            if (e.failure != TogetherFailure.SignedOut) throw e
            if (!session.refresh()) throw TogetherException(signedOutOrOffline(), e)
            attempt(me, block)
        }
    }

    /** An expired sign-in that cannot be renewed for want of a connection is not a sign-out. */
    private fun signedOutOrOffline(): TogetherFailure = if (session.refreshPending()) TogetherFailure.Offline else TogetherFailure.SignedOut

    private suspend fun <T> attempt(me: String, block: suspend SupabaseClient.(me: String) -> T): T = try {
        client.block(me)
    } catch (e: TogetherException) {
        throw e
    } catch (e: PostgrestRestException) {
        throw TogetherException(failure(e.statusCode, e.code, e.error), e)
    } catch (e: RestException) {
        throw TogetherException(failure(e.statusCode, null, e.error), e)
    } catch (e: HttpRequestException) {
        throw TogetherException(TogetherFailure.Offline, e)
    } catch (e: java.io.IOException) {
        throw TogetherException(TogetherFailure.Offline, e)
    } catch (e: TokenExpiredException) {
        // The library could not renew the sign-in before the request. It says so as well when the request itself was cancelled.
        currentCoroutineContext().ensureActive()
        throw TogetherException(if (session.userId() == null) signedOutOrOffline() else TogetherFailure.Offline, e)
    } catch (e: CancellationException) {
        throw e
    } catch (e: SerializationException) {
        throw TogetherException(TogetherFailure.Other("unreadable"), e)
    } catch (e: Exception) {
        throw TogetherException(TogetherFailure.Other(e.javaClass.simpleName), e)
    }

    companion object {
        /** A step the server refuses raises SQLSTATE `PTxxx` with its word as the message (DATA_MODEL 9.10.2). */
        internal fun failure(status: Int, code: String?, message: String?): TogetherFailure = when {
            code != null && code.startsWith("PT") -> TogetherFailure.Refused(message.orEmpty())
            code in NO_TABLE -> TogetherFailure.OldServer
            status == 401 -> TogetherFailure.SignedOut
            else -> TogetherFailure.Other(code ?: "http_$status")
        }

        /** The table is unknown to PostgREST, unknown to Postgres, or its schema is not exposed. */
        private val NO_TABLE = setOf("PGRST205", "42P01", "PGRST106")
    }
}
