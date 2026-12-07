package dev.solarwallpaper.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class TimezoneChangedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_TIMEZONE_CHANGED) {
            LocationSyncScheduler.triggerImmediateCheck(context.applicationContext)
        }
    }
}
