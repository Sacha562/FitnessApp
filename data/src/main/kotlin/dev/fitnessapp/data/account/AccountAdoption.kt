package dev.fitnessapp.data.account

import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import dev.fitnessapp.data.calendar.CalendarRepository
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.db.local.OutboxEntity
import dev.fitnessapp.data.engine.EngineFacts
import dev.fitnessapp.data.engine.EstimationRunner
import dev.fitnessapp.data.repo.GoalRepository
import dev.fitnessapp.data.repo.PreferenceRepository
import dev.fitnessapp.data.repo.RepPreferenceRepository
import dev.fitnessapp.data.sync.LwwTuple
import dev.fitnessapp.data.sync.SYNC_TABLE_ORDER
import dev.fitnessapp.data.sync.isAppendTable
import java.util.TreeMap

/**
 * D153: moves every row of one user id to another in a single Room transaction (DATA_MODEL 11.14). The phone's rows
 * belong to a local-only id (D152) or to an account on another server ("moved", D151); after the move they belong
 * to the account signed in on this build's server and are all queued for upload.
 *
 * The steps, all in one transaction:
 * 1. The ids that contain the user id are derived again with the producer the repositories use (one producer per
 *    value, DATA_MODEL principle 3): the profile (its id is the user id), `muscle_goals`, `user_exercise_prefs`,
 *    `rep_preferences`, `calendar_events`, `params_snapshots` and `exercise_model_state`. When a row with the new id
 *    already exists (a leftover of that account on this phone), the newer row by the LWW tuple stays and the other
 *    is deleted. Recommendation ids also contain the user id but stay as they are (D153): too much references them,
 *    and a later recompute under the new id only records a new snapshot that supersedes the old one.
 * 2. Every reference to a re-derived id follows it. Only `session_events.entity_id` can hold one (a calendar event).
 * 3. `user_id` is rewritten in every table that has the column, found from the schema itself so a new table cannot
 *    be missed; rows of other user ids stay. Synced rows lose their `server_updated_at`: the new server has not
 *    stored them yet.
 * 4. The outbox, the dead letters and the pull cursors are cleared, and every row of the new id in every pushed
 *    table is queued in push order, straight through the outbox DAO (the outbox writer queues nothing while the
 *    phone does not sync). Rows of other user ids are not queued: the server would refuse them (`owner_mismatch`).
 *
 * Idempotent: when no row carries [adopt]'s `fromUserId` it does nothing at all, so a move that crashed after the
 * transaction committed can be resumed, and a sweep for late writes costs only a count per table.
 */
class AccountAdoption(private val db: FitnessDatabase, private val nowMs: () -> Long) {
    /** [rowsMoved]: rows whose `user_id` changed; [idsRederived]: rows whose id was derived again; [rowsQueued]: outbox entries. */
    data class Result(val rowsMoved: Int, val idsRederived: Int, val rowsQueued: Int) {
        val moved: Boolean get() = rowsMoved > 0
    }

    suspend fun adopt(fromUserId: String, toUserId: String): Result {
        if (fromUserId == toUserId) return NOTHING
        return db.withTransaction {
            val sdb = db.openHelper.writableDatabase
            val tables = userTables(sdb)
            if (tables.sumOf { t -> count(sdb, "SELECT COUNT(*) FROM `$t` WHERE user_id = ?", fromUserId) } == 0) return@withTransaction NOTHING

            val remap = TreeMap<String, String>()
            var rederived = 0
            for (d in DERIVED) rederived += rederive(sdb, d, fromUserId, toUserId, remap)
            followReferences(sdb, remap)

            var moved = 0
            for (t in tables) {
                val synced = t in SYNC_TABLE_ORDER
                val sql = "UPDATE `$t` SET user_id = ?" + (if (synced) ", server_updated_at = NULL" else "") + " WHERE user_id = ?"
                moved += sdb.compileStatement(sql).use { st ->
                    st.bindString(1, toUserId)
                    st.bindString(2, fromUserId)
                    st.executeUpdateDelete()
                }
            }

            sdb.execSQL("DELETE FROM outbox")
            sdb.execSQL("DELETE FROM dead_letter")
            sdb.execSQL("DELETE FROM sync_cursor")
            val now = nowMs()
            var queued = 0
            for (name in SYNC_TABLE_ORDER) {
                val op = if (isAppendTable(name)) "insert_ignore" else "upsert"
                for (id in strings(sdb, "SELECT id FROM `$name` WHERE user_id = ? ORDER BY id", toUserId)) {
                    db.outbox().insertIgnore(OutboxEntity(table_name = name, row_id = id, op = op, enqueued_at_ms = now, next_attempt_at_ms = now))
                    queued++
                }
            }
            Result(moved, rederived, queued)
        }
    }

    /**
     * D153: while [account] keeps the id of a finished move ([AccountStore.sweepFrom]), moves the rows a late writer
     * still wrote with it into the account. The sync run calls it before every push, so such a row uploads under the
     * new id instead of being dead-lettered as `owner_mismatch` until the next app start's sweep. When no row carries
     * the old id it costs one count per table.
     */
    suspend fun sweep(account: AccountStore): Result {
        val from = account.sweepFrom() ?: return NOTHING
        val to = account.userId() ?: return NOTHING
        return adopt(from, to)
    }

    /** A table whose id is derived from the user id and the [keys] columns of the row. */
    private class Derived(
        val table: String,
        val keys: List<String>,
        /** Mutable rows carry the LWW tuple; an append-only row with the same id is the same content. */
        val mutable: Boolean,
        val idOf: (userId: String, key: List<String?>) -> String,
    )

    private class Row(val id: String, val key: List<String?>, val tuple: LwwTuple?)

