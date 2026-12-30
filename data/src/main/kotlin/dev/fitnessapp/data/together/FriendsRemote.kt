@file:Suppress("PropertyName")

package dev.fitnessapp.data.together

import dev.fitnessapp.data.db.EpochMsIso
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A row of `fitness.friends`: a friend and the name they gave. */
@Serializable
data class FriendRow(val friend_id: String, val name: String, @Serializable(with = EpochMsIso::class) val created_at: Long)

/** The person's own open code. */
@Serializable
data class FriendCodeRow(val code: String, val name: String, @Serializable(with = EpochMsIso::class) val expires_at: Long)

/** What came of an entered code: `friend`, `own` or `wrong`. */
@Serializable
data class CodeUseRow(val result: String, val friend_id: String? = null)

/**
 * The requests about friends (DATA_MODEL 9.10.1), behind an interface for JVM tests. Every call throws
 * [TogetherException] when it fails.
 */
interface FriendsRemote {
    /** The signed-in account, or null. */
    fun userId(): String?

    suspend fun friends(): List<FriendRow>

    /** Ends the friendship on both sides; nothing happens when the other side already did. */
    suspend fun remove(friendId: String)

    suspend fun openCode(): FriendCodeRow?

    /** A new code; the one before it stops working. */
    suspend fun makeCode(name: String): FriendCodeRow

    /** Enters a friend's [code]. Sent again with the same [id], the server gives the result of the first time. */
    suspend fun useCode(id: String, name: String, code: String): CodeUseRow
}

class PostgrestFriendsRemote(client: () -> SupabaseClient) : FriendsRemote {
    private val calls = TogetherCalls(client)

    override fun userId(): String? = calls.userId()

    override suspend fun friends(): List<FriendRow> = calls.call { me ->
        from("friends").select(Columns.list("friend_id", "name", "created_at")) { filter { eq("user_id", me) } }.decodeList()
    }

    override suspend fun remove(friendId: String) {
        calls.call { me ->
            from("friends").delete {
                filter {
                    eq("user_id", me)
                    eq("friend_id", friendId)
                }
            }
        }
    }

    override suspend fun openCode(): FriendCodeRow? = calls.call { me ->
        from("friend_codes").select(CODE) { filter { eq("user_id", me) } }.decodeList<FriendCodeRow>().firstOrNull()
    }

    override suspend fun makeCode(name: String): FriendCodeRow = calls.call {
        from("friend_codes").insert(listOf(JsonObject(mapOf("name" to JsonPrimitive(name))))) { select(CODE) }.decodeSingle()
    }

    override suspend fun useCode(id: String, name: String, code: String): CodeUseRow = calls.call {
        val row = JsonObject(mapOf("id" to JsonPrimitive(id), "name" to JsonPrimitive(name), "code" to JsonPrimitive(code)))
        // No row comes back when the server has this id already: the answer got lost the first time.
        from("friend_code_uses").insert(listOf(row)) { select(USE) }.decodeList<CodeUseRow>().firstOrNull()
            ?: from("friend_code_uses").select(USE) { filter { eq("id", id) } }.decodeSingle()
    }

    private companion object {
        val CODE = Columns.list("code", "name", "expires_at")
        val USE = Columns.list("result", "friend_id")
    }
}
