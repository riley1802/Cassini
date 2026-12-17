package dev.riley.jarvis.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.ui.theme.JarvisMotion
import dev.riley.jarvis.ui.theme.JarvisShapes
import dev.riley.jarvis.ui.theme.JarvisTheme
import kotlinx.coroutines.launch

/** How far (fraction of its height) or how fast (px/s) a drag must go to close a sheet. */
private const val DismissFraction = 0.25f
private const val DismissVelocity = 1800f

/**
 * A bottom sheet that behaves like the reference: it rises on a spring, the page behind dims,
 * it follows the finger when dragged down (from the handle, or from the content once that is
 * scrolled to the top), and it either snaps back or slides away depending on distance and
 * speed. The system back gesture closes it too.
 *
 * [fullHeight] sheets (Settings, Sessions) leave [topGap] of the page showing; others wrap
 * their content (the Add to chat sheet).
 */
@Composable
fun JarvisSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    fullHeight: Boolean = true,
    topGap: Dp = 56.dp,
    tag: String = "sheet",
    content: @Composable ColumnScope.() -> Unit,
) {
    var rendered by remember { mutableStateOf(visible) }
    var sheetHeight by remember { mutableStateOf(0f) }
    val offset = remember { Animatable(Float.MAX_VALUE) }
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)

    LaunchedEffect(visible) {
        if (visible) {
            rendered = true
            // Reopened while it was still closing: rise from wherever it is.
            if (offset.value != Float.MAX_VALUE) offset.animateTo(0f, JarvisMotion.settle())
        } else if (rendered) {
            offset.animateTo(sheetHeight.coerceAtLeast(1f), tween(200, easing = JarvisMotion.ExitEasing))
            offset.snapTo(Float.MAX_VALUE)
            rendered = false
        }
    }
    // Open once the sheet knows its height, so it starts exactly below the screen edge. Safe to
    // run again: if this effect is restarted while the sheet is sliding in (it was, on the Fold,
    // and the sheet then stayed parked off-screen for good), it carries on from where it is.
    val heightKnown = sheetHeight > 0f
    LaunchedEffect(rendered, visible, heightKnown) {
        if (rendered && visible && heightKnown) {
            if (offset.value == Float.MAX_VALUE) offset.snapTo(sheetHeight)
            offset.animateTo(0f, JarvisMotion.settle())
        }
    }
    if (!rendered) return
    BackHandler(enabled = visible) { dismiss() }

    fun settle(velocity: Float) {
        scope.launch {
            if (offset.value > sheetHeight * DismissFraction || velocity > DismissVelocity) dismiss()
            else offset.animateTo(0f, JarvisMotion.settle(), initialVelocity = velocity)
        }
    }

    // Lets a scrolled list hand its leftover downward drag to the sheet, and take it back on the way up.
    val nested = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < 0 && offset.value > 0f && offset.value != Float.MAX_VALUE) {
                    val next = (offset.value + available.y).coerceAtLeast(0f)
                    val used = next - offset.value
                    scope.launch { offset.snapTo(next) }
                    return Offset(0f, used)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0 && source == NestedScrollSource.UserInput) {
                    scope.launch { offset.snapTo(offset.value + available.y) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (offset.value > 0f && offset.value != Float.MAX_VALUE) {
                    settle(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val progress = if (sheetHeight > 0f && offset.value != Float.MAX_VALUE) {
            (1f - offset.value / sheetHeight).coerceIn(0f, 1f)
        } else 0f
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress }
                .background(JarvisTheme.colors.scrim.copy(alpha = 0.55f))
                .clickable(remember { MutableInteractionSource() }, indication = null) { dismiss() }
                .testTag("${tag}Scrim"),
        )
        Column(
            modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(if (fullHeight) Modifier.padding(top = topGap).fillMaxSize() else Modifier.wrapContentHeight())
                .onSizeChanged { sheetHeight = it.height.toFloat() }
                .graphicsLayer {
                    val unplaced = offset.value == Float.MAX_VALUE
                    translationY = if (unplaced) sheetHeight else offset.value
                    alpha = if (unplaced) 0f else 1f
                }
                .clip(JarvisShapes.sheet)
                .background(JarvisTheme.colors.sheet)
                .nestedScroll(nested)
                .navigationBarsPadding()
                .testTag(tag),
        ) {
            // Drag handle area: the whole strip is grabbable, not just the little bar.
            Box(
                Modifier
                    .fillMaxWidth()
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { delta ->
                            scope.launch { offset.snapTo((offset.value + delta).coerceAtLeast(0f)) }
                        },
                        onDragStopped = { velocity -> settle(velocity) },
                    )
                    .padding(vertical = 10.dp)
                    .testTag("${tag}Handle"),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(width = 36.dp, height = 4.dp)
                        .clip(JarvisShapes.pill)
                        .background(JarvisTheme.colors.outlineStrong),
                )
            }
            content()
        }
    }
}
