package dev.riley.jarvis.ui.schedule

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.riley.jarvis.data.ScheduleKind
import dev.riley.jarvis.ui.components.JarvisIconButton
import dev.riley.jarvis.ui.components.SheetHeader
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisShapes
import dev.riley.jarvis.ui.theme.JarvisTheme
import dev.riley.jarvis.ui.theme.metal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

/** What the add form starts with: a reminder, today, at the next whole hour (or tomorrow at 9 late at night). */
fun defaultStart(now: LocalDateTime): Pair<LocalDate, LocalTime> {
    val next = now.toLocalDate().atTime(now.hour, 0).plusHours(1)
    return if (next.toLocalDate() != now.toLocalDate() || next.hour >= 23) {
        now.toLocalDate().plusDays(1) to LocalTime.of(9, 0)
    } else {
        next.toLocalDate() to next.toLocalTime()
    }
}

/**
 * The Add to Schedule form (Riley's pick, Dec 3: a plus button and a form now, adding by chat
 * later): a title, the kind, the day and, except for a due date, a time or all day.
 * [onAdd] returns false when the view model turned the item down, and the form stays open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddScheduleContent(
    onAdd: (title: String, kind: ScheduleKind, date: LocalDate, time: LocalTime?) -> Boolean,
    onClose: () -> Unit,
    now: () -> LocalDateTime = LocalDateTime::now,
) {
    val c = JarvisTheme.colors
    val use24 = DateFormat.is24HourFormat(LocalContext.current)
    val start = remember { defaultStart(now()) }
    var title by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(ScheduleKind.Reminder) }
    var date by rememberSaveable { mutableStateOf(start.first) }
    var time by rememberSaveable { mutableStateOf(start.second) }
    var allDay by rememberSaveable { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }

    val today = now().toLocalDate()
    val sentTime = if (kind == ScheduleKind.DueDate || allDay) null else time
    val problem = addProblem(title, kind, date, sentTime, now())
    // Only complain about the title once there's something else wrong to see; an empty
    // form just has a dim Add button.
    val shownProblem = problem?.takeIf { title.isNotBlank() }
    val submit = {
        if (problem == null && onAdd(title, kind, date, sentTime)) onClose()
    }

    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).testTag("addScheduleForm")) {
        SheetHeader(
            "Add to Schedule",
            leading = { JarvisIconButton(JarvisIcons.Close, "Close", onClick = onClose) },
        )
        Column(Modifier.padding(horizontal = 16.dp)) {
            TitleField(title, onChange = { title = it }, onDone = submit)

            Label("Kind")
            ChipRow {
                ADDABLE_KINDS.forEach { k ->
                    Chip(k.label, selected = kind == k, icon = k.formIcon, tag = "kind:${k.name}") { kind = k }
                }
            }

            Label("Day")
            ChipRow {
                Chip("Today", selected = date == today, tag = "dayToday") { date = today }
                Chip("Tomorrow", selected = date == today.plusDays(1), tag = "dayTomorrow") { date = today.plusDays(1) }
                val other = date != today && date != today.plusDays(1)
                Chip(
                    if (other) headerDate(date) else "Pick a day",
                    selected = other,
                    icon = JarvisIcons.Calendar,
                    tag = "dayPick",
                ) { pickDate = true }
            }

            if (kind == ScheduleKind.DueDate) {
                Text(
                    "A due date is the whole day.",
                    style = JarvisTheme.type.caption,
                    color = c.textSecondary,
                    modifier = Modifier.padding(top = 14.dp),
                )
            } else {
                Label("Time")
                ChipRow {
                    Chip(clockTime(time, use24), selected = !allDay, icon = JarvisIcons.Clock, tag = "timePick") {
                        allDay = false
                        pickTime = true
                    }
                    Chip("All day", selected = allDay, tag = "timeAllDay") { allDay = true }
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    shownProblem ?: "",
                    style = JarvisTheme.type.caption,
                    color = c.danger,
                    modifier = Modifier.weight(1f).testTag("addScheduleProblem"),
                )
                AddButton(enabled = problem == null, onClick = submit)
            }
        }
    }

    if (pickDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = !utcDate(utcTimeMillis).isBefore(today)
                override fun isSelectableYear(year: Int): Boolean = year >= today.year
            },
        )
        val dialogColors = DatePickerDefaults.colors(containerColor = c.sheet)
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { date = utcDate(it) }
                    pickDate = false
                }) { Text("OK", color = c.textPrimary) }
            },
            dismissButton = {
                TextButton(onClick = { pickDate = false }) { Text("Cancel", color = c.textSecondary) }
            },
            colors = dialogColors,
        ) {
            DatePicker(state, colors = dialogColors)
        }
    }

    if (pickTime) {
        val state = rememberTimePickerState(initialHour = time.hour, initialMinute = time.minute, is24Hour = use24)
        Dialog(onDismissRequest = { pickTime = false }) {
            Column(
                Modifier
                    .clip(JarvisShapes.card)
                    .background(c.sheet)
                    .border(1.dp, c.outline, JarvisShapes.card)
                    .padding(20.dp)
                    .testTag("timeDialog"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TimePicker(state)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { pickTime = false }) { Text("Cancel", color = c.textSecondary) }
                    TextButton(onClick = {
                        time = LocalTime.of(state.hour, state.minute)
                        allDay = false
                        pickTime = false
                    }) { Text("OK", color = c.textPrimary) }
                }
            }
        }
    }
}

private fun utcDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

private val ScheduleKind.formIcon: ImageVector
    get() = when (this) {
        ScheduleKind.DueDate -> JarvisIcons.Flag
        ScheduleKind.Session -> JarvisIcons.Bell
        else -> JarvisIcons.Clock
    }

@Composable
private fun TitleField(value: String, onChange: (String) -> Unit, onDone: () -> Unit) {
    val c = JarvisTheme.colors
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .clip(JarvisShapes.field)
            .background(metal(c.panelTop, c.panelBottom))
            .border(1.dp, c.outlineStrong, JarvisShapes.field)
            .padding(horizontal = 16.dp)
            .heightIn(min = 48.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) Text("What is it?", style = JarvisTheme.type.body, color = c.textTertiary)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = JarvisTheme.type.body.copy(color = c.textPrimary),
            cursorBrush = SolidColor(c.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier.fillMaxWidth().testTag("scheduleTitleField"),
        )
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        style = JarvisTheme.type.caption,
        color = JarvisTheme.colors.textTertiary,
        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { content() }
}

@Composable
private fun Chip(label: String, selected: Boolean, tag: String, icon: ImageVector? = null, onClick: () -> Unit) {
    val c = JarvisTheme.colors
    val shape = JarvisShapes.chip
    Row(
        Modifier
            .pressable(onClick = onClick, role = Role.RadioButton)
            .semantics { this.selected = selected }
            .clip(shape)
            .then(if (selected) Modifier.background(metal(c.steelTop, c.steelBottom)) else Modifier)
            .border(1.dp, if (selected) c.accentEdge else c.outline, shape)
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = if (selected) c.textPrimary else c.textSecondary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, style = JarvisTheme.type.rowSubtitle, color = if (selected) c.textPrimary else c.textSecondary, maxLines = 1)
    }
}

@Composable
private fun AddButton(enabled: Boolean, onClick: () -> Unit) {
    val c = JarvisTheme.colors
    val shape = JarvisShapes.button
    Row(
        Modifier
            .pressable(onClick = onClick, enabled = enabled)
            .clip(shape)
            .background(metal(c.chromeTop, c.chromeBottom), alpha = if (enabled) 1f else 0.4f)
            .padding(horizontal = 18.dp, vertical = 11.dp)
            .testTag("addScheduleSubmit"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(JarvisIcons.Plus, contentDescription = null, tint = c.onChrome.copy(alpha = if (enabled) 1f else 0.5f), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Add", style = JarvisTheme.type.bodyStrong, color = c.onChrome.copy(alpha = if (enabled) 1f else 0.5f))
    }
}
