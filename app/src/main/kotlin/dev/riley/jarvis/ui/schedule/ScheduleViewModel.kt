package dev.riley.jarvis.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.riley.jarvis.data.ScheduleKind
import dev.riley.jarvis.data.ScheduleRepository
import dev.riley.jarvis.data.ScheduledItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One day's group in the list below the Next up card. */
data class ScheduleDay(val date: LocalDate, val items: List<ScheduledItem>)

/** Everything the Schedule screen draws, worked out for one moment [now]. */
data class ScheduleUi(
    val now: LocalDateTime,
    /** The next timed item still ahead, shown in the card with a countdown. */
    val nextUp: ScheduledItem?,
    /** What's left, grouped by day. The Next up item isn't repeated here. */
    val days: List<ScheduleDay>,
)

/** How many days the Schedule shows, today included (the hub sends the same window). */
const val SCHEDULE_DAYS = 7

/**
 * Picks what is still ahead of [now] within the [SCHEDULE_DAYS] window: timed items that haven't
 * started, and all-day items from today on. The earliest timed item becomes Next up; the rest are
 * grouped by day, all-day items first within a day, then by time.
 */
fun buildSchedule(items: List<ScheduledItem>, now: LocalDateTime): ScheduleUi {
    val today = now.toLocalDate()
    val lastDay = today.plusDays(SCHEDULE_DAYS - 1L)
    val ahead = items.filter { item ->
        val start = item.startsAt
        val upcoming = if (start == null) !item.date.isBefore(today) else start.isAfter(now)
        upcoming && !item.date.isAfter(lastDay)
    }
    val nextUp = ahead.filter { !it.isAllDay }.minByOrNull { it.startsAt!! }
    val days = ahead
        .filter { it != nextUp }
        .sortedWith(compareBy<ScheduledItem>({ it.date }, { !it.isAllDay }, { it.time }, { it.id }))
        .groupBy { it.date }
        .map { (date, list) -> ScheduleDay(date, list) }
    return ScheduleUi(now, nextUp, days)
}

/** "in 2 h 35 m", "in 12 m", "in 1 d 3 h", or "now" under a minute. Rounds down to the minute. */
fun formatCountdown(until: Duration): String {
    val minutes = until.toMinutes()
    if (minutes < 1) return "now"
    val d = minutes / (24 * 60)
    val h = (minutes / 60) % 24
    val m = minutes % 60
    return when {
        d > 0 -> if (h > 0) "in $d d $h h" else "in $d d"
        h > 0 -> if (m > 0) "in $h h $m m" else "in $h h"
        else -> "in $m m"
    }
}

/** "TODAY", or "WED, DEC 2" for any other day, matching the mockup Riley picked. */
fun dayLabel(date: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String =
    if (date == today) "TODAY"
    else date.format(DateTimeFormatter.ofPattern("EEE, MMM d", locale)).uppercase(locale)

/** "Tue, Dec 1" for the line under the screen title. */
fun headerDate(date: LocalDate, locale: Locale = Locale.getDefault()): String =
    date.format(DateTimeFormatter.ofPattern("EEE, MMM d", locale))

/** "5:00 PM" or "17:00", following the phone's 12/24-hour setting. */
fun clockTime(time: LocalTime, use24Hour: Boolean, locale: Locale = Locale.getDefault()): String =
    time.format(DateTimeFormatter.ofPattern(if (use24Hour) "HH:mm" else "h:mm a", locale))

/** The current time, sent again at the start of each new minute so countdowns stay right. */
fun minuteTicker(clock: () -> LocalDateTime = LocalDateTime::now): Flow<LocalDateTime> = flow {
    while (true) {
        val now = clock()
        emit(now)
        delay(60_000L - (now.second * 1_000L + now.nano / 1_000_000))
    }
}

/** Kinds Riley can add himself, in the order the form offers them. Automatic runs come from the desktop. */
val ADDABLE_KINDS = listOf(ScheduleKind.Reminder, ScheduleKind.DueDate, ScheduleKind.Session)

/**
 * Why the add form can't be sent as it stands, or null when it can. A due date never has a
 * time, so only reminders and sessions can be in the past within today.
 */
fun addProblem(title: String, kind: ScheduleKind, date: LocalDate, time: LocalTime?, now: LocalDateTime): String? = when {
    title.isBlank() -> "Give it a title."
    kind !in ADDABLE_KINDS -> "Automatic runs come from the desktop."
    date.isBefore(now.toLocalDate()) -> "That day has already passed."
    kind != ScheduleKind.DueDate && time != null && !date.atTime(time).isAfter(now) -> "That time has already passed."
    else -> null
}

/** Shown after an add whose day is past the window, so the item doesn't seem to have vanished. */
fun laterNotice(date: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String? {
    val firstShown = date.minusDays(SCHEDULE_DAYS - 1L)
    if (!firstShown.isAfter(today)) return null
    val on = date.format(DateTimeFormatter.ofPattern("EEE, MMM d", locale))
    val from = firstShown.format(DateTimeFormatter.ofPattern("MMM d", locale))
    return "Added for $on. Schedule shows the next $SCHEDULE_DAYS days, so it appears here from $from."
}

class ScheduleViewModel(
    private val repo: ScheduleRepository,
    ticker: Flow<LocalDateTime> = minuteTicker(),
    initialNow: LocalDateTime = LocalDateTime.now(),
    private val clock: () -> LocalDateTime = LocalDateTime::now,
) : ViewModel() {
    val ui: StateFlow<ScheduleUi> = combine(repo.items, ticker) { items, now -> buildSchedule(items, now) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), buildSchedule(repo.items.value, initialNow))

    private val later = MutableStateFlow<String?>(null)

    /** The line above the list: the hub's word on a failed add, else a note about a later item. */
    val notice: StateFlow<String?> = combine(repo.notice, later) { hub, note -> hub ?: note }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), repo.notice.value)

    /** Adds the item and returns true, or returns false (sending nothing) when [addProblem] objects. */
    fun add(title: String, kind: ScheduleKind, date: LocalDate, time: LocalTime?): Boolean {
        val now = clock()
        if (addProblem(title, kind, date, time, now) != null) return false
        repo.add(title, kind, date, if (kind == ScheduleKind.DueDate) null else time)
        later.value = laterNotice(date, now.toLocalDate())
        return true
    }

    fun dismissNotice() {
        later.value = null
    }
}
