package dev.riley.jarvis.alerts

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dev.riley.jarvis.MainActivity
import dev.riley.jarvis.R
import dev.riley.jarvis.data.hub.HubClient
import dev.riley.jarvis.data.hub.HubIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch

/**
 * Posts spaced food/water check-in notifications received from the hub and routes notification
 * taps directly to [MainActivity] on the Health tab.
 */
object HealthCheckinAlerts {
    const val CHANNEL_ID = "health"
    const val CHANNEL_NAME = "Health check-ins"
    const val ACTION_OPEN_HEALTH = "dev.riley.jarvis.action.OPEN_HEALTH"
    const val NOTIFICATION_ID = 2101

    fun openHealthIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_HEALTH
            putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_HEALTH)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

    fun observeHub(
        hub: HubClient,
        context: Context,
        scope: CoroutineScope,
    ) {
        scope.launch {
            hub.frames.filterIsInstance<HubIn.HealthCheckin>().collect { checkin ->
                post(context, checkin)
            }
        }
    }

    fun post(context: Context, checkin: HubIn.HealthCheckin): Boolean {
        if (!AlertReceiver.canNotify(context)) return false
        ensureChannel(context)
        val pending = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openHealthIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(checkin.title.ifBlank { "Health check-in" })
            .setContentText(checkin.body)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        return runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            true
        }.getOrDefault(false)
    }

    private fun ensureChannel(context: Context) {
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
    }
}
