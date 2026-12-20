package com.anahi.app.data.sync

import android.content.Context
import androidx.work.*
import com.anahi.app.AnahiApp
import java.util.concurrent.TimeUnit

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as AnahiApp
        if (app.settings.token() == null) return Result.success()
        return try {
            app.sync.sync(); Result.success()
        } catch (e: Exception) {
            app.settings.setSyncResult(e.message ?: e.javaClass.simpleName)
            if (runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }

    companion object {
        private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedulePeriodic(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "sync-periodic", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(net).build(),
            )
        }

        /** Sincroniza pronto (se agrupan cambios seguidos en una sola ejecución). */
        fun requestSoon(ctx: Context, delaySec: Long = 5) {
            WorkManager.getInstance(ctx).enqueueUniqueWork(
                "sync-soon", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(net).setInitialDelay(delaySec, TimeUnit.SECONDS)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build(),
            )
        }
    }
}
