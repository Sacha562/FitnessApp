@file:Suppress("PropertyName")

package dev.fitnessapp.data.together

import dev.fitnessapp.data.db.EpochMsIso
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.serialization.SerialName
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

/** A step of either person. The ones that ask for a day, time and length carry them. */
@Serializable
data class VisitActionRow(
    val id: String,
    val user_id: String,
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

/** Where one of the two is in the gym (DATA_MODEL 9.10.3). */
@Serializable
data class ProgressRow(
    val user_id: String,
    val state: String,
    val exercise: String? = null,
    val set_no: Int? = null,
    val set_count: Int? = null,
    @Serializable(with = EpochMsIso::class) val updated_at: Long,
)

@Serializable
data class ChangeRow(
    val id: String,
    val user_id: String,
    val kind: String,
    val from_exercise: String,
    val to_exercise: String? = null,
    val answer: String? = null,
    @Serializable(with = EpochMsIso::class) val created_at: Long,
)

/** What changes about a visit while the two train. */
@Serializable
data class GymRow(val state: String, val visit_progress: List<ProgressRow> = emptyList(), val visit_changes: List<ChangeRow> = emptyList())

/** The steps by which two people agree (DATA_MODEL 9.10.2). */
@Serializable
enum class StepKind(val code: String) {
    @SerialName("invite") INVITE("invite"),
    @SerialName("propose") PROPOSE("propose"),
    @SerialName("accept") ACCEPT("accept"),
    @SerialName("keep") KEEP("keep"),
    @SerialName("close") CLOSE("close"),
}

/**
 * One step of this user. [terms] is the number it is about: for `propose` the latest + 1, for `accept` and `keep` the
 * latest. [time] goes with `invite` and `propose`, [friendId] with `invite`.
 */
data class VisitStep(val id: String, val visitId: String, val kind: StepKind, val terms: Int? = null, val time: VisitTime? = null, val friendId: String? = null)

/** The requests about visits, behind an interface for JVM tests. Every call throws [TogetherException] when it fails. */
interface VisitsRemote {
    /** The signed-in account, or null. */
    fun userId(): String?

    /** The account's visits that start after [sinceMs], or would by a change that waits, open or not, with everything that belongs to them. */
    suspend fun visits(sinceMs: Long): List<VisitRow>

    /** Takes [step]. Sent again with the same id, the server ignores it. */
    suspend fun step(step: VisitStep)

    /** Sends what the plan needs of this user for [terms]; gives the number of this version of it. */
    suspend fun sendInput(visitId: String, terms: Int, engineVersion: String, data: JsonObject): Int

    suspend fun sendPlan(visitId: String, engineVersion: String, plan: VisitPlanRow)

    /** Where the two are now; null when the visit is gone. */
    suspend fun gym(visitId: String): GymRow?

    /** Says where this user is. The first progress of either person starts the visit. */
    suspend fun sendProgress(visitId: String, progress: Progress)

    /** Tells the friend about exercises that changed, all or none. One that is sent again with the same id is ignored. */
    suspend fun sendChanges(visitId: String, changes: List<GymChange>)

    /** Answers a change of the friend's: this user did the [same], or kept their own. */
    suspend fun answer(changeId: String, same: Boolean)
}

class PostgrestVisitsRemote(client: () -> SupabaseClient) : VisitsRemote {
    private val calls = TogetherCalls(client)

    override fun userId(): String? = calls.userId()

    override suspend fun visits(sinceMs: Long): List<VisitRow> = calls.call {
        // Row level security leaves only the visits this account takes part in.
        from("visits").select(VISIT) { filter { gt("last_start", EpochMsIso.format(sinceMs)) } }.decodeList()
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

    override suspend fun gym(visitId: String): GymRow? = calls.call {
        from("visits").select(GYM) { filter { eq("id", visitId) } }.decodeList<GymRow>().firstOrNull()
    }

    override suspend fun sendProgress(visitId: String, progress: Progress) {
        // Every field each time: what is not there any more has to go.
        val row = JsonObject(
            mapOf(
                "visit_id" to JsonPrimitive(visitId), "state" to JsonPrimitive(progress.state.code), "exercise" to JsonPrimitive(progress.exercise),
                "set_no" to JsonPrimitive(progress.set), "set_count" to JsonPrimitive(progress.sets),
            ),
        )
        calls.call { from("visit_progress").upsert(listOf(row)) { onConflict = "visit_id,user_id" } }
    }

    override suspend fun sendChanges(visitId: String, changes: List<GymChange>) {
        // Rows of one request need the same fields.
        val rows = changes.map {
            JsonObject(
                mapOf(
                    "id" to JsonPrimitive(it.id), "visit_id" to JsonPrimitive(visitId), "kind" to JsonPrimitive(it.kind.code), "from_exercise" to JsonPrimitive(it.from),
                    "to_exercise" to JsonPrimitive(it.to),
                ),
            )
        }
        calls.call { from("visit_changes").insert(rows) }
    }

    override suspend fun answer(changeId: String, same: Boolean) {
        val row = row("answer" to JsonPrimitive(if (same) "same" else "keep"))
        calls.call { from("visit_changes").update(row) { filter { eq("id", changeId) } } }
    }

    private fun row(vararg fields: Pair<String, JsonElement?>) = JsonObject(fields.mapNotNull { (k, v) -> v?.let { k to it } }.toMap())

    private companion object {
        val VISIT = Columns.raw(
            "id,inviter_id,invitee_id,state,terms,asked_by,ask_open,agreed_terms,day,starts_at,minutes,started_at,closed_by," +
                "visit_actions(id,user_id,kind,terms,day,starts_at,minutes),visit_inputs(terms,user_id,rev,data)," +
                "visit_plans(version,user_id,terms,inviter_rev,invitee_rev,plan)",
        )
        val GYM = Columns.raw("state,visit_progress(user_id,state,exercise,set_no,set_count,updated_at),visit_changes(id,user_id,kind,from_exercise,to_exercise,answer,created_at)")
    }
}
