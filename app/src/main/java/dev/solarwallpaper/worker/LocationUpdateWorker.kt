package dev.solarwallpaper.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.solarwallpaper.data.SettingsRepository
import dev.solarwallpaper.util.GeoMath
import dev.solarwallpaper.util.LocationHelper
import kotlinx.coroutines.flow.first

/**
 * Periodischer Hintergrund-Worker (WorkManager), der auf Reisen stromsparend den groben
 * Standort abfragt und die gespeicherten Koordinaten automatisch aktualisiert, sobald eine
 * spürbare Ortsveränderung (>= 20 km) erkannt wird.
 */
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

        val isDefaultFallback = settings.locationLabel == "Mitteleuropa (Standard)"
        if (isDefaultFallback || distanceKm >= MIN_TRAVEL_DISTANCE_KM) {
            repo.setLocation(
                latitude = coords.latitude,
                longitude = coords.longitude,
                label = "Auto-Standort (Hintergrund)",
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
