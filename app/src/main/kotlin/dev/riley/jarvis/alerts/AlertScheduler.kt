package dev.riley.jarvis.alerts

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Sets one Android alarm per [ScheduleAlert], so the phone itself notifies Riley at the time,
 * with the desktop off or no signal. The set alerts are kept in [prefs] so they can be set again
 * after the phone restarts, and so ones that are no longer wanted can be cancelled.
 */
class AlertScheduler(
    private val context: Context,
    private val prefs: SharedPreferences = context.getSharedPreferences("alerts", Context.MODE_PRIVATE),
) {
    private val alarms: AlarmManager = context.getSystemService(AlarmManager::class.java)

    /** Makes the set alarms match [alerts]: cancels the rest, sets new or changed ones. */
    @Synchronized
    fun apply(alerts: List<ScheduleAlert>) {
        val before = stored().associateBy { it.key }
        val keys = alerts.map { it.key }.toSet()
        before.values.filter { it.key !in keys }.forEach(::cancel)
        alerts.filter { before[it.key] != it }.forEach(::set)
        prefs.edit().putString(KEY, AlertStore.encode(alerts)).apply()
    }

    /** After a restart or a clock change: sets every kept alert that is still to come. */
    @Synchronized
    fun restore(now: LocalDateTime = LocalDateTime.now()) {
        val ahead = stored().filter { it.at.isAfter(now) }
        ahead.forEach(::set)
        prefs.edit().putString(KEY, AlertStore.encode(ahead)).apply()
    }

    private fun stored(): List<ScheduleAlert> = AlertStore.decode(prefs.getString(KEY, null))

    private fun set(alert: ScheduleAlert) {
        val trigger = alert.at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val pending = PendingIntent.getBroadcast(
            context, 0, intent(alert.key).apply {
                putExtra(AlertReceiver.EXTRA_KEY, alert.key)
                putExtra(AlertReceiver.EXTRA_TITLE, alert.title)
                putExtra(AlertReceiver.EXTRA_TEXT, alert.text)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Exact, and allowed through Doze. USE_EXACT_ALARM is granted at install, but if Android
        // ever refuses, an inexact alarm (within a few minutes) beats none.
        try {
            if (alarms.canScheduleExactAlarms()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
            }
        } catch (_: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
        }
    }

    private fun cancel(alert: ScheduleAlert) {
        val pending = PendingIntent.getBroadcast(
            context, 0, intent(alert.key),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        ) ?: return
        alarms.cancel(pending)
        pending.cancel()
    }

    /** One intent per alert: the key in the data URI is what tells two alarms apart. */
    private fun intent(key: String) = Intent(context, AlertReceiver::class.java)
        .setAction(AlertReceiver.ACTION)
        .setData(Uri.parse("cassini-alert://alert/" + Uri.encode(key)))

    private companion object {
        const val KEY = "scheduled"
    }
}
