package dev.riley.jarvis.alerts

import dev.riley.jarvis.data.ScheduleKind
import dev.riley.jarvis.data.ScheduledItem
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * One phone notification for one Schedule item. [key] is the item's id and which of its alerts
 * this is, so the same alert is replaced, not doubled, when the list comes in again.
 */
data class ScheduleAlert(
    val key: String,
    val itemId: String,
    /** Riley's local time, as the Schedule shows it. */
    val at: LocalDateTime,
    val title: String,
    val text: String,
)

/**
 * When each kind alerts: Riley's pick on Dec 4, "heads-up early".
 * - Reminder: at its time, or at [ALL_DAY_AT] on its day when it has none.
 * - Session: [SESSION_LEAD_MINUTES] before it starts, or at [ALL_DAY_AT] when it has no time.
 * - Due date: at [NIGHT_BEFORE_AT] the night before, and again at [ALL_DAY_AT] on the day.
 * - Automatic run (the desktop's timers): never.
 */
object AlertRules {
    val ALL_DAY_AT: LocalTime = LocalTime.of(9, 0)
    val NIGHT_BEFORE_AT: LocalTime = LocalTime.of(20, 0)
    const val SESSION_LEAD_MINUTES = 10L

    /** Android keeps a limited number of alarms per app; nobody needs more than this many ahead. */
    const val MAX_ALERTS = 100
}

/** Every alert [item] gets, past or not. */
fun alertsFor(item: ScheduledItem): List<ScheduleAlert> {
    fun alert(slot: String, at: LocalDateTime, text: String) =
        ScheduleAlert("${item.id}|$slot", item.id, at, item.title, text)
    val morning = item.date.atTime(AlertRules.ALL_DAY_AT)
    return when (item.kind) {
        ScheduleKind.AutomaticRun -> emptyList()
        ScheduleKind.Reminder -> listOf(
            item.startsAt?.let { alert("at", it, "Reminder") } ?: alert("at", morning, "Reminder for today"),
        )
        ScheduleKind.Session -> listOf(
            item.startsAt?.let {
                alert("at", it.minusMinutes(AlertRules.SESSION_LEAD_MINUTES), "Starts in ${AlertRules.SESSION_LEAD_MINUTES} minutes")
            } ?: alert("at", morning, "Session today"),
        )
        ScheduleKind.DueDate -> listOf(
            alert("eve", item.date.minusDays(1).atTime(AlertRules.NIGHT_BEFORE_AT), "Due tomorrow"),
            alert("day", morning, "Due today"),
        )
        ScheduleKind.Health -> emptyList()
    }
}

/**
 * The alerts still to come after [now], soonest first. An alert whose moment has passed is
 * dropped, even when its item is still ahead (a session added five minutes before it starts).
 */
fun planAlerts(items: List<ScheduledItem>, now: LocalDateTime): List<ScheduleAlert> =
    items.flatMap(::alertsFor)
        .filter { it.at.isAfter(now) }
        .sortedWith(compareBy({ it.at }, { it.key }))
        .take(AlertRules.MAX_ALERTS)

/** How the set alerts are kept between runs, so they can be set again after a restart. */
object AlertStore {
    fun encode(alerts: List<ScheduleAlert>): String = JSONArray().apply {
        alerts.forEach { a ->
            put(
                JSONObject()
                    .put("key", a.key)
                    .put("item", a.itemId)
                    .put("at", a.at.toString())
                    .put("title", a.title)
                    .put("text", a.text),
            )
        }
    }.toString()

    /** Anything unreadable is left out rather than failing the rest. */
    fun decode(json: String?): List<ScheduleAlert> {
        if (json.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            runCatching {
                val o = array.getJSONObject(i)
                ScheduleAlert(
                    o.getString("key"),
                    o.getString("item"),
                    LocalDateTime.parse(o.getString("at")),
                    o.getString("title"),
                    o.getString("text"),
                )
            }.getOrNull()
        }
    }
}
