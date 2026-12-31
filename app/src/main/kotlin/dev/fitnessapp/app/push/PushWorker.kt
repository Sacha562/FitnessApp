package dev.fitnessapp.app.push

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.fitnessapp.app.AppContainer
import java.util.concurrent.TimeUnit

/** `visit-news` (ANDROID 7.8): reads what a message was about when that did not work at once, for want of a connection or of time. */
class PushWorker(context: Context, params: WorkerParameters, private val c: AppContainer) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = if (c.push.look() || runAttemptCount >= TRIES) Result.success() else Result.retry()

    companion object {
        private const val NAME = "visit-news"
        private const val TRIES = 5
        private const val BACKOFF_S = 30L

        fun enqueue(context: Context) {
            val work = OneTimeWorkRequestBuilder<PushWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_S, TimeUnit.SECONDS)
                .build()
            // After one that runs already: it may have read the visits before this news was there.
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, work)
        }
    }
}
