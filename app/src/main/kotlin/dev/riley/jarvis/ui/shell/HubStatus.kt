package dev.riley.jarvis.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.riley.jarvis.data.hub.HubLink
import kotlinx.coroutines.delay

/** How long the hub has been out of reach: blue for the first second, rose to three, then red. */
enum class HubStage { Blue, Rose, Red }

/** The line under the top bar while signed in but cut off from the hub. */
data class HubStatus(val stage: HubStage, val text: String)

internal const val BLUE_FOR_MS = 1_000L
internal const val ROSE_UNTIL_MS = 3_000L

internal fun hubStage(downMs: Long): HubStage = when {
    downMs < BLUE_FOR_MS -> HubStage.Blue
    downMs < ROSE_UNTIL_MS -> HubStage.Rose
    else -> HubStage.Red
}

internal fun hubText(stage: HubStage): String =
    if (stage == HubStage.Red) "Can't reach the hub. Messages wait until it's back."
    else "Reconnecting to the hub…"

/** Whether to show the line at all: not while online, and not after a stop on purpose (attempt 0). */
internal fun hubIsDown(link: HubLink): Boolean = when (link) {
    is HubLink.Online -> false
    HubLink.Connecting -> true
    is HubLink.Offline -> link.attempt != 0
}

/**
 * The status for a link. A socket the system closed while the app was in the background comes
 * back in about a second, so the first seconds are a quiet blue "Reconnecting"; only a hub that
 * stays gone for three seconds turns red. The clock runs from the first drop, across the
 * reconnect attempts, and starts again after the hub is back.
 */
@Composable
internal fun rememberHubStatus(link: HubLink): HubStatus? {
    val down = hubIsDown(link)
    var stage by remember { mutableStateOf(HubStage.Blue) }
    LaunchedEffect(down) {
        stage = HubStage.Blue
        if (down) {
            delay(BLUE_FOR_MS)
            stage = HubStage.Rose
            delay(ROSE_UNTIL_MS - BLUE_FOR_MS)
            stage = HubStage.Red
        }
    }
    return if (down) HubStatus(stage, hubText(stage)) else null
}
