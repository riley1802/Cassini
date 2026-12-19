package dev.riley.jarvis.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.riley.jarvis.ui.theme.JarvisMotion
import dev.riley.jarvis.ui.theme.JarvisShapes
import dev.riley.jarvis.ui.theme.JarvisTheme
import dev.riley.jarvis.ui.theme.metal

/**
 * Click with a small spring "press" scale instead of a ripple, the way the reference app
 * reacts to touches. [interactionSource] is shared so the scale follows the finger exactly.
 */
fun Modifier.pressable(
    onClick: () -> Unit,
    enabled: Boolean = true,
    role: Role = Role.Button,
    pressedScale: Float = 0.94f,
    onClickLabel: String? = null,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) pressedScale else 1f, JarvisMotion.press(), label = "press")
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            role = role,
            onClickLabel = onClickLabel,
            onClick = onClick,
        )
}

/**
 * Chamfered icon button: plain (no fill), tonal or outlined (dark steel), solid and accent
 * (silver, like send), or edged (dark steel with a blue outline, like Add to chat).
 */
enum class ButtonStyle { Plain, Tonal, Outlined, Solid, Accent, Edged }

@Composable
fun JarvisIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ButtonStyle = ButtonStyle.Plain,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    enabled: Boolean = true,
    /** Draws the icon in this colour instead of the style's own. */
    tint: Color? = null,
) {
    val c = JarvisTheme.colors
    val shape = JarvisShapes.button
    val (fill, styleFg) = when (style) {
        ButtonStyle.Plain -> null to c.textPrimary
        ButtonStyle.Tonal, ButtonStyle.Outlined, ButtonStyle.Edged -> metal(c.steelTop, c.steelBottom) to c.textPrimary
        ButtonStyle.Solid, ButtonStyle.Accent -> metal(c.chromeTop, c.chromeBottom) to c.onChrome
    }
    val fg = tint ?: styleFg
    val edge: Brush? = when (style) {
        ButtonStyle.Tonal -> SolidColor(c.outline)
        ButtonStyle.Outlined -> SolidColor(c.outlineStrong)
        ButtonStyle.Edged -> c.accentSpec.edgeBrush
        else -> null
    }
    val edgeWidth = if (style == ButtonStyle.Edged) 1.5.dp else 1.dp
    Box(
        modifier = modifier
            .size(size)
            .pressable(onClick = onClick, enabled = enabled)
            .clip(shape)
            .then(if (fill != null) Modifier.background(fill, alpha = if (enabled) 1f else 0.4f) else Modifier)
            .then(if (edge != null) Modifier.border(edgeWidth, edge, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = if (enabled) fg else fg.copy(alpha = 0.4f), modifier = Modifier.size(iconSize))
    }
}

/** The letter avatar in the top-right corner. */
@Composable
fun Avatar(initial: String, modifier: Modifier = Modifier, size: Dp = 32.dp) {
    val c = JarvisTheme.colors
    Box(
        modifier
            .size(size)
            .clip(JarvisShapes.button)
            .background(metal(c.steelTop, c.steelBottom))
            .border(1.dp, c.outline, JarvisShapes.button),
        contentAlignment = Alignment.Center,
    ) {
        Text(initial.take(1).uppercase(), color = c.textPrimary, fontSize = (size.value * 0.42f).sp)
    }
}
