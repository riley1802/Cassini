package dev.riley.jarvis.ui.schedule

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import dev.riley.jarvis.ui.components.SwipeToDelete
import dev.riley.jarvis.ui.components.UndoBar
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.data.ScheduleKind
import dev.riley.jarvis.data.ScheduledItem
import dev.riley.jarvis.ui.components.ButtonStyle
import dev.riley.jarvis.ui.components.JarvisIconButton
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisShapes
import dev.riley.jarvis.ui.theme.JarvisTheme
import dev.riley.jarvis.ui.theme.icons.HealthIcons
import dev.riley.jarvis.ui.theme.metal
import java.time.Duration

/**
 * The Schedule tab (layout A, Riley's pick on Dec 1): a Next up card with a countdown,
 * then everything else grouped by day with the time on the left. The plus button opens the add form.
 */
@Composable
fun ScheduleScreen(
    ui: ScheduleUi,
    modifier: Modifier = Modifier,
    onAdd: () -> Unit = {},
    notice: String? = null,
    onDismissNotice: () -> Unit = {},
    onDelete: (ScheduledItem) -> Unit = {},
    held: ScheduledItem? = null,
    onUndo: () -> Unit = {},
) {
    val c = JarvisTheme.colors
    val use24 = DateFormat.is24HourFormat(LocalContext.current)
    val today = ui.now.toLocalDate()
    Column(modifier.fillMaxSize().testTag("scheduleScreen")) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
        ) {
            item(key = "header") {
                Row(Modifier.padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Schedule",
                            style = JarvisTheme.type.screenTitle,
                            color = c.textPrimary,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            "${headerDate(today)} · now ${clockTime(ui.now.toLocalTime(), use24)}",
                            style = JarvisTheme.type.caption,
                            color = c.textSecondary,
                        )
                    }
                    JarvisIconButton(
                        JarvisIcons.Plus,
                        "Add to Schedule",
                        onClick = onAdd,
                        style = ButtonStyle.Edged,
                        size = 40.dp,
                        iconSize = 20.dp,
                        modifier = Modifier.testTag("addScheduleButton"),
                    )
                }
            }
            if (notice != null) {
                item(key = "notice") {
                    Text(
                        notice,
                        style = JarvisTheme.type.caption,
                        color = c.textSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .pressable(onClick = onDismissNotice, onClickLabel = "Dismiss")
                            .testTag("scheduleNotice"),
                    )
                }
            }
            ui.nextUp?.let { next ->
                item(key = "next") {
                    SwipeToDelete(next.deletable, onDelete = { onDelete(next) }, modifier = Modifier.animateItem()) {
                        NextUpCard(next, ui, use24)
                    }
                }
            }
            if (ui.nextUp == null && ui.days.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "Nothing scheduled.",
                        style = JarvisTheme.type.body,
                        color = c.textSecondary,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
            ui.days.forEach { day ->
                item(key = "day:${day.date}") {
                    Text(
                        dayLabel(day.date, today),
                        style = JarvisTheme.type.caption,
                        color = c.textTertiary,
                        modifier = Modifier
                            .padding(top = 20.dp, bottom = 6.dp)
                            .semantics { heading() }
                            .testTag("day:${day.date}"),
                    )
                }
                items(day.items, key = { it.id }) { item ->
                    SwipeToDelete(item.deletable, onDelete = { onDelete(item) }, modifier = Modifier.animateItem()) {
                        ScheduleRow(item, use24)
                    }
                }
            }
        }
        AnimatedVisibility(held != null, enter = fadeIn(), exit = fadeOut()) {
            UndoBar(held?.title.orEmpty(), onUndo)
        }
    }
}

@Composable
private fun NextUpCard(item: ScheduledItem, ui: ScheduleUi, use24: Boolean) {
    val c = JarvisTheme.colors
    val start = item.startsAt ?: return
    val shape = JarvisShapes.nextUpCard
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(shape)
            .background(metal(c.panelTop, c.panelBottom))
            .border(1.dp, c.outline, shape)
            .testTag("nextUp"),
    ) {
        // The accent edge on the left, in the titanium gradient run top to bottom.
        Box(Modifier.width(4.dp).fillMaxHeight().background(c.accentSpec.verticalBrush))
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 16.dp, top = 14.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("NEXT UP", style = JarvisTheme.type.caption, color = c.link, modifier = Modifier.weight(1f))
                Text(
                    formatCountdown(Duration.between(ui.now, start)),
                    style = JarvisTheme.type.caption,
                    color = c.textSecondary,
                    modifier = Modifier.testTag("countdown"),
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(item.title, style = JarvisTheme.type.cardTitle, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(item.kind.icon, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "${clockTime(item.time!!, use24)} · ${item.detailLine().replaceFirstChar { it.lowercase() }}",
                    style = JarvisTheme.type.caption,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ScheduleRow(item: ScheduledItem, use24: Boolean, modifier: Modifier = Modifier) {
    val c = JarvisTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .testTag("schedule:${item.title}"),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            item.time?.let { clockTime(it, use24) } ?: "All day",
            style = JarvisTheme.type.rowSubtitle,
            color = if (item.isAllDay) c.textSecondary else c.textPrimary,
            maxLines = 1,
            modifier = Modifier.width(TimeColumn).padding(top = 1.dp),
        )
        Icon(
            item.kind.icon,
            contentDescription = item.kind.label,
            tint = if (item.kind == ScheduleKind.Health) c.health else c.link,
            modifier = Modifier.padding(top = 1.dp, end = 12.dp).size(20.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(item.title, style = JarvisTheme.type.bodyStrong, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(item.detailLine(), style = JarvisTheme.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.outline))
        }
    }
}

/** Wide enough for "10:00 PM" and "All day" at the body size. */
private val TimeColumn = 78.dp

/** "Due date · yours", "Automatic run · on Minty". */
private fun ScheduledItem.detailLine(): String = listOfNotNull(kind.label, detail).joinToString(" · ")

private val ScheduleKind.icon: ImageVector
    get() = when (this) {
        ScheduleKind.AutomaticRun -> JarvisIcons.Refresh
        ScheduleKind.Session -> JarvisIcons.Bell
        ScheduleKind.DueDate -> JarvisIcons.Flag
        ScheduleKind.Reminder -> JarvisIcons.Clock
        ScheduleKind.Health -> HealthIcons.HeartPulse
    }
