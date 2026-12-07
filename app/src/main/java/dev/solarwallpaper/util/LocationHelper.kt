package dev.solarwallpaper.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class SimpleCoordinates(
    val latitude: Double,
    val longitude: Double
)

object LocationHelper {

    fun hasLocationPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasBackgroundLocationPermission(context: Context): Boolean {
        if (!hasLocationPermission(context)) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    /**
     * Ruft stromsparend den groben Standort ab (bevorzugt Fused/Netzwerk-Provider,
     * geschützt durch ein 15-Sekunden-Timeout und Fallback auf LastKnownLocation).
     */
    @SuppressLint("MissingPermission")
    suspend fun fetchCoarseLocation(
        context: Context,
        timeoutMs: Long = 15_000L
    ): SimpleCoordinates? {
        if (!hasLocationPermission(context)) return null
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null

        // 1. Aktuellen groben Standort über API 30+ mit Timeout anfragen
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val provider = selectBestProvider(manager)
            if (provider != null) {
                val fresh = withTimeoutOrNull(timeoutMs) {
                    suspendCancellableCoroutine<Location?> { cont ->
                        val signal = CancellationSignal()
                        cont.invokeOnCancellation { signal.cancel() }
                        try {
                            manager.getCurrentLocation(
                                provider,
                                signal,
                                context.mainExecutor
                            ) { loc ->
                                if (cont.isActive) cont.resume(loc)
                            }
                        } catch (_: Exception) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                }
                if (fresh != null) {
                    return SimpleCoordinates(fresh.latitude, fresh.longitude)
                }
            }
        }

        // 2. Fallback: neuester bekannter Standort aus allen verfügbaren Providern
        val candidateProviders = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }

        val bestLast = candidateProviders.mapNotNull { provider ->
            try {
                manager.getLastKnownLocation(provider)
            } catch (_: Exception) {
                null
            }
        }.maxByOrNull { it.time }

        return bestLast?.let { SimpleCoordinates(it.latitude, it.longitude) }
    }

    private fun selectBestProvider(manager: LocationManager): String? {
        val allProviders = try {
            manager.allProviders
        } catch (_: Exception) {
            emptyList()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            LocationManager.FUSED_PROVIDER in allProviders &&
            manager.isProviderEnabled(LocationManager.FUSED_PROVIDER)
        ) {
            return LocationManager.FUSED_PROVIDER
        }

        return when {
            LocationManager.NETWORK_PROVIDER in allProviders &&
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            LocationManager.GPS_PROVIDER in allProviders &&
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            else -> null
        }
    }
}
