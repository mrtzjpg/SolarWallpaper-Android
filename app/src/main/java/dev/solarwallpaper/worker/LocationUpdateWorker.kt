package dev.solarwallpaper.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.solarwallpaper.data.LocationSource
import dev.solarwallpaper.data.SettingsRepository
import dev.solarwallpaper.util.GeoMath
import dev.solarwallpaper.util.LocationHelper
import kotlinx.coroutines.flow.first

class LocationUpdateWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = SettingsRepository(applicationContext)
        val settings = repo.settingsFlow.first()

        if (!settings.autoLocationEnabled) {
            return Result.success()
        }

        if (!LocationHelper.hasBackgroundLocationPermission(applicationContext)) {
            return Result.success()
        }

        val coords = LocationHelper.fetchCoarseLocation(applicationContext)
            ?: return Result.success()

        val nowMs = System.currentTimeMillis()
        val distanceKm = GeoMath.haversineDistanceKm(
            lat1 = settings.latitude,
            lon1 = settings.longitude,
            lat2 = coords.latitude,
            lon2 = coords.longitude
        )

        if (settings.locationSource == LocationSource.DEFAULT || distanceKm >= MIN_TRAVEL_DISTANCE_KM) {
            repo.setLocation(
                latitude = coords.latitude,
                longitude = coords.longitude,
                source = LocationSource.AUTO_BACKGROUND,
                checkedAtMs = nowMs
            )
        } else {
            repo.recordAutoLocationCheck(nowMs)
        }

        return Result.success()
    }

    companion object {
        const val MIN_TRAVEL_DISTANCE_KM = 20.0
    }
}
