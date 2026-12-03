package dev.riley.jarvis.ui.tasks

import androidx.compose.foundation.border
import dev.riley.jarvis.ui.theme.metal
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.data.JarvisTask
import dev.riley.jarvis.data.TaskStatus
import dev.riley.jarvis.ui.components.JarvisIconButton
import dev.riley.jarvis.ui.components.ButtonStyle
import dev.riley.jarvis.ui.components.StatusRing
import dev.riley.jarvis.ui.components.label
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisShapes
import dev.riley.jarvis.ui.theme.JarvisTheme

@Composable
fun TasksScreen(
    tasks: List<JarvisTask>,
    filter: TaskFilter,
    draft: String,
    onFilter: (TaskFilter) -> Unit,
    onDraftChange: (String) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    onToggleDone: (JarvisTask) -> Unit = {},
    onDelete: (JarvisTask) -> Unit = {},
    held: JarvisTask? = null,
    onUndo: () -> Unit = {},
    notice: String? = null,
) {
    val c = JarvisTheme.colors
    // Ages on the rows ("2m", "1h") move on by themselves.
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = Instant.now()
        }
    }
    Column(modifier.fillMaxSize().testTag("tasksScreen")) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TaskFilter.entries.forEach { f ->
                val color by animateColorAsState(if (f == filter) c.textPrimary else c.textTertiary, label = "filter")
                Text(
                    f.name,
                    style = JarvisTheme.type.screenTitle,
                    color = color,
                    modifier = Modifier
                        .padding(end = 16.dp)
                        .pressable(onClick = { onFilter(f) }, role = Role.Tab)
                        .testTag("filter${f.name}"),
                )
            }
            Spacer(Modifier.weight(1f))
            JarvisIconButton(JarvisIcons.Search, "Search tasks", onClick = {})
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            if (notice != null) {
                item(key = "notice") {
                    Text(
                        notice,
                        style = JarvisTheme.type.caption,
                        color = c.textSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).testTag("tasksNotice"),
                    )
                }
            }
            if (tasks.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "Nothing on your plate.",
                        style = JarvisTheme.type.body,
                        color = c.textSecondary,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }
            items(tasks, key = { it.id }) { task ->
                SwipeToDelete(
                    enabled = task.mine,
                    onDelete = { onDelete(task) },
                    modifier = Modifier.animateItem(),
                ) {
                    TaskRow(task, now, onToggleDone = { onToggleDone(task) })
                }
            }
        }
        AnimatedVisibility(held != null, enter = fadeIn(), exit = fadeOut()) {
            UndoBar(held?.title.orEmpty(), onUndo)
        }
        AddTaskBar(draft, onDraftChange, onAdd)
    }
}

/**
 * Swipe a row left to delete it. Past 40% of the row's width (or a quick flick) it slides off
 * and [onDelete] runs; short of that it springs back. Rows that can't be deleted don't move.
 */
@Composable
private fun SwipeToDelete(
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
private fun UndoBar(title: String, onUndo: () -> Unit) {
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
            "Deleted \u201C$title\u201D",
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

/** "now", "5m", "3h", "2d": how long ago a task last changed. */
fun relativeAge(then: Instant, now: Instant): String {
    val d = Duration.between(then, now)
    return when {
        d.toMinutes() < 1 -> "now"
        d.toHours() < 1 -> "${d.toMinutes()}m"
        d.toDays() < 1 -> "${d.toHours()}h"
        else -> "${d.toDays()}d"
    }
}

@Composable
private fun TaskRow(task: JarvisTask, now: Instant, onToggleDone: () -> Unit, modifier: Modifier = Modifier) {
    val c = JarvisTheme.colors
    val statusColor = when (task.status) {
        TaskStatus.Todo -> c.textSecondary
        TaskStatus.NeedsInput -> c.statusNeedsInput
        TaskStatus.ReadyForReview, TaskStatus.Done -> c.statusReady
        TaskStatus.Working -> c.statusWorking
        TaskStatus.WaitingOnSomeone -> c.statusWaiting
    }
    Row(
        modifier
            .fillMaxWidth()
            .pressable(onClick = {}, pressedScale = 0.985f)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("task:${task.title}"),
        verticalAlignment = Alignment.Top,
    ) {
        // The ring is the tick box: a 32 dp target, drawn so the ring sits where it always has.
        Box(
            Modifier
                .offset(x = (-7).dp, y = (-4).dp)
                .size(32.dp)
                .pressable(onClick = onToggleDone, role = Role.Checkbox, onClickLabel = if (task.status == TaskStatus.Done) "Mark not done" else "Mark done")
                .semantics { stateDescription = if (task.status == TaskStatus.Done) "Done" else "Not done" }
                .testTag("ring:${task.title}"),
            contentAlignment = Alignment.Center,
        ) {
            StatusRing(task.status)
        }
        Column(Modifier.weight(1f)) {
            Text(task.title, style = JarvisTheme.type.bodyStrong, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = statusColor)) { append(task.status.label()) }
                    if (task.note != null) {
                        withStyle(SpanStyle(color = c.textSecondary)) { append(" · ${task.note}") }
                    }
                },
                style = JarvisTheme.type.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(task.updatedAt?.let { relativeAge(it, now) } ?: task.age, style = JarvisTheme.type.caption, color = c.textTertiary)
    }
}

@Composable
private fun AddTaskBar(draft: String, onDraftChange: (String) -> Unit, onAdd: () -> Unit) {
    val c = JarvisTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(JarvisShapes.field)
            .background(metal(c.panelTop, c.panelBottom))
            .border(1.dp, c.outlineStrong, JarvisShapes.field)
            .padding(start = 18.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).heightIn(min = 44.dp), contentAlignment = Alignment.CenterStart) {
            if (draft.isEmpty()) Text("Add a task...", style = JarvisTheme.type.body, color = c.textTertiary)
            BasicTextField(
                value = draft,
                onValueChange = onDraftChange,
                singleLine = true,
                textStyle = JarvisTheme.type.body.copy(color = c.textPrimary),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onAdd() }),
                modifier = Modifier.fillMaxWidth().testTag("taskField"),
            )
        }
        JarvisIconButton(
            if (draft.isBlank()) JarvisIcons.Mic else JarvisIcons.ArrowUp,
            if (draft.isBlank()) "Dictate a task" else "Add task",
            onClick = onAdd,
            style = ButtonStyle.Solid,
            size = 40.dp,
            iconSize = 20.dp,
            modifier = Modifier.testTag("addTaskButton"),
        )
    }
}
