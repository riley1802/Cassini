package dev.riley.jarvis.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Android forgets every alarm when the phone restarts or the app is updated, and a clock or time
 * zone change moves when they fire. This sets the kept alerts again in each case.
 */
class RestoreAlertsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, // "android.intent.action.TIME_SET"
            Intent.ACTION_TIMEZONE_CHANGED,
            -> AlertScheduler(context.applicationContext).restore()
        }
    }
}
