package dev.fitnessapp.app.maintenance

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.notify.Channels
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * `daily-maintenance` (ANDROID.md 7.8) as far as M1b needs it: N-SYNC when more rows were rejected than at the last
 * such notice (D160) or changes have waited for upload longer than `sync.staleNoticeDays`, at most once per day and
 * only while the account syncs (D152); a late or skipped run is harmless. The monthly export reminder N-EXPORT was removed (D128). Challenge tick synthesis runs first (7.8, CHALLENGE_ENGINE 4.6); the calendar and habit
 * reminders join this job later in M2b.
 */
class MaintenanceWorker(context: Context, params: WorkerParameters, private val c: AppContainer) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { run(System.currentTimeMillis()) }
        return Result.success()
    }

    suspend fun run(nowMs: Long) {
        if (c.writeContext.userId() == null) return
        runCatching { c.challenges.catchUp(java.time.Instant.ofEpochMilli(nowMs)) }
        // A challenge session held back for its completion event is estimated once the wait is over (M3.2).
        runCatching { c.estimation.run() }
        c.reminders.recompute()
        // ANDROID 16.4: the 05:00 run reads the calendar and writes the (possibly new) current and next week.
        runCatching { c.calendar.refresh("maintenance") }
        // D152/D153: N-SYNC only for an account that syncs. A local-only phone queues nothing, and a moved one keeps the
        // old server's outbox entries until its data moves (the move clears them), which would read as "not uploaded".
        if (!c.syncActive()) return
        val today = LocalDate.now(ZONE).toString()
        val dead = c.db.deadLetters().all().size
        // D160: a drop (a retry uploaded rows) lowers the mark, so a later new failure notifies again.
        val notified = minOf(c.settings.lastSyncNoticeDeadLetters, dead)
        c.settings.lastSyncNoticeDeadLetters = notified
        val notice = Maintenance.syncNotice(
            nowMs = nowMs,
            deadLetters = dead,
            notifiedDeadLetters = notified,
            oldestOutboxMs = c.db.outbox().oldestEnqueuedAt(),
            staleDays = c.platformConfig.syncStaleNoticeDays,
        )
        notice?.let { n ->
            if (c.settings.lastSyncNoticeDate != today) {
                c.settings.lastSyncNoticeDate = today
                if (n.retry) c.settings.lastSyncNoticeDeadLetters = dead
                if (c.notifications.postSyncNotice(n.text, n.retry)) c.fgsEvent("notification_posted", mapOf("notification_id" to "N-SYNC", "channel" to Channels.APP_STATUS))
            }
        }
    }

    companion object {
        private const val NAME = "daily-maintenance"
        private val ZONE: ZoneId = ZoneId.of("Europe/Amsterdam")

        /** Daily at about 05:00 in the profile zone (ANDROID.md 7.8). */
        fun ensureScheduled(context: Context) {
            val now = ZonedDateTime.now(ZONE)
            var next = now.withHour(5).withMinute(0).withSecond(0).withNano(0)
            if (!next.isAfter(now)) next = next.plusDays(1)
            val req = PeriodicWorkRequestBuilder<MaintenanceWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(Duration.between(now, next).toMillis(), TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}

/** The reminder rule of [MaintenanceWorker], pure for tests: the N-SYNC notice, or null when nothing is new. */
object Maintenance {
    /** N-SYNC's text; [retry] adds the "Retry" action (dead letters only, D160). */
    data class SyncNotice(val text: String, val retry: Boolean)

    /**
     * Dead letters notify when there are more than [notifiedDeadLetters], the count of the last such notice (D160);
     * otherwise an outbox entry older than [staleDays] does (UX 18).
     */
    fun syncNotice(nowMs: Long, deadLetters: Int, notifiedDeadLetters: Int, oldestOutboxMs: Long?, staleDays: Int): SyncNotice? {
        val dayMs = 86_400_000L
        return when {
            deadLetters > notifiedDeadLetters ->
                SyncNotice("$deadLetters change${if (deadLetters == 1) "" else "s"} could not be uploaded", retry = true)
            oldestOutboxMs != null && nowMs - oldestOutboxMs >= staleDays * dayMs ->
                SyncNotice("Changes have not been uploaded for ${(nowMs - oldestOutboxMs) / dayMs} days", retry = false)
            else -> null
        }
    }
}