    /** Derives the ids of [d]'s rows of [from] for [to]; returns how many changed. */
    private fun rederive(sdb: SupportSQLiteDatabase, d: Derived, from: String, to: String, remap: MutableMap<String, String>): Int {
        val lww = if (d.mutable) listOf("client_updated_at", "device_id") else emptyList()
        val cols = (listOf("id") + d.keys + lww).joinToString(", ")
        val rows = ArrayList<Row>()
        sdb.query(SimpleSQLiteQuery("SELECT $cols FROM `${d.table}` WHERE user_id = ? ORDER BY id", arrayOf(from))).use { c ->
            while (c.moveToNext()) {
                val key = d.keys.indices.map { i -> if (c.isNull(1 + i)) null else c.getString(1 + i) }
                val tuple = if (d.mutable) LwwTuple(c.getLong(1 + d.keys.size), c.getString(2 + d.keys.size)) else null
                rows += Row(c.getString(0), key, tuple)
            }
        }
        var changed = 0
        for (r in rows) {
            val newId = d.idOf(to, r.key)
            if (newId == r.id) continue
            val theirs = existing(sdb, d, newId)
            if (theirs != null) {
                // A row of the new id is already here: the newer one stays (LWW, DATA_MODEL 7.1).
                if (!d.mutable || theirs >= r.tuple!!) {
                    sdb.execSQL("DELETE FROM `${d.table}` WHERE id = ?", arrayOf(r.id))
                    remap[r.id] = newId
                    changed++
                    continue
                }
                sdb.execSQL("DELETE FROM `${d.table}` WHERE id = ?", arrayOf(newId))
            }
            sdb.execSQL("UPDATE `${d.table}` SET id = ? WHERE id = ?", arrayOf(newId, r.id))
            remap[r.id] = newId
            changed++
        }
        return changed
    }

    /** The LWW tuple of the row [id] of [d] (a fixed tuple for append-only rows), or null when there is none. */
    private fun existing(sdb: SupportSQLiteDatabase, d: Derived, id: String): LwwTuple? {
        val cols = if (d.mutable) "client_updated_at, device_id" else "id"
        return sdb.query(SimpleSQLiteQuery("SELECT $cols FROM `${d.table}` WHERE id = ?", arrayOf(id))).use { c ->
            when {
                !c.moveToFirst() -> null
                d.mutable -> LwwTuple(c.getLong(0), c.getString(1))
                else -> APPEND_PRESENT
            }
        }
    }

    /** `session_events.entity_id` is the only column that can name a re-derived row (a `calendar_event`). */
    private fun followReferences(sdb: SupportSQLiteDatabase, remap: Map<String, String>) {
        if (remap.isEmpty()) return
        val hits = ArrayList<Pair<String, String>>()
        sdb.query("SELECT id, entity_id FROM session_events WHERE entity_id IS NOT NULL ORDER BY id").use { c ->
            while (c.moveToNext()) remap[c.getString(1)]?.let { hits += c.getString(0) to it }
        }
        for ((eventId, newId) in hits) sdb.execSQL("UPDATE session_events SET entity_id = ? WHERE id = ?", arrayOf(newId, eventId))
    }

    private fun count(sdb: SupportSQLiteDatabase, sql: String, arg: String): Int =
        sdb.query(SimpleSQLiteQuery(sql, arrayOf(arg))).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    private fun strings(sdb: SupportSQLiteDatabase, sql: String, arg: String): List<String> {
        val out = ArrayList<String>()
        sdb.query(SimpleSQLiteQuery(sql, arrayOf(arg))).use { c -> while (c.moveToNext()) out += c.getString(0) }
        return out
    }

    companion object {
        private val NOTHING = Result(0, 0, 0)
        private val APPEND_PRESENT = LwwTuple(Long.MAX_VALUE, "")

        /**
         * Every id that contains the user id, with the repositories' producers. The profile goes first: its id is the
         * user id itself.
         */
        private val DERIVED = listOf(
            Derived("profiles", emptyList(), mutable = true) { uid, _ -> uid },
            Derived("muscle_goals", listOf("muscle_group_id"), mutable = true) { uid, k -> GoalRepository.idOf(uid, k[0]!!) },
            Derived("user_exercise_prefs", listOf("exercise_id"), mutable = true) { uid, k -> PreferenceRepository.idOf(uid, k[0]!!) },
            Derived("rep_preferences", listOf("scope_key"), mutable = true) { uid, k -> RepPreferenceRepository.idOf(uid, k[0]!!) },
            Derived("calendar_events", listOf("instance_key"), mutable = true) { uid, k -> CalendarRepository.eventId(uid, k[0]!!) },
            Derived("params_snapshots", listOf("params_hash"), mutable = false) { uid, k -> EngineFacts.paramsSnapshotId(uid, k[0]!!) },
            Derived("exercise_model_state", listOf("model", "exercise_id", "side", "class_key"), mutable = true) { uid, k ->
                EstimationRunner.stateId(uid, k[0]!!, k[1], k[2]!!, k[3])
            },
        )

        /** The tables whose id is derived again (for tests and the docs). */
        val REDERIVED_TABLES: List<String> = DERIVED.map { it.table }

        /** Every table of the schema with a `user_id` column, by name. */
        internal fun userTables(sdb: SupportSQLiteDatabase): List<String> {
            val names = ArrayList<String>()
            sdb.query("SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name").use { c -> while (c.moveToNext()) names += c.getString(0) }
            return names.filter { t ->
                sdb.query("PRAGMA table_info(`$t`)").use { c ->
                    val col = c.getColumnIndexOrThrow("name")
                    var found = false
                    while (c.moveToNext()) if (c.getString(col) == "user_id") found = true
                    found
                }
            }
        }
    }
}
