package dev.fitnessapp.data.together

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dev.fitnessapp.data.remote.SupabaseFactory
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * How the phone calls the Edge Function `visit-push` (DATA_MODEL 9.10.5), over HTTP to a server of the test's own. What the
 * function answers is tested in `supabase/functions/visit-push/handler.test.ts`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PushRemoteTest {
    private class Request(val method: String, val path: String, val headers: Map<String, List<String>>, val body: String)

    private val requests = mutableListOf<Request>()
    private val answers = ArrayDeque<Pair<Int, String>>()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { x -> x.use(::handle) }
        start()
    }
    private val client = SupabaseFactory.create("http://127.0.0.1:${server.address.port}", "sb_publishable_test") {
        sessionManager = MemorySessionManager()
        codeVerifierCache = MemoryCodeVerifierCache()
        enableLifecycleCallbacks = false
        alwaysAutoRefresh = false
    }
    private val push = SupabasePushRemote { client }

    private fun handle(x: HttpExchange) {
        val body = x.requestBody.readBytes().decodeToString()
        synchronized(requests) { requests += Request(x.requestMethod, x.requestURI.toString(), x.requestHeaders.mapKeys { it.key.lowercase() }, body) }
        val (status, answer) = if (x.requestURI.path == "/auth/v1/token") 200 to NEW_SESSION else answers.removeFirst()
        x.responseHeaders.add("Content-Type", "application/json")
        x.sendResponseHeaders(status, if (answer.isEmpty()) -1 else answer.toByteArray().size.toLong())
        if (answer.isNotEmpty()) x.responseBody.write(answer.toByteArray())
    }

    @After
    fun close() = runBlocking {
        client.close()
        server.stop(0)
    }

    private suspend fun signIn() = client.auth.importSession(UserSession("robins-sign-in", "robins-refresh", expiresIn = 3600, tokenType = "bearer", user = UserInfo(aud = "authenticated", id = ME)), autoRefresh = false)

    private fun failure(status: Int, body: String): TogetherFailure {
        answers += status to body
        return shouldThrow<TogetherException> { runBlocking { push.tell(VISIT) } }.failure
    }

    @Test
    fun `it is asked with the user's sign-in and the visit, and nothing else`(): Unit = runBlocking {
        signIn()
        answers += 202 to ""
        push.tell(VISIT)
        val r = requests.single()
        (r.method to r.path) shouldBe ("POST" to "/functions/v1/visit-push")
        r.headers["authorization"] shouldBe listOf("Bearer robins-sign-in")
        r.headers["apikey"] shouldBe listOf("sb_publishable_test")
        r.headers.getValue("content-type").single().substringBefore(';') shouldBe "application/json"
        r.body shouldBe """{"visit_id":"$VISIT"}"""
    }

    @Test
    fun `an expired sign-in is renewed once`(): Unit = runBlocking {
        signIn()
        answers += 401 to """{"code":"UNAUTHORIZED_INVALID_JWT_FORMAT","message":"Invalid JWT"}"""
        answers += 202 to ""
        push.tell(VISIT)
        requests.map { it.path.substringBefore('?') to it.headers["authorization"]?.last() } shouldBe listOf(
            "/functions/v1/visit-push" to "Bearer robins-sign-in", "/auth/v1/token" to requests[1].headers["authorization"]?.last(), "/functions/v1/visit-push" to "Bearer robins-next-sign-in",
        )
    }

    @Test
    fun `a refusal carries its word, and a function that is not there or not set up is no refusal`(): Unit = runBlocking {
        signIn()
        failure(404, """{"code":"PT404","details":null,"hint":null,"message":"no_visit"}""") shouldBe TogetherFailure.Refused("no_visit")
        failure(429, """{"code":"PT429","details":null,"hint":null,"message":"too_many_pushes"}""") shouldBe TogetherFailure.Refused("too_many_pushes")
        failure(404, """{"code":"NOT_FOUND","message":"Requested function was not found"}""") shouldBe TogetherFailure.Other("NOT_FOUND")
        failure(503, """{"message":"not_set_up"}""") shouldBe TogetherFailure.Other("http_503")
        failure(502, "<html>") shouldBe TogetherFailure.Other("http_502")
    }

    @Test
    fun `without a sign-in or a connection nothing is sent`(): Unit = runBlocking {
        shouldThrow<TogetherException> { push.tell(VISIT) }.failure shouldBe TogetherFailure.SignedOut
        requests.size shouldBe 0
        signIn()
        server.stop(0)
        shouldThrow<TogetherException> { push.tell(VISIT) }.failure shouldBe TogetherFailure.Offline
    }

    private companion object {
        const val ME = "018f2f6e-0000-7000-8000-00000000000a"
        const val VISIT = "018f2f6e-0000-7000-8000-000000000001"
        val NEW_SESSION = """{"access_token":"robins-next-sign-in","refresh_token":"r2","expires_in":3600,"token_type":"bearer","user":{"id":"$ME","aud":"authenticated"}}"""
    }
}
