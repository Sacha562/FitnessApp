package dev.fitnessapp.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * Runs one sync (ANDROID.md 7.8, 9.4): transient failures return `retry` (exponential backoff), permanent ones
 * are dead-lettered by the engine, so the periodic chain never fails.
 */
class SyncWorker(
    context: Context,
    params: WorkerParameters,
    private val engine: SyncEngine,
    /** What the app does along with the periodic run; what goes wrong there does not matter to the sync. */
    private val periodic: suspend () -> Unit = {},
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val trigger = inputData.getString(KEY_TRIGGER) ?: "worker"
        val outcome = engine.run(trigger)
        if (trigger == PERIODIC) runCatching { periodic() }
        return when (outcome) {
            RunOutcome.SUCCESS, RunOutcome.STOPPED -> Result.success()
            RunOutcome.RETRY -> Result.retry()
        }
    }

    companion object {
        const val KEY_TRIGGER = "trigger"
        const val PERIODIC = "periodic"
    }
}

/**
 * Enqueues the sync work of ANDROID.md 7.8 / 9.3; never syncs in the sandbox build (F27) or for a phone without a
 * syncing account (D152). The first request of a process while sync is enabled also makes sure the periodic run exists,
 * so an account that starts syncing mid-process (a sign-in, a move into an account, D153) gets it without a restart.
 */
class SyncScheduler(
    /** Resolved on first use, so a disabled scheduler (sandbox, tests) never touches WorkManager. */
    private val workManagerProvider: () -> WorkManager,
    private val config: SyncConfig,
    /** Read per call (D152): false in the sandbox build and for a phone without a syncing account. */
    private val isEnabled: () -> Boolean,
) {
    constructor(workManagerProvider: () -> WorkManager, config: SyncConfig, enabled: Boolean) : this(workManagerProvider, config, { enabled })

    private val enabled: Boolean get() = isEnabled()
    private val workManager: WorkManager by lazy(workManagerProvider)
    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    @Volatile
    private var periodicEnsured = false

    /** After a committed local write (debounced) or with zero delay for foreground / "Sync now". */
    fun request(trigger: String = "write", immediate: Boolean = false) {
        if (!enabled) return
        if (!periodicEnsured) ensurePeriodic()
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setInitialDelay(if (immediate) 0L else config.debounceS.toLong(), TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, config.backoffInitialS.toLong(), TimeUnit.SECONDS)
            .setInputData(workDataOf(SyncWorker.KEY_TRIGGER to trigger))
            .build()
        workManager.enqueueUniqueWork(WORK_SYNC, if (immediate) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, req)
    }

    /** Session finished: get it to the server quickly. */
    fun expedited() {
        if (!enabled) return
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, config.backoffInitialS.toLong(), TimeUnit.SECONDS)
            .setInputData(workDataOf(SyncWorker.KEY_TRIGGER to "session_finished"))
            .build()
        workManager.enqueueUniqueWork(WORK_EXPEDITED, ExistingWorkPolicy.REPLACE, req)
    }

    fun ensurePeriodic() {
        if (!enabled) return
        periodicEnsured = true
        val req = PeriodicWorkRequestBuilder<SyncWorker>(config.periodicH.toLong(), TimeUnit.HOURS, 1, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, config.backoffInitialS.toLong(), TimeUnit.SECONDS)
            .setInputData(workDataOf(SyncWorker.KEY_TRIGGER to SyncWorker.PERIODIC))
            .build()
        workManager.enqueueUniquePeriodicWork(WORK_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /**
     * Cancels every sync work already enqueued (D152): the app start calls it while the phone has no syncing account
     * (local-only, moved or signed out), the sign-out (D155), and the erase (D155) before it empties the database. A run that is
     * already executing stops at its next check of the account.
     */
    fun cancelAll() {
        periodicEnsured = false
        for (name in listOf(WORK_SYNC, WORK_EXPEDITED, WORK_PERIODIC)) workManager.cancelUniqueWork(name)
    }

    companion object {
        const val WORK_SYNC = "sync"
        const val WORK_EXPEDITED = "sync-expedited"
        const val WORK_PERIODIC = "sync-periodic"
    }
}
