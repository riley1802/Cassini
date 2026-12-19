package dev.riley.jarvis.ui.settings

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.riley.jarvis.data.voice.SpeechModel
import dev.riley.jarvis.ui.theme.JarvisTheme

/** Asked before a speech model downloads over mobile data (Riley's rule: ask when not on Wi-Fi). */
@Composable
fun MeteredDownloadDialog(model: SpeechModel, onAllow: () -> Unit, onDecline: () -> Unit) {
    val c = JarvisTheme.colors
    AlertDialog(
        onDismissRequest = onDecline,
        containerColor = c.panelTop,
        title = { Text("Download ${model.label}?", style = JarvisTheme.type.headerTitle, color = c.textPrimary) },
        text = {
            Text(
                "It's ${model.sizeMb} MB and you're not on Wi-Fi. Download it over mobile data?",
                style = JarvisTheme.type.body,
                color = c.textSecondary,
            )
        },
        confirmButton = {
            TextButton(onClick = onAllow, modifier = Modifier.testTag("meteredAllow")) {
                Text("Download", style = JarvisTheme.type.bodyStrong, color = c.textPrimary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDecline, modifier = Modifier.testTag("meteredDecline")) {
                Text("Not now", style = JarvisTheme.type.body, color = c.textSecondary)
            }
        },
        modifier = Modifier.testTag("meteredDialog"),
    )
}
