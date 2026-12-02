package dev.riley.jarvis.ui.tasks

import androidx.compose.foundation.border
import dev.riley.jarvis.ui.theme.metal
import androidx.compose.animation.animateColorAsState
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
) {
    val c = JarvisTheme.colors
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
            items(tasks, key = { it.id }) { task -> TaskRow(task, Modifier.animateItem()) }
        }
        AddTaskBar(draft, onDraftChange, onAdd)
    }
}

@Composable
private fun TaskRow(task: JarvisTask, modifier: Modifier = Modifier) {
    val c = JarvisTheme.colors
    val statusColor = when (task.status) {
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
        StatusRing(task.status, Modifier.padding(top = 3.dp))
        Spacer(Modifier.width(14.dp))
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
        Text(task.age, style = JarvisTheme.type.caption, color = c.textTertiary)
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
