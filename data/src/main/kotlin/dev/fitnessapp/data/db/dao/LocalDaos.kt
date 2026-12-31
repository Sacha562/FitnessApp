package dev.fitnessapp.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import dev.fitnessapp.data.db.local.ChallengeLiveSessionEntity
import dev.fitnessapp.data.db.local.CrashLogEntity
import dev.fitnessapp.data.db.local.DeadLetterEntity
import dev.fitnessapp.data.db.local.FriendEntity
import dev.fitnessapp.data.db.local.OutboxEntity
import dev.fitnessapp.data.db.local.RestTimerEntity
import dev.fitnessapp.data.db.local.ScheduledAlarmEntity
import dev.fitnessapp.data.db.local.SyncCursorEntity
import dev.fitnessapp.data.db.local.VisitEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface OutboxDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(row: OutboxEntity): Long

    /** The second half of an enqueue (ANDROID.md 8.3): plain SQL, no UPSERT (SQLite 3.24 is newer than API 26). */
    @Query(
        """UPDATE outbox SET gen = gen + 1,
             next_attempt_at_ms = CASE WHEN next_attempt_at_ms < :now THEN next_attempt_at_ms ELSE :now END
           WHERE table_name = :table AND row_id = :rowId""",
    )
    suspend fun bump(table: String, rowId: String, now: Long)

    @Query("SELECT * FROM outbox WHERE table_name = :table AND next_attempt_at_ms <= :now ORDER BY seq LIMIT :limit")
    suspend fun batch(table: String, now: Long, limit: Int): List<OutboxEntity>

    @Query("DELETE FROM outbox WHERE seq = :seq AND gen = :gen")
    suspend fun deleteIfUnchanged(seq: Long, gen: Int): Int

    @Query("DELETE FROM outbox WHERE table_name = :table AND row_id = :rowId")
    suspend fun deleteRow(table: String, rowId: String)

    @Query("SELECT COUNT(*) FROM outbox WHERE table_name = :table AND row_id = :rowId")
    suspend fun pendingCount(table: String, rowId: String): Int

    @Query("UPDATE outbox SET attempts = attempts + 1, next_attempt_at_ms = :nextAt, last_error = :error WHERE seq = :seq")
    suspend fun deferRow(seq: Long, nextAt: Long, error: String)

    @Query("SELECT COUNT(*) FROM outbox")
    fun observeDepth(): Flow<Int>

    @Query("SELECT COUNT(*) FROM outbox")
    suspend fun depth(): Int

    /** D155: the user's own changes waiting for upload, without the telemetry rows (`session_events`). */
    @Query("SELECT COUNT(*) FROM outbox WHERE table_name <> 'session_events'")
    suspend fun changeCount(): Int

    @Query("SELECT COUNT(*) FROM outbox WHERE table_name <> 'session_events'")
    fun observeChangeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM outbox WHERE next_attempt_at_ms <= :now")
    suspend fun readyCount(now: Long): Int

    @Query("SELECT MIN(enqueued_at_ms) FROM outbox")
    suspend fun oldestEnqueuedAt(): Long?

    @Query("SELECT MIN(enqueued_at_ms) FROM outbox")
    fun observeOldestEnqueuedAt(): Flow<Long?>

    @Query("SELECT MIN(next_attempt_at_ms) FROM outbox")
    suspend fun nextAttemptAt(): Long?
}

@Dao
interface SyncCursorDao {
    @Query("SELECT * FROM sync_cursor WHERE table_name = :table")
    suspend fun get(table: String): SyncCursorEntity?

    @Upsert
    suspend fun put(row: SyncCursorEntity)

    @Query("DELETE FROM sync_cursor")
    suspend fun clear()
}

@Dao
interface DeadLetterDao {
    @Insert
    suspend fun insert(row: DeadLetterEntity)

    @Query("SELECT COUNT(*) FROM dead_letter")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM dead_letter ORDER BY id")
    suspend fun all(): List<DeadLetterEntity>

    @Query("DELETE FROM dead_letter WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT MIN(first_failed_at_ms) FROM dead_letter WHERE table_name = :table AND row_id = :rowId")
    suspend fun firstFailedAt(table: String, rowId: String): Long?

    @Query("DELETE FROM dead_letter WHERE table_name = :table AND row_id = :rowId")
    suspend fun deleteRow(table: String, rowId: String)

    /** Keeps the oldest dead letter of every row (D160: overlapping runs of older versions filed duplicates). */
    @Query("DELETE FROM dead_letter WHERE id NOT IN (SELECT MIN(id) FROM dead_letter GROUP BY table_name, row_id)")
    suspend fun deleteDuplicates(): Int

    /** D160: the dead letters whose daily retry is due, oldest first. */
    @Query("SELECT * FROM dead_letter WHERE next_retry_at_ms <= :now ORDER BY id")
    suspend fun due(now: Long): List<DeadLetterEntity>

    /** D160 "Retry failed uploads": every dead letter is tried at the next run. */
    @Query("UPDATE dead_letter SET next_retry_at_ms = 0")
    suspend fun makeAllDue()

