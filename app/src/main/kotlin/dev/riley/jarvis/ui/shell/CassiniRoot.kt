package dev.riley.jarvis.ui.shell

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.riley.jarvis.app.AppGraph
import dev.riley.jarvis.data.hub.HubLink
import dev.riley.jarvis.data.hub.Passkeys
import dev.riley.jarvis.ui.signin.SignInScreen
import dev.riley.jarvis.ui.signin.SignInStage
import dev.riley.jarvis.ui.signin.SignInViewModel
import dev.riley.jarvis.ui.theme.JarvisMotion

/**
 * Sign-in first, then the app. A dropped connection doesn't send Riley back here: the app stays
 * up with a "reconnecting" line, and only a sign-in the hub no longer accepts returns here.
 */
@Composable
fun CassiniRoot(graph: AppGraph, passkeys: Passkeys, openTab: Tab? = null, onTabOpened: () -> Unit = {}) {
    val signIn = viewModel { SignInViewModel(graph.hub) }
    val ui by signIn.ui.collectAsStateWithLifecycle()
    val link by graph.hub.link.collectAsStateWithLifecycle()
    AnimatedContent(
        targetState = ui.stage == SignInStage.Done,
        transitionSpec = { fadeIn(JarvisMotion.fadeIn()) togetherWith fadeOut(JarvisMotion.fadeOut()) },
        label = "signedIn",
    ) { signedIn ->
        if (signedIn) {
            JarvisApp(graph, hubNote = hubNote(link), openTab = openTab, onTabOpened = onTabOpened)
        } else {
            SignInScreen(signIn, passkeys, deviceName = Build.MODEL ?: "Phone", ui = ui)
        }
    }
}

/** One line under the top bar while signed in but cut off from the hub, else nothing. */
internal fun hubNote(link: HubLink): String? = when (link) {
    is HubLink.Online -> null
    HubLink.Connecting -> "Reconnecting to the hub…"
    is HubLink.Offline -> if (link.attempt == 0) null else "Can't reach the hub. Messages wait until it's back."
}
