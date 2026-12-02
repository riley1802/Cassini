package dev.riley.jarvis.ui.shell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.data.VoiceState
import dev.riley.jarvis.ui.components.Avatar
import dev.riley.jarvis.ui.components.VoicePill
import dev.riley.jarvis.ui.theme.JarvisMotion
import dev.riley.jarvis.ui.components.JarvisIconButton
import dev.riley.jarvis.ui.components.LogoMark
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.ui.icons.JarvisIcons

/**
 * Menu on the left opens the drawer, the avatar opens Settings. In the middle sits the mark, or,
 * while voice is on, the voice pill in its place, on every tab.
 */
@Composable
fun TopBar(
    onMenu: () -> Unit,
    onAvatar: () -> Unit,
    initial: String,
    voice: VoiceState,
    onToggleMute: () -> Unit,
    onEndVoice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(horizontal = 6.dp),
    ) {
        JarvisIconButton(
            JarvisIcons.Menu, "Open menu", onMenu,
            modifier = Modifier.align(Alignment.CenterStart).testTag("menuButton"),
        )
        AnimatedContent(
            targetState = voice.active,
            transitionSpec = {
                (fadeIn(JarvisMotion.fadeIn()) + scaleIn(JarvisMotion.settle(), initialScale = 0.92f)) togetherWith
                    fadeOut(JarvisMotion.fadeOut())
            },
            contentAlignment = Alignment.Center,
            modifier = Modifier.align(Alignment.Center),
            label = "headerCenter",
        ) { active ->
            if (active) VoicePill(voice, onToggleMute = onToggleMute, onEnd = onEndVoice)
            else LogoMark()
        }
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 8.dp)
                .pressable(onClick = onAvatar, onClickLabel = "Open settings")
                .testTag("avatarButton"),
        ) { Avatar(initial) }
    }
}
