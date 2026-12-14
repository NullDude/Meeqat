package com.meeqat.prayer.notify

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Safety net: every three hours make sure the next alert is scheduled. The OS can drop alarms in rare cases, and an
 * alarm that was dropped used to wait up to twelve hours to be put back; three hours is short enough that the next
 * prayer is still covered.
 */
class RescheduleWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        AlarmScheduler.reschedule(applicationContext)
        return Result.success()
    }

    companion object {
        fun enqueue(context: Context) {
            val req = PeriodicWorkRequestBuilder<RescheduleWorker>(3, TimeUnit.HOURS).build()
            // UPDATE, not KEEP: an install that already has the twelve-hour job must be given the new interval instead of
            // keeping the old one for ever. The unique name stays the same, so there is still exactly one job.
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork("meeqat_reschedule", ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}
