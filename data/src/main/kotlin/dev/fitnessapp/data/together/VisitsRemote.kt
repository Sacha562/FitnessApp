@file:Suppress("PropertyName")

package dev.fitnessapp.data.together

import dev.fitnessapp.data.db.EpochMsIso
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A row of `fitness.visits` with the rows that belong to it, as one request reads them (DATA_MODEL 9.10.2-9.10.4). */
@Serializable
data class VisitRow(
    val id: String,
    val inviter_id: String,
    val invitee_id: String,
    val state: String,
    val terms: Int,
    val asked_by: String,
    val ask_open: Boolean,
    val agreed_terms: Int? = null,
    val day: String,
    @Serializable(with = EpochMsIso::class) val starts_at: Long,
    val minutes: Int,
    @Serializable(with = EpochMsIso::class) val started_at: Long? = null,
    val closed_by: String? = null,
    val visit_actions: List<VisitActionRow> = emptyList(),
    val visit_inputs: List<VisitInputRow> = emptyList(),
    val visit_plans: List<VisitPlanRow> = emptyList(),
)

/** A step of either person that asked for a day, time and length. */
@Serializable
data class VisitActionRow(
    val kind: String,
    val terms: Int? = null,
    val day: String? = null,
    @Serializable(with = EpochMsIso::class) val starts_at: Long? = null,
    val minutes: Int? = null,
)

/** What one person's phone sent for the plan; [data] is a `VisitInput` of the engine. */
@Serializable
data class VisitInputRow(val terms: Int, val user_id: String, val rev: Int, val data: JsonObject)

@Serializable
data class VisitPlanRow(val version: Int, val user_id: String, val terms: Int, val inviter_rev: Int, val invitee_rev: Int, val plan: JsonObject)

@Serializable
private data class RevRow(val rev: Int)

/** The steps by which two people agree (DATA_MODEL 9.10.2). */
enum class StepKind(val code: String) { INVITE("invite"), PROPOSE("propose"), ACCEPT("accept"), KEEP("keep"), CLOSE("close") }

/**
 * One step of this user. [terms] is the number it is about: for `propose` the latest + 1, for `accept` and `keep` the
 * latest. [time] goes with `invite` and `propose`, [friendId] with `invite`.
 */
data class VisitStep(val id: String, val visitId: String, val kind: StepKind, val terms: Int? = null, val time: VisitTime? = null, val friendId: String? = null)

/** The requests about visits, behind an interface for JVM tests. Every call throws [TogetherException] when it fails. */
interface VisitsRemote {
    /** The signed-in account, or null. */
    fun userId(): String?

    /** The account's visits that start after [sinceMs], open or not, with everything that belongs to them. */
    suspend fun visits(sinceMs: Long): List<VisitRow>

    /** Takes [step]. Sent again with the same id, the server ignores it. */
    suspend fun step(step: VisitStep)

    /** Sends what the plan needs of this user for [terms]; gives the number of this version of it. */
    suspend fun sendInput(visitId: String, terms: Int, engineVersion: String, data: JsonObject): Int

    suspend fun sendPlan(visitId: String, engineVersion: String, plan: VisitPlanRow)
}

class PostgrestVisitsRemote(client: () -> SupabaseClient) : VisitsRemote {
    private val calls = TogetherCalls(client)

    override fun userId(): String? = calls.userId()

    override suspend fun visits(sinceMs: Long): List<VisitRow> = calls.call {
        // Row level security leaves only the visits this account takes part in.
        from("visits").select(VISIT) { filter { gt("starts_at", EpochMsIso.format(sinceMs)) } }.decodeList()
    }

    override suspend fun step(step: VisitStep) {
        val row = row(
            "id" to JsonPrimitive(step.id), "visit_id" to JsonPrimitive(step.visitId), "kind" to JsonPrimitive(step.kind.code),
            "friend_id" to step.friendId?.let(::JsonPrimitive), "terms" to step.terms?.let(::JsonPrimitive), "day" to step.time?.let { JsonPrimitive(it.day) },
            "starts_at" to step.time?.let { JsonPrimitive(EpochMsIso.format(it.startsMs)) }, "minutes" to step.time?.let { JsonPrimitive(it.minutes) },
        )
        calls.call { from("visit_actions").insert(listOf(row)) }
    }

    override suspend fun sendInput(visitId: String, terms: Int, engineVersion: String, data: JsonObject): Int = calls.call {
        val row = row("visit_id" to JsonPrimitive(visitId), "terms" to JsonPrimitive(terms), "engine_version" to JsonPrimitive(engineVersion), "data" to data)
        from("visit_inputs").upsert(listOf(row)) {
            onConflict = "visit_id,terms,user_id"
            select(Columns.list("rev"))
        }.decodeSingle<RevRow>().rev
    }

    override suspend fun sendPlan(visitId: String, engineVersion: String, plan: VisitPlanRow) {
        val row = row(
            "visit_id" to JsonPrimitive(visitId), "version" to JsonPrimitive(plan.version), "terms" to JsonPrimitive(plan.terms),
            "inviter_rev" to JsonPrimitive(plan.inviter_rev), "invitee_rev" to JsonPrimitive(plan.invitee_rev),
            "engine_version" to JsonPrimitive(engineVersion), "plan" to plan.plan,
        )
        calls.call { from("visit_plans").insert(listOf(row)) }
    }

    private fun row(vararg fields: Pair<String, JsonElement?>) = JsonObject(fields.mapNotNull { (k, v) -> v?.let { k to it } }.toMap())

    private companion object {
        val VISIT = Columns.raw(
            "id,inviter_id,invitee_id,state,terms,asked_by,ask_open,agreed_terms,day,starts_at,minutes,started_at,closed_by," +
                "visit_actions(kind,terms,day,starts_at,minutes),visit_inputs(terms,user_id,rev,data)," +
                "visit_plans(version,user_id,terms,inviter_rev,invitee_rev,plan)",
        )
    }
}
