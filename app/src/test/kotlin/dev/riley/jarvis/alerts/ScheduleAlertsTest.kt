package dev.riley.jarvis.alerts

import dev.riley.jarvis.data.ScheduleKind
import dev.riley.jarvis.data.ScheduledItem
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class ScheduleAlertsTest {
    private val day = LocalDate.of(2026, 12, 8)
    private fun item(id: String, kind: ScheduleKind, time: LocalTime? = null, date: LocalDate = day) =
        ScheduledItem(id, "Item $id", kind, date, time)

    private fun at(d: LocalDate, h: Int, m: Int = 0) = d.atTime(h, m)

    @Test fun `a reminder alerts at its time, or at 9 on its day without one`() {
        val timed = alertsFor(item("r", ScheduleKind.Reminder, LocalTime.of(15, 30))).single()
        assertEquals(at(day, 15, 30), timed.at)
        assertEquals("Reminder", timed.text)
        assertEquals("Item r", timed.title)
        assertEquals("r|at", timed.key)
        assertEquals(at(day, 9), alertsFor(item("r", ScheduleKind.Reminder)).single().at)
    }

    @Test fun `a session alerts ten minutes early`() {
        val a = alertsFor(item("s", ScheduleKind.Session, LocalTime.of(22, 0))).single()
        assertEquals(at(day, 21, 50), a.at)
        assertEquals("Starts in 10 minutes", a.text)
        assertEquals(at(day, 9), alertsFor(item("s", ScheduleKind.Session)).single().at)
    }

    @Test fun `a due date alerts the night before at 8 and the day at 9`() {
        val (eve, morning) = alertsFor(item("d", ScheduleKind.DueDate))
        assertEquals(at(day.minusDays(1), 20), eve.at)
        assertEquals("Due tomorrow", eve.text)
        assertEquals(at(day, 9), morning.at)
        assertEquals("Due today", morning.text)
        assertEquals(listOf("d|eve", "d|day"), listOf(eve.key, morning.key))
    }

    @Test fun `the desktop's timer runs stay silent`() {
        assertEquals(emptyList<ScheduleAlert>(), alertsFor(item("x", ScheduleKind.AutomaticRun, LocalTime.of(5, 0))))
    }

    @Test fun `only alerts still ahead are kept, soonest first`() {
        val now = at(day, 10)
        val items = listOf(
            item("late", ScheduleKind.Reminder, LocalTime.of(18, 0)),
            item("due", ScheduleKind.DueDate), // both its alerts have passed
            item("soon", ScheduleKind.Session, LocalTime.of(10, 5)), // its alert was at 9:55
            item("tomorrow", ScheduleKind.DueDate, date = day.plusDays(1)),
        )
        assertEquals(listOf("late|at", "tomorrow|eve", "tomorrow|day"), planAlerts(items, now).map { it.key })
    }

    @Test fun `no more than the cap are set`() {
        val items = (1..150).map { item("$it", ScheduleKind.Reminder, LocalTime.of(12, 0), day.plusDays(it.toLong())) }
        val plan = planAlerts(items, at(day, 0))
        assertEquals(AlertRules.MAX_ALERTS, plan.size)
        assertEquals("1|at", plan.first().key)
    }

    @Test fun `kept alerts read back the same, and a bad store reads as none`() {
        val alerts = planAlerts(listOf(item("d", ScheduleKind.DueDate), item("r", ScheduleKind.Reminder, LocalTime.of(7, 15))), LocalDateTime.MIN)
        assertEquals(alerts, AlertStore.decode(AlertStore.encode(alerts)))
        assertEquals(emptyList<ScheduleAlert>(), AlertStore.decode(null))
        assertEquals(emptyList<ScheduleAlert>(), AlertStore.decode("not json"))
    }
}
