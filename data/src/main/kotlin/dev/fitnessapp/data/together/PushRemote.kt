package dev.fitnessapp.data.together

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * The requests behind push messages (D173, DATA_MODEL 9.10.5), behind an interface for JVM tests. Every call throws
 * [TogetherException] when it fails.
 */
interface PushRemote {
    /** Messages for the signed-in account reach the phone that Google knows as [installationId], and those for no other account. */
    suspend fun register(installationId: String)

    /** The account's messages do not reach that phone any more. */
    suspend fun unregister(installationId: String)

    /** Tells the phones of the other person of a visit that there is something to read about it. */
    suspend fun tell(visitId: String)
}

class SupabasePushRemote(client: () -> SupabaseClient) : PushRemote {
    private val calls = TogetherCalls(client)

    override suspend fun register(installationId: String) {
        val row = JsonObject(mapOf("installation_id" to JsonPrimitive(installationId)))
        calls.call { from("push_registrations").insert(listOf(row)) }
    }

    override suspend fun unregister(installationId: String) {
        calls.call { from("push_registrations").delete { filter { eq("installation_id", installationId) } } }
    }

    override suspend fun tell(visitId: String): Unit = calls.call {
        val answer = httpClient.post("$supabaseHttpUrl/functions/v1/visit-push") {
            header(HttpHeaders.Authorization, "Bearer ${auth.currentAccessTokenOrNull()}")
            contentType(ContentType.Application.Json)
            setBody(JsonObject(mapOf("visit_id" to JsonPrimitive(visitId))).toString())
        }
        if (!answer.status.isSuccess()) {
            val said = runCatching { Json.parseToJsonElement(answer.bodyAsText()).jsonObject }.getOrNull()
            fun word(key: String) = (said?.get(key) as? JsonPrimitive)?.contentOrNull
            throw TogetherException(TogetherCalls.failure(answer.status.value, word("code"), word("message")))
        }
    }
}
