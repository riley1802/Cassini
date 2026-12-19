package dev.riley.jarvis

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import dev.riley.jarvis.alerts.AlertReceiver
import dev.riley.jarvis.app.JarvisApplication
import dev.riley.jarvis.data.hub.CredentialPasskeys
import dev.riley.jarvis.ui.shell.CassiniRoot
import dev.riley.jarvis.ui.shell.Tab
import dev.riley.jarvis.ui.theme.JarvisTheme

class MainActivity : ComponentActivity() {
    /** A tab to switch to, set when Cassini is opened from a Schedule alert. */
    private val openTab = mutableStateOf<Tab?>(null)
    /** A card whose full page should open, set when Cassini is opened from a Cards pop-up. */
    private val openCard = mutableStateOf<String?>(null)

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val graph = (application as JarvisApplication).graph
        val passkeys = CredentialPasskeys(this)
        if (savedInstanceState == null) {
            openTab.value = tabFrom(intent)
            openCard.value = intent.getStringExtra(EXTRA_OPEN_CARD)
        }
        AlertReceiver.ensureChannel(this)
        askForNotifications()
        setContent {
            JarvisTheme {
                CassiniRoot(
                    graph,
                    passkeys,
                    openTab = openTab.value,
                    openCard = openCard.value,
                    onTabOpened = {
                        openTab.value = null
                        openCard.value = null
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        tabFrom(intent)?.let { openTab.value = it }
        intent.getStringExtra(EXTRA_OPEN_CARD)?.let { openCard.value = it }
    }

    /**
     * Schedule alerts need Android's notification permission. Android shows its own Allow
     * prompt; after it has been turned down twice it stops showing, and the switch is then in
     * Android's settings for Cassini.
     */
    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT < 33) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun tabFrom(intent: Intent?): Tab? =
        tabForOpenExtra(intent?.getStringExtra(EXTRA_OPEN_TAB))

    companion object {
        const val EXTRA_OPEN_TAB = "open_tab"
        const val EXTRA_OPEN_CARD = "open_card"
        const val TAB_SCHEDULE = "schedule"
        const val TAB_HEALTH = "health"
        const val TAB_CARDS = "cards"

        fun tabForOpenExtra(value: String?): Tab? = when (value) {
            TAB_SCHEDULE -> Tab.Schedule
            TAB_HEALTH -> Tab.Health
            TAB_CARDS -> Tab.Cards
            else -> null
        }
    }
}
