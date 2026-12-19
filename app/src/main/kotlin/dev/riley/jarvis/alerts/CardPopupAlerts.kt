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
 * Posts a Cards pop-up from the hub and routes the tap to the Cards tab with that card's page open.
 * Same channel pattern as [HealthCheckinAlerts].
 */
object CardPopupAlerts {
    const val CHANNEL_ID = "cards"
    const val CHANNEL_NAME = "Cards"
    const val ACTION_OPEN_CARD = "dev.riley.jarvis.action.OPEN_CARD"
    const val NOTIFICATION_ID = 2201

    fun openCardIntent(context: Context, cardId: String): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_CARD
            putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_CARDS)
            putExtra(MainActivity.EXTRA_OPEN_CARD, cardId)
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
            hub.frames.filterIsInstance<HubIn.CardPopup>().collect { popup ->
                post(context, popup)
            }
        }
    }

    fun post(context: Context, popup: HubIn.CardPopup): Boolean {
        if (!AlertReceiver.canNotify(context)) return false
        ensureChannel(context)
        val pending = PendingIntent.getActivity(
            context,
            popup.id.hashCode(),
            openCardIntent(context, popup.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(popup.title.ifBlank { "Card" })
            .setContentText(popup.summary)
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