    /** D160: a retry that failed again; the dead letter takes this attempt's error and waits until [nextAt]. */
    @Query(
        """UPDATE dead_letter SET next_retry_at_ms = :nextAt, attempts = attempts + 1, http_status = :status,
             error_code = :code, message = :message, payload_json = :payload WHERE id = :id""",
    )
    suspend fun postpone(id: Long, nextAt: Long, status: Int?, code: String?, message: String?, payload: String?)

    /** D160: a retry that did not run for this row (another account's row); only the due time moves. */
    @Query("UPDATE dead_letter SET next_retry_at_ms = :nextAt WHERE id = :id")
    suspend fun reschedule(id: Long, nextAt: Long)
}

@Dao
interface RestTimerDao {
    @Upsert
    suspend fun upsert(row: RestTimerEntity)

    @Query("SELECT * FROM rest_timer WHERE id = :id")
    suspend fun get(id: String): RestTimerEntity?

    /** The active timer: running or overtime, newest first. */
    @Query("SELECT * FROM rest_timer WHERE state IN ('running', 'overtime') ORDER BY start_wall_ms DESC, id DESC LIMIT 1")
    suspend fun active(): RestTimerEntity?

    @Query("SELECT * FROM rest_timer WHERE session_id = :sessionId ORDER BY start_wall_ms DESC, id DESC LIMIT 1")
    fun observeLatest(sessionId: String): Flow<RestTimerEntity?>

    @Query("SELECT * FROM rest_timer WHERE session_id = :sessionId ORDER BY start_wall_ms DESC, id DESC LIMIT 1")
    suspend fun latest(sessionId: String): RestTimerEntity?

    @Query("SELECT * FROM rest_timer ORDER BY id")
    suspend fun all(): List<RestTimerEntity>

    /** Timers recovered after the process was dead at the end (ANDROID.md 12.6), for the Reliability screen (15.5). */
    @Query("SELECT COUNT(*) FROM rest_timer WHERE ended_by = 'elapsed_while_dead' AND start_wall_ms >= :sinceMs")
    fun observeRecoveredDeadSince(sinceMs: Long): Flow<Int>
}

@Dao
interface ScheduledAlarmDao {
    @Upsert
    suspend fun upsert(row: ScheduledAlarmEntity)

    @Query("DELETE FROM scheduled_alarm WHERE request_code = :requestCode")
    suspend fun delete(requestCode: Int)

    @Query("SELECT * FROM scheduled_alarm ORDER BY trigger_at_wall_ms")
    suspend fun all(): List<ScheduledAlarmEntity>
}

@Dao
interface CrashLogDao {
    @Insert
    suspend fun insert(row: CrashLogEntity)

    @Query("SELECT * FROM crash_log WHERE reported = 0 ORDER BY id")
    suspend fun unreported(): List<CrashLogEntity>

    @Query("UPDATE crash_log SET reported = 1 WHERE id = :id")
    suspend fun markReported(id: Long)

    @Query("SELECT * FROM crash_log ORDER BY id")
    suspend fun all(): List<CrashLogEntity>
}

@Dao
interface ChallengeLiveDao {
    @Upsert
    suspend fun upsert(row: ChallengeLiveSessionEntity)

    @Query("SELECT * FROM challenge_live_session WHERE session_id = :sessionId")
    suspend fun get(sessionId: String): ChallengeLiveSessionEntity?

    @Query("SELECT * FROM challenge_live_session WHERE session_id = :sessionId")
    fun observe(sessionId: String): Flow<ChallengeLiveSessionEntity?>
}

@Dao
interface FriendDao {
    @Query("SELECT * FROM friend ORDER BY name COLLATE NOCASE, friend_id")
    fun observe(): Flow<List<FriendEntity>>

    @Query("SELECT * FROM friend ORDER BY name COLLATE NOCASE, friend_id")
    suspend fun all(): List<FriendEntity>

    @Upsert
    suspend fun upsert(rows: List<FriendEntity>)

    @Query("DELETE FROM friend WHERE friend_id = :friendId")
    suspend fun delete(friendId: String)

    @Query("DELETE FROM friend")
    suspend fun clear()

    /** The list as the server has it. */
    @Transaction
    suspend fun replaceAll(rows: List<FriendEntity>) {
        clear()
        upsert(rows)
    }
}

@Dao
interface VisitDao {
    @Query("SELECT * FROM visit ORDER BY starts_ms, visit_id")
    fun observe(): Flow<List<VisitEntity>>

    @Query("SELECT * FROM visit ORDER BY starts_ms, visit_id")
    suspend fun all(): List<VisitEntity>

    @Query("SELECT * FROM visit WHERE visit_id = :visitId")
    suspend fun byId(visitId: String): VisitEntity?

    @Upsert
    suspend fun upsert(rows: List<VisitEntity>)

    @Query("DELETE FROM visit WHERE friend_id = :friendId")
    suspend fun deleteWith(friendId: String)

    @Query("DELETE FROM visit")
    suspend fun clear()

    /** The visits as the server has them. */
    @Transaction
    suspend fun replaceAll(rows: List<VisitEntity>) {
        clear()
        upsert(rows)
    }
}
