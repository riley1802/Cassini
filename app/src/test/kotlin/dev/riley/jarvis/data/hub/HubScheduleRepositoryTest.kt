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
    private val queued = mutableListOf<HubOut.Acked>()

    private fun item(id: String, kind: String, title: String, time: String? = "09:00", date: String = "2026-12-04") =
        HubScheduleItem(id, kind, title, null, date, time)

    @Test
    fun signingInAsksAndShowsRunsAndAddedItems() = runTest(UnconfinedTestDispatcher()) {
        val repo = HubScheduleRepository(frames, { sent += it; true }, { queued += it }, backgroundScope, refreshMs = null)
        frames.emit(HubIn.AuthOk("pin", false, "t"))
        assertEquals(listOf<HubOut>(HubOut.ScheduleList(HubScheduleRepository.FETCH_DAYS)), sent)
        assertEquals(false, repo.synced.value)

        frames.emit(HubIn.Schedule(listOf(
            item("run:backup:2026-12-04T05:00", "automatic", "Backup", "05:00"),
            item("u1", "due", "Paper", null),
        ), "ok"))
        assertEquals(true, repo.synced.value)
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
        val repo = HubScheduleRepository(frames, { sent += it; true }, { queued += it }, backgroundScope, refreshMs = null)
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
        HubScheduleRepository(frames, { sent += it; true }, { queued += it }, backgroundScope, refreshMs = 1_000)
        runCurrent()
        advanceTimeBy(2_500)
        assertEquals(2, sent.size)
    }

    private fun repo(scope: kotlinx.coroutines.CoroutineScope) = HubScheduleRepository(
        frames, { sent += it; true }, { queued += it }, scope, refreshMs = null, newId = { "c1" },
    )

    @Test
    fun anAddShowsAtOnceAndIsQueuedForTheHub() = runTest(UnconfinedTestDispatcher()) {
        val repo = repo(backgroundScope)
        repo.add(" Call the shop ", ScheduleKind.Reminder, LocalDate.of(2026, 12, 4), LocalTime.of(15, 0, 30))
        assertEquals(listOf("local:c1"), repo.items.value.map { it.id })
        assertEquals(
            listOf<HubOut>(HubOut.ScheduleAdd("c1", "reminder", "Call the shop", "2026-12-04", "15:00")),
            queued,
        )

        // A refresh before the ack keeps it on screen.
        frames.emit(HubIn.Schedule(listOf(item("run:x", "automatic", "Backup", "05:00")), "ok"))
        assertEquals(listOf("run:x", "local:c1"), repo.items.value.map { it.id })

        frames.emit(HubIn.ScheduleAck("c1", item("u9", "reminder", "Call the shop", "15:00"), false))
        assertEquals(listOf("run:x", "u9"), repo.items.value.map { it.id })

        // After the ack, a refresh is the hub's list alone.
        frames.emit(HubIn.Schedule(listOf(item("u9", "reminder", "Call the shop", "15:00")), "ok"))
        assertEquals(listOf("u9"), repo.items.value.map { it.id })
    }

    @Test
    fun aDueDateIsSentWithoutATime() = runTest(UnconfinedTestDispatcher()) {
        val repo = repo(backgroundScope)
        repo.add("Essay", ScheduleKind.DueDate, LocalDate.of(2026, 12, 8), LocalTime.of(9, 0))
        assertEquals(listOf<HubOut>(HubOut.ScheduleAdd("c1", "due", "Essay", "2026-12-08", null)), queued)
        assertNull(repo.items.value.single().time)
    }

    @Test
    fun nothingIsSentForABlankTitleOrAnAutomaticRun() = runTest(UnconfinedTestDispatcher()) {
        val repo = repo(backgroundScope)
        repo.add("   ", ScheduleKind.Reminder, LocalDate.of(2026, 12, 4), null)
        repo.add("Backup", ScheduleKind.AutomaticRun, LocalDate.of(2026, 12, 4), null)
        assertEquals(emptyList<Any>(), queued)
        assertEquals(emptyList<Any>(), repo.items.value)
    }

    @Test
    fun aRefusedAddIsTakenOffWithTheHubsWords() = runTest(UnconfinedTestDispatcher()) {
        val repo = repo(backgroundScope)
        repo.add("Call", ScheduleKind.Session, LocalDate.of(2026, 12, 4), LocalTime.of(15, 0))
        frames.emit(HubIn.Error("schedule.add", "c1", "bad_request", "time must be HH:MM, 24-hour"))
        assertEquals(emptyList<Any>(), repo.items.value)
        assertEquals("time must be HH:MM, 24-hour", repo.notice.value)

        // An error about something else leaves the Schedule alone.
        repo.add("Call", ScheduleKind.Session, LocalDate.of(2026, 12, 4), LocalTime.of(15, 0))
        frames.emit(HubIn.Error("task.add", "c1", "bad_request", "nope"))
        assertEquals(1, repo.items.value.size)
        assertNull(repo.notice.value)
    }

    @Test
    fun aDeleteTakesItOffAndTellsTheHub() = runTest(UnconfinedTestDispatcher()) {
        val repo = repo(backgroundScope)
        frames.emit(HubIn.Schedule(listOf(item("run:x", "automatic", "Backup", "05:00"), item("u1", "reminder", "Call")), "ok"))
        sent.clear()
        repo.delete("u1")
        assertEquals(listOf("run:x"), repo.items.value.map { it.id })
        assertEquals(listOf<HubOut>(HubOut.ScheduleDelete("u1")), sent)

        // The desktop's runs stay, and nothing is sent for them.
        repo.delete("run:x")
        assertEquals(listOf("run:x"), repo.items.value.map { it.id })
        assertEquals(1, sent.size)
    }

    @Test
    fun aDeleteThatCantBeSentPutsItBack() = runTest(UnconfinedTestDispatcher()) {
        val repo = HubScheduleRepository(frames, { false }, { queued += it }, backgroundScope, refreshMs = null)
        frames.emit(HubIn.Schedule(listOf(item("u1", "reminder", "A"), item("u2", "reminder", "B")), "ok"))
        repo.delete("u1")
        assertEquals(listOf("u1", "u2"), repo.items.value.map { it.id })
        assertEquals(HubTaskRepository.OFFLINE, repo.notice.value)
        repo.clearNotice()
        assertNull(repo.notice.value)
    }

    @Test
    fun anItemNotYetOnTheHubIsntDeleted() = runTest(UnconfinedTestDispatcher()) {
        val repo = repo(backgroundScope)
        repo.add("Call", ScheduleKind.Reminder, LocalDate.of(2026, 12, 4), LocalTime.of(15, 0))
        repo.delete("local:c1")
        assertEquals(listOf("local:c1"), repo.items.value.map { it.id })
        assertEquals(emptyList<Any>(), sent)
        assertEquals(true, repo.notice.value?.contains("still on its way"))
    }

    @Test
    fun aRefusedDeleteFetchesTheListAgain() = runTest(UnconfinedTestDispatcher()) {
        val repo = repo(backgroundScope)
        frames.emit(HubIn.Schedule(listOf(item("u1", "reminder", "Call")), "ok"))
        repo.delete("u1")
        sent.clear()
        frames.emit(HubIn.Error("schedule.delete", null, "not_found", "No such item."))
        assertEquals("No such item.", repo.notice.value)
        assertEquals(listOf<HubOut>(HubOut.ScheduleList(HubScheduleRepository.FETCH_DAYS)), sent)
        frames.emit(HubIn.Schedule(listOf(item("u1", "reminder", "Call")), "ok"))
        assertEquals(listOf("u1"), repo.items.value.map { it.id })
    }
}
