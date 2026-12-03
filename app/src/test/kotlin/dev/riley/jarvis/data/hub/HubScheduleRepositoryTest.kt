package dev.riley.jarvis.data.hub

import dev.riley.jarvis.data.ScheduleKind
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class HubScheduleRepositoryTest {
    private val frames = MutableSharedFlow<HubIn>(extraBufferCapacity = 64)
    private val sent = mutableListOf<HubOut>()

    private fun item(id: String, kind: String, title: String, time: String? = "09:00", date: String = "2026-12-04") =
        HubScheduleItem(id, kind, title, null, date, time)

    @Test
    fun signingInAsksAndShowsRunsAndAddedItems() = runTest(UnconfinedTestDispatcher()) {
        val repo = HubScheduleRepository(frames, { sent += it; true }, backgroundScope, refreshMs = null)
        frames.emit(HubIn.AuthOk("pin", false, "t"))
        assertEquals(listOf<HubOut>(HubOut.ScheduleList()), sent)

        frames.emit(HubIn.Schedule(listOf(
            item("run:backup:2026-12-04T05:00", "automatic", "Backup", "05:00"),
            item("u1", "due", "Paper", null),
        ), "ok"))
        val (run, due) = repo.items.value
        assertEquals(ScheduleKind.AutomaticRun, run.kind)
        assertEquals(LocalTime.of(5, 0), run.time)
        assertEquals("on the desktop", run.detail)
        assertEquals(ScheduleKind.DueDate, due.kind)
        assertNull(due.time)
        assertEquals(LocalDate.of(2026, 12, 4), due.date)
    }

    @Test
    fun eventsAddAndRemove() = runTest(UnconfinedTestDispatcher()) {
        val repo = HubScheduleRepository(frames, { sent += it; true }, backgroundScope, refreshMs = null)
        frames.emit(HubIn.ScheduleChanged(item("u1", "session", "Study")))
        frames.emit(HubIn.ScheduleChanged(item("u1", "session", "Study, moved", "10:00")))
        assertEquals(listOf("Study, moved"), repo.items.value.map { it.title })
        frames.emit(HubIn.ScheduleDeleted("u1"))
        assertEquals(emptyList<Any>(), repo.items.value)
    }

    @Test
    fun anUnreadableDateIsLeftOut() {
        assertNull(HubScheduleRepository.toItem(item("x", "reminder", "Bad", date = "12/04/2026")))
        assertNull(HubScheduleRepository.toItem(item("x", "reminder", "Bad", time = "7pm")))
    }

    @Test
    fun itAsksAgainNowAndThen() = runTest(StandardTestDispatcher()) {
        HubScheduleRepository(frames, { sent += it; true }, backgroundScope, refreshMs = 1_000)
        runCurrent()
        advanceTimeBy(2_500)
        assertEquals(2, sent.size)
    }
}
