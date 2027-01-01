package com.dqggg.autocheckinassistant.scheduler

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object CheckinScheduler {
    private const val PERIODIC_WORK_NAME = "automatic-checkin-periodic"
    private const val MANUAL_WORK_NAME = "automatic-checkin-manual"

    private val networkConstraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun enable(context: Context) {
        val request = PeriodicWorkRequestBuilder<CheckinWorker>(6, TimeUnit.HOURS)
            .setConstraints(networkConstraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun disable(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK_NAME)
    }

    fun runOnce(context: Context, initialDelaySeconds: Long = 0) {
        val request = OneTimeWorkRequestBuilder<CheckinWorker>()
            .setInitialDelay(initialDelaySeconds.coerceAtLeast(0), TimeUnit.SECONDS)
            // Manual checks also include local-only app recognition; do not block them on network availability.
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            MANUAL_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }
}
