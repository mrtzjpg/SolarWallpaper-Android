package dev.solarwallpaper.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Reagiert sofort auf einen Zeitzonenwechsel (z. B. nach der Landung oder Grenzüberfahrt)
 * und stößt eine einmalige Hintergrund-Standortprüfung an.
 */
class TimezoneChangedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_TIMEZONE_CHANGED) {
            LocationSyncScheduler.triggerImmediateCheck(context.applicationContext)
        }
    }
}
