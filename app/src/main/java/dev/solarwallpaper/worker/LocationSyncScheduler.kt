package dev.solarwallpaper.worker

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object LocationSyncScheduler {

    private const val PERIODIC_WORK_NAME = "solar_wallpaper_auto_location_periodic"
    private const val IMMEDIATE_WORK_NAME = "solar_wallpaper_auto_location_immediate"

    fun schedulePeriodic(context: Context, intervalHours: Long) {
        val safeHours = intervalHours.coerceIn(1L, 24L)
        val request = PeriodicWorkRequestBuilder<LocationUpdateWorker>(
            safeHours,
            TimeUnit.HOURS
        ).build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun triggerImmediateCheck(context: Context) {
        val request = OneTimeWorkRequestBuilder<LocationUpdateWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancel(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.cancelUniqueWork(PERIODIC_WORK_NAME)
        wm.cancelUniqueWork(IMMEDIATE_WORK_NAME)
    }
}
