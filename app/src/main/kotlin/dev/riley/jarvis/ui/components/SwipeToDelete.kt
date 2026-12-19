package dev.riley.jarvis.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisShapes
import dev.riley.jarvis.ui.theme.JarvisTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// Shared by Tasks and Schedule: swipe a row away, then a few seconds to bring it back.

/**
 * Swipe a row left to delete it. Past 40% of the row's width (or a quick flick) it slides off
 * and [onDelete] runs; short of that it springs back. Rows that can't be deleted don't move.
 */
@Composable
fun SwipeToDelete(
    enabled: Boolean,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        Box(modifier) { content() }
        return
    }
    val c = JarvisTheme.colors
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(0) }
    Box(modifier.onSizeChanged { width = it.width }.clipToBounds()) {
        Row(
            Modifier.matchParentSize().background(c.danger).padding(end = 20.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(JarvisIcons.Trash, null, tint = c.background, modifier = Modifier.size(20.dp))
        }
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .background(c.background)
                .draggable(
                    rememberDraggableState { delta ->
                        scope.launch { offset.snapTo((offset.value + delta).coerceIn(-width.toFloat(), 0f)) }
                    },
                    Orientation.Horizontal,
                    onDragStopped = { velocity ->
                        if (width > 0 && (offset.value < -width * 0.4f || velocity < -2_000f)) {
                            offset.animateTo(-width.toFloat(), tween(150))
                            onDelete()
                        } else {
                            offset.animateTo(0f, spring())
                        }
                    },
                )
                .semantics {
                    customActions = listOf(CustomAccessibilityAction("Delete") { onDelete(); true })
                },
        ) { content() }
    }
}

@Composable
fun UndoBar(title: String, onUndo: () -> Unit, verb: String = "Deleted") {
    val c = JarvisTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(JarvisShapes.field)
            .background(c.surfaceRaised)
            .padding(start = 16.dp, end = 4.dp)
            .heightIn(min = 44.dp)
            .testTag("undoBar"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "$verb \u201C$title\u201D",
            style = JarvisTheme.type.body,
            color = c.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            "Undo",
            style = JarvisTheme.type.bodyStrong,
            color = c.accent,
            modifier = Modifier
                .pressable(onClick = onUndo)
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .testTag("undoDelete"),
        )
    }
}
