package dev.riley.jarvis.ui.shell

import dev.riley.jarvis.R
import androidx.compose.ui.res.stringResource
import dev.riley.jarvis.ui.theme.JarvisShapes
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.data.Channel
import dev.riley.jarvis.ui.components.LogoMark
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisMotion
import dev.riley.jarvis.ui.theme.JarvisTheme
import kotlinx.coroutines.launch

private const val DrawerFraction = 0.8f
private val EdgeGrab = 20.dp
private val OpenCorner = 6.dp

/**
 * The page's corner radius at drawer [progress]. The settle spring dips a hair below 0 as the
 * drawer closes, and a negative corner throws while drawing, so progress is held to 0..1 here.
 */
internal fun drawerCorner(progress: Float): Dp = OpenCorner * progress.coerceIn(0f, 1f)

/**
 * The side drawer the way the reference does it: the menu does not slide over the page, the page
 * itself slides right, rounds its corners and gains a hairline border, revealing the menu beneath.
 * Drag the page to close, drag from the left edge to open; back closes it.
 */
@Composable
fun DrawerLayout(
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    drawer: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val progress = remember { Animatable(if (open) 1f else 0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(open) { progress.animateTo(if (open) 1f else 0f, JarvisMotion.settle()) }
    BackHandler(enabled = open) { onOpenChange(false) }

    BoxWithConstraints(Modifier.fillMaxSize().background(JarvisTheme.colors.background)) {
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() } * DrawerFraction
        val dragState = rememberDraggableState { delta ->
            scope.launch { progress.snapTo((progress.value + delta / widthPx).coerceIn(0f, 1f)) }
        }
        fun release(velocity: Float) {
            val target = when {
                velocity > 900f -> true
                velocity < -900f -> false
                else -> progress.value > 0.5f
            }
            if (target != open) onOpenChange(target)
            else scope.launch { progress.animateTo(if (target) 1f else 0f, JarvisMotion.settle(), velocity / widthPx) }
        }

        Box(
            Modifier
                .fillMaxHeight()
                .width(maxWidth * DrawerFraction)
                .graphicsLayer { alpha = progress.value; translationX = -(1f - progress.value) * widthPx * 0.15f }
                .testTag("drawer"),
        ) { drawer() }

        val radius = drawerCorner(progress.value)
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = progress.value * widthPx }
                .clip(RoundedCornerShape(radius))
                .then(
                    if (progress.value > 0f) Modifier.border(1.dp, JarvisTheme.colors.outline, RoundedCornerShape(radius))
                    else Modifier,
                )
                .testTag("drawerContent"),
        ) {
            content()
            if (progress.value > 0f) {
                // While open, the page is a big "close" target and a drag handle.
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(JarvisTheme.colors.scrim.copy(alpha = 0.35f * progress.value))
                        .clickable(remember { MutableInteractionSource() }, indication = null) { onOpenChange(false) }
                        .draggable(dragState, Orientation.Horizontal, onDragStopped = { release(it) }),
                )
            } else {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(EdgeGrab)
                        .draggable(dragState, Orientation.Horizontal, onDragStopped = { release(it) })
                        .testTag("drawerEdge"),
                )
            }
        }
    }
}

/** What the drawer lists: the app's name, then each channel, Everything first. */
@Composable
fun DrawerMenu(
    channels: List<Channel>,
    selectedChannel: Long,
    onSelect: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = JarvisTheme.colors
    Column(
        modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            LogoMark(size = 26.dp)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.app_name), style = JarvisTheme.type.headerTitle, color = c.textPrimary)
        }
        Spacer(Modifier.height(8.dp))
        channels.forEach { ch ->
            val everything = ch.id == Channel.EVERYTHING_ID
            DrawerItem(
                title = ch.name,
                subtitle = if (everything) "All your chats in one place" else null,
                selected = selectedChannel == ch.id,
                leading = {
                    if (everything) LogoMark(size = 22.dp)
                    else Icon(JarvisIcons.Cube, null, tint = c.link, modifier = Modifier.size(20.dp))
                },
                onClick = { onSelect(ch.id) },
                indent = !everything,
            )
        }
        // No "New channel" row yet: Riley wants only Everything for now (Dec 1).
    }
}

@Composable
private fun DrawerItem(
    title: String,
    selected: Boolean,
    leading: @Composable () -> Unit,
    onClick: () -> Unit,
    subtitle: String? = null,
    indent: Boolean = false,
) {
    val c = JarvisTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = if (indent) 18.dp else 0.dp, top = 2.dp, bottom = 2.dp)
            .pressable(onClick = onClick, pressedScale = 0.98f)
            .clip(JarvisShapes.card)
            .background(if (selected) c.surfaceRaised else c.background)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("drawerItem:$title"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = JarvisTheme.type.bodyStrong, color = c.textPrimary)
            if (subtitle != null) Text(subtitle, style = JarvisTheme.type.caption, color = c.textSecondary)
        }
    }
}
