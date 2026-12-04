package dev.riley.jarvis.ui.schedule

import dev.riley.jarvis.MainDispatcherRule
import dev.riley.jarvis.data.FakeScheduleRepository
import dev.riley.jarvis.data.ScheduleKind
import dev.riley.jarvis.data.ScheduledItem
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale

class ScheduleTest {
    @get:Rule val main = MainDispatcherRule()

    private val today = LocalDate.of(2026, 12, 1)
    private val now = today.atTime(14, 25)

    private fun timed(id: Long, date: LocalDate, h: Int, m: Int = 0) =
        ScheduledItem("$id", "timed $id", ScheduleKind.AutomaticRun, date, LocalTime.of(h, m))
    private fun allDay(id: Long, date: LocalDate) = ScheduledItem("$id", "due $id", ScheduleKind.DueDate, date)

    @Test fun `next up is the earliest timed item still ahead`() {
        val ui = buildSchedule(listOf(timed(1, today, 22), timed(2, today, 17), timed(3, today, 9)), now)
        assertEquals("2", ui.nextUp?.id)
    }

    @Test fun `next up is not repeated in the list`() {
        val ui = buildSchedule(listOf(timed(1, today, 17), timed(2, today, 22)), now)
        assertEquals(listOf("2"), ui.days.flatMap { it.items }.map { it.id })
    }

    @Test fun `past timed items and past days drop out, today's all-day items stay`() {
        val items = listOf(timed(1, today, 9), allDay(2, today.minusDays(1)), allDay(3, today), timed(4, today, 18))
        val ui = buildSchedule(items, now)
        assertEquals("4", ui.nextUp?.id)
        assertEquals(listOf("3"), ui.days.flatMap { it.items }.map { it.id })
    }

    @Test fun `days are in order, all-day items first, then by time`() {
        val tomorrow = today.plusDays(1)
        val items = listOf(timed(1, today, 15), timed(2, tomorrow, 10), allDay(3, tomorrow), timed(4, tomorrow, 8), allDay(5, today.plusDays(3)))
        val ui = buildSchedule(items, now)
        assertEquals("1", ui.nextUp?.id)
        assertEquals(listOf(tomorrow, today.plusDays(3)), ui.days.map { it.date })
        assertEquals(listOf("3", "4", "2"), ui.days.first().items.map { it.id })
    }

    @Test fun `only all-day items means no next up card`() {
        val ui = buildSchedule(listOf(allDay(1, today.plusDays(1))), now)
        assertNull(ui.nextUp)
        assertEquals(1, ui.days.size)
    }

    @Test fun `countdown reads in days, hours and minutes`() {
        assertEquals("now", formatCountdown(Duration.ofSeconds(59)))
        assertEquals("in 12 m", formatCountdown(Duration.ofMinutes(12)))
        assertEquals("in 2 h 35 m", formatCountdown(Duration.ofMinutes(155)))
        assertEquals("in 3 h", formatCountdown(Duration.ofHours(3)))
        assertEquals("in 1 d 3 h", formatCountdown(Duration.ofHours(27).plusMinutes(20)))
        assertEquals("in 2 d", formatCountdown(Duration.ofDays(2)))
    }

    @Test fun `labels match the mockup`() {
        assertEquals("TODAY", dayLabel(today, today, Locale.US))
        assertEquals("WED, DEC 2", dayLabel(today.plusDays(1), today, Locale.US))
        assertEquals("Tue, Dec 1", headerDate(today, Locale.US))
        assertEquals("5:00 PM", clockTime(LocalTime.of(17, 0), use24Hour = false, Locale.US))
        assertEquals("17:00", clockTime(LocalTime.of(17, 0), use24Hour = true, Locale.US))
    }

    @Test fun `view model shows the sample schedule for the given time`() {
        val vm = ScheduleViewModel(FakeScheduleRepository(today), flowOf(now), now)
        val ui = vm.ui.value
        assertEquals("Switch Flint to the faster server", ui.nextUp?.title)
        assertTrue(ui.days.isNotEmpty())
        assertTrue(ui.days.all { it.items.isNotEmpty() })
    }

