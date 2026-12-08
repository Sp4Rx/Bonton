package com.example.data.sync.cloud

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.ui.OndaContainer
import java.util.concurrent.TimeUnit

/**
 * Periodic encrypted backup to the user's self-hosted Cloudflare Worker.
 *
 * Runs roughly every [BackgroundBackupScheduler.INTERVAL_HOURS] hours, only when the phone
 * is online and the battery isn't low. Every run is one batched request per group, which
 * keeps usage far inside Cloudflare's free tier.
 */
class BackgroundBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = OndaContainer.get(applicationContext)
        return when (container.cloudSyncManager.syncAllGroups()) {
            is CloudSyncOutcome.Success -> Result.success()
            // Not configured or daily quota hit: nothing useful to retry until next period.
            is CloudSyncOutcome.NotConfigured -> Result.success()
            is CloudSyncOutcome.QuotaPaused -> Result.success()
            is CloudSyncOutcome.Failure -> if (runAttemptCount < 3) Result.retry() else Result.success()
        }
    }
}

object BackgroundBackupScheduler {
    const val UNIQUE_WORK_NAME = "bonton_periodic_backup"
    const val INTERVAL_HOURS = 6L

    fun buildConstraints(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()

    fun apply(context: Context, enabled: Boolean) {
        val workManager = WorkManager.getInstance(context)
        if (!enabled) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<BackgroundBackupWorker>(INTERVAL_HOURS, TimeUnit.HOURS)
            .setConstraints(buildConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}
