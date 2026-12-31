package dev.fitnessapp.data.remote

import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ProcessLifecycleOwner
import dev.fitnessapp.data.sync.PostgrestSyncRemote
import dev.fitnessapp.data.sync.SyncRemoteException
import dev.fitnessapp.data.together.PostgrestFriendsRemote
import dev.fitnessapp.data.together.TogetherException
import dev.fitnessapp.data.together.TogetherFailure
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.ServerSocket

/** The sign-in behind the app's requests (ANDROID.md 10.1): that it lasts, and what a request says when it cannot be renewed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SignInTest {
    private val stored = MemorySessionManager()

    /** Nobody listens there any more: a phone without a connection. */
    private val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }

    /** The app's own client, except for where it keeps the session. */
    private val client by lazy {
        SupabaseFactory.create("http://127.0.0.1:$port", "sb_publishable_test") {
            sessionManager = stored
            codeVerifierCache = MemoryCodeVerifierCache()
        }
    }

    @After
    fun close() = runBlocking { client.close() }

    private fun session(expiresIn: Long) = UserSession("robins-sign-in", "robins-refresh", expiresIn = expiresIn, tokenType = "bearer", user = UserInfo(aud = "authenticated", id = ME))

    @Test
    fun `it is still there while no screen of the app is open`(): Unit = runBlocking {
        stored.saveSession(session(3600))
        val session = AuthSession(client)
        session.awaitLoaded()
        session.userId() shouldBe ME

        val app = ProcessLifecycleOwner.get().lifecycle as LifecycleRegistry
        // The library registers for the app's screens after it has read the session, when it does so at all.
        withTimeoutOrNull(1_000) {
            while (app.observerCount == 0) {
                shadowOf(Looper.getMainLooper()).idle()
                delay(10)
            }
        }
        for (event in listOf(Lifecycle.Event.ON_START, Lifecycle.Event.ON_STOP)) {
            app.handleLifecycleEvent(event)
            shadowOf(Looper.getMainLooper()).idle()
            delay(100)
        }
        client.auth.sessionStatus.value.shouldBeInstanceOf<SessionStatus.Authenticated>()
        session.userId() shouldBe ME
    }

    @Test
    fun `without a connection an expired one is no reason to stop and no sign-out`(): Unit = runBlocking {
        // As it is until the library notices by itself, and once it has. The first request makes it notice.
        for (noticed in listOf(false, true)) {
            suspend fun expired() {
                client.auth.importSession(session(-60), autoRefresh = noticed)
                if (noticed) withTimeoutOrNull(10_000) { while (client.auth.sessionStatus.value !is SessionStatus.RefreshFailure) delay(10) }
            }
            expired()
            shouldThrow<TogetherException> { PostgrestFriendsRemote { client }.friends() }.failure shouldBe TogetherFailure.Offline
            expired()
            shouldThrow<SyncRemoteException> { PostgrestSyncRemote(client).accountAllowed() }.failure.network shouldBe true
            expired()
            AuthSession(client).refresh() shouldBe false
        }
    }

    @Test
    fun `a request that nobody waits for any more is cancelled and not refused`(): Unit = runBlocking {
        // This server takes the question for a new sign-in and never answers it.
        ServerSocket(port, 1, InetAddress.getLoopbackAddress()).use { server ->
            server.soTimeout = 10_000
            for (ask in listOf<suspend () -> Any>({ PostgrestFriendsRemote { client }.friends() }, { PostgrestSyncRemote(client).accountAllowed() })) {
                client.auth.importSession(session(-60), autoRefresh = false)
                val failure = CompletableDeferred<Throwable>()
                val request = launch(Dispatchers.Default) {
                    try {
                        ask()
                    } catch (e: Throwable) {
                        failure.complete(e)
                        throw e
                    }
                }
                withContext(Dispatchers.IO) { server.accept() }.use { request.cancel() }
                failure.await().shouldBeInstanceOf<CancellationException>()
                request.join()
            }
        }
    }

    private companion object {
        const val ME = "018f2f6e-0000-7000-8000-00000000000a"
    }
}