    @Test fun `items past the seven-day window wait until they are inside it`() {
        val items = listOf(allDay(1, today.plusDays(6)), allDay(2, today.plusDays(7)), timed(3, today.plusDays(9), 9))
        val ui = buildSchedule(items, now)
        assertEquals(listOf("1"), ui.days.flatMap { it.items }.map { it.id })
        assertNull(ui.nextUp)
    }

    @Test fun `the add form names what is wrong`() {
        assertEquals("Give it a title.", addProblem("  ", ScheduleKind.Reminder, today, null, now))
        assertEquals("That day has already passed.", addProblem("x", ScheduleKind.DueDate, today.minusDays(1), null, now))
        assertEquals("That time has already passed.", addProblem("x", ScheduleKind.Reminder, today, LocalTime.of(9, 0), now))
        assertEquals("That time has already passed.", addProblem("x", ScheduleKind.Session, today, LocalTime.of(14, 25), now))
        assertEquals("Automatic runs come from the desktop.", addProblem("x", ScheduleKind.AutomaticRun, today, null, now))
        // A due date today is fine at any hour, and so is an all-day reminder today.
        assertNull(addProblem("Paper", ScheduleKind.DueDate, today, LocalTime.of(9, 0), now))
        assertNull(addProblem("Call", ScheduleKind.Reminder, today, null, now))
        assertNull(addProblem("Call", ScheduleKind.Reminder, today, LocalTime.of(15, 0), now))
    }

    @Test fun `the form starts at the next whole hour, or tomorrow at 9 late at night`() {
        assertEquals(today to LocalTime.of(15, 0), defaultStart(now))
        assertEquals(today to LocalTime.of(10, 0), defaultStart(today.atTime(9, 0)))
        assertEquals(today.plusDays(1) to LocalTime.of(9, 0), defaultStart(today.atTime(22, 10)))
        assertEquals(today.plusDays(1) to LocalTime.of(9, 0), defaultStart(today.atTime(23, 40)))
    }

    @Test fun `a later item says when it will show up`() {
        assertNull(laterNotice(today.plusDays(6), today, Locale.US))
        assertEquals(
            "Added for Fri, Dec 18. Schedule shows the next 7 days, so it appears here from Dec 12.",
            laterNotice(LocalDate.of(2026, 12, 18), today, Locale.US),
        )
    }

    @Test fun `view model adds through the repository and turns down a past time`() {
        val repo = FakeScheduleRepository(today)
        val vm = ScheduleViewModel(repo, flowOf(now), now, clock = { now })
        assertEquals(false, vm.add("Too late", ScheduleKind.Reminder, today, LocalTime.of(8, 0)))
        assertEquals(6, repo.items.value.size)

        assertTrue(vm.add(" Call the shop ", ScheduleKind.Reminder, today.plusDays(2), LocalTime.of(15, 0)))
        val added = repo.items.value.last()
        assertEquals("Call the shop", added.title)
        assertEquals(LocalTime.of(15, 0), added.time)

        // A due date drops any time the form had.
        assertTrue(vm.add("Essay", ScheduleKind.DueDate, today.plusDays(1), LocalTime.of(15, 0)))
        assertNull(repo.items.value.last().time)
    }

    @Test fun `a swipe hides the item, Undo brings it back, and it is deleted once Undo passes`() {
        val repo = FakeScheduleRepository(today)
        val vm = ScheduleViewModel(repo, flowOf(now), now, clock = { now }, undoMs = 5_000)
        val collect = kotlinx.coroutines.CoroutineScope(main.dispatcher).launch { vm.ui.collect {} }
        val brief = repo.items.value.first { it.id == "5" }

        vm.delete(brief)
        assertEquals(brief, vm.held.value)
        assertTrue(vm.ui.value.days.flatMap { it.items }.none { it.id == "5" })
        assertTrue(repo.items.value.any { it.id == "5" })

        vm.undo()
        assertNull(vm.held.value)
        assertTrue(vm.ui.value.days.flatMap { it.items }.any { it.id == "5" })

        vm.delete(brief)
        main.dispatcher.scheduler.advanceTimeBy(5_001)
        assertNull(vm.held.value)
        assertTrue(repo.items.value.none { it.id == "5" })

        // The desktop's timer runs can't be swiped away.
        vm.delete(repo.items.value.first { it.kind == ScheduleKind.AutomaticRun })
        assertNull(vm.held.value)
        collect.cancel()
    }
}
