package dev.fitnessapp.data.together

import androidx.room.withTransaction
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.db.local.FriendEntity
import dev.fitnessapp.data.repo.WriteContext
import dev.fitnessapp.data.sync.SyncScheduler
import dev.fitnessapp.data.telemetry.EventDraft
import dev.fitnessapp.data.telemetry.TelemetryWriter
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonPrimitive

/** The person's own code as it is shown: [name] is what the friend will see. */
data class OpenCode(val code: String, val name: String, val expiresAtMs: Long)

/** How a friend was added or a code came in (`friend_added.via`, `friend_code_refused.via`). */
enum class CodeVia(val code: String) { SHOWN("shown"), SCAN("scan"), TYPED("typed") }

/** What came of a friend's code that was entered on this phone. */
sealed interface CodeResult {
    data class Added(val friend: FriendEntity) : CodeResult

    /** It is this person's own code. */
    data object Own : CodeResult

    /** The code never existed, was used, or has expired: the server does not say which. */
    data object Wrong : CodeResult
}

/** What happened to the code on the screen. */
sealed interface ShownCode {
    /** Nobody has used it yet. */
    data object Open : ShownCode

    data class Used(val friend: FriendEntity) : ShownCode

    /** It does not work any more and nobody new came of it: it expired, or was used by somebody who already was a friend. */
    data object Gone : ShownCode
}

/**
 * Friends (D170): the list of this account on the server with a copy on the phone, the own code and a friend's code. Every
 * function that asks the server throws [TogetherException] when that does not work.
 */
class FriendsRepository(
    private val db: FitnessDatabase,
    private val remote: FriendsRemote,
    private val telemetry: TelemetryWriter,
    private val ctx: WriteContext,
    private val scheduler: SyncScheduler,
) {
    fun observe(): Flow<List<FriendEntity>> = db.friends().observe()

    /** Reads the list from the server and keeps it. */
    suspend fun refresh(): List<FriendEntity> {
        val owner = ctx.userId()
        val rows = remote.friends().map { FriendEntity(it.friend_id, it.name, it.created_at) }
        db.withTransaction {
            // The answer for an account that left this phone in the meantime is not the list of the next one.
            if (ctx.userId() == owner && remote.userId() == owner) db.friends().replaceAll(rows)
        }
        return rows
    }

    /** The open code when it was made for this [name] and still works for a while, so that a code already sent stays good; else a new one. */
    suspend fun code(name: String): OpenCode {
        val open = remote.openCode()?.let(::shown)
        return open?.takeIf { it.name == name && it.expiresAtMs - ctx.nowMs() > MIN_LEFT_MS } ?: shown(remote.makeCode(name))
    }

    /** What happened to [code] since the friends [known] were read. */
    suspend fun check(code: OpenCode, known: Set<String>): ShownCode {
        // An expired code can still be in the table: the server deletes it with somebody's next step.
        if (code.expiresAtMs > ctx.nowMs() && remote.openCode()?.code == code.code) return ShownCode.Open
        val friend = refresh().firstOrNull { it.friend_id !in known } ?: return ShownCode.Gone
        event("friend_added", mapOf("via" to CodeVia.SHOWN.code))
        return ShownCode.Used(friend)
    }

    /**
     * Enters a friend's [code]; [name] is what that friend will see. Sending it again with the same [id] after a lost
     * connection gives the result of the first time instead of "wrong".
     */
    suspend fun enter(id: String, name: String, code: String, via: CodeVia): CodeResult {
        val used = try {
            remote.useCode(id, name, code)
        } catch (e: TogetherException) {
            (e.failure as? TogetherFailure.Refused)?.let { refused(via, it.code) }
            throw e
        }
        return when (used.result) {
            "friend" -> {
                val friend = refresh().firstOrNull { it.friend_id == used.friend_id } ?: throw TogetherException(TogetherFailure.Other("friend_gone"))
                event("friend_added", mapOf("via" to via.code))
                CodeResult.Added(friend)
            }
            "own" -> CodeResult.Own.also { refused(via, "own") }
            else -> CodeResult.Wrong.also { refused(via, "wrong") }
        }
    }

    /** Ends the friendship on both sides. The visits of the two go with it, here as on the server. */
    suspend fun remove(friendId: String) {
        remote.remove(friendId)
        db.withTransaction {
            db.friends().delete(friendId)
            db.visits().deleteWith(friendId)
            telemetry.write(EventDraft(type = "friend_removed", entityType = "none", screen = SCREEN))
        }
        scheduler.request()
    }

    private suspend fun refused(via: CodeVia, reason: String) = event("friend_code_refused", mapOf("via" to via.code, "reason" to reason))

    private suspend fun event(type: String, payload: Map<String, String>) {
        db.withTransaction { telemetry.write(EventDraft(type = type, entityType = "none", screen = SCREEN, payload = payload.mapValues { JsonPrimitive(it.value) })) }
        scheduler.request()
    }

    private fun shown(row: FriendCodeRow) = OpenCode(row.code, row.name, row.expires_at)

    private companion object {
        const val SCREEN = "you.friends"

        /** A code with less time left than this is replaced: the friend would hardly be in time. */
        const val MIN_LEFT_MS = 30 * 60_000L
    }
}
