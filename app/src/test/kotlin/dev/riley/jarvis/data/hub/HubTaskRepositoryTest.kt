package dev.riley.jarvis.data.hub

import dev.riley.jarvis.data.TaskStatus
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class HubTaskRepositoryTest {
    private val frames = MutableSharedFlow<HubIn>(extraBufferCapacity = 64)
    private val sent = mutableListOf<HubOut>()
    private val queued = mutableListOf<HubOut.Acked>()
    private var online = true
    private var nextId = 0

    private fun repo(scope: kotlinx.coroutines.CoroutineScope) = HubTaskRepository(
        frames,
        send = { sent += it; online },
        sendQueued = { queued += it },
        scope = scope,
        now = { Instant.parse("2026-12-03T20:00:00Z") },
        newId = { "c${++nextId}" },
    )

    private fun hubTask(id: String, title: String, status: String = "todo", owner: String = "riley") =
        HubTask(id, title, null, status, owner, "2026-12-03T19:58:00.123456+00:00")

    @Test
    fun signingInAsksForTheListAndShowsIt() = runTest(UnconfinedTestDispatcher()) {
        val repo = repo(backgroundScope)
        frames.emit(HubIn.AuthOk("pin", false, "t"))
        assertEquals(listOf<HubOut>(HubOut.TasksList), sent)

        frames.emit(HubIn.Tasks(listOf(hubTask("a", "Router", "working", "flint"), hubTask("b", "Milk"))))
        val (agent, mine) = repo.tasks.value
        assertEquals(TaskStatus.Working, agent.status)
        assertFalse(agent.mine)
        assertTrue(mine.mine)
        assertEquals(Instant.parse("2026-12-03T19:58:00.123456Z"), mine.updatedAt)
    }

    @Test
    fun aNewToDoShowsAtOnceAndBecomesTheHubsOnAck() = runTest(UnconfinedTestDispatcher()) {
        val repo = repo(backgroundScope)
        repo.add("  Buy milk ")
        val out = queued.single() as HubOut.TaskAdd
        assertEquals("c1", out.clientId)
        assertEquals("Buy milk", out.title)
        val local = repo.tasks.value.single()
        assertEquals(TaskStatus.Todo, local.status)
        assertTrue(local.mine)

        // A list that arrives before the ack keeps the new one on top.
        frames.emit(HubIn.Tasks(listOf(hubTask("x", "Older"))))
        assertEquals(listOf("Buy milk", "Older"), repo.tasks.value.map { it.title })

        frames.emit(HubIn.TaskAck("c1", hubTask("t1", "Buy milk"), duplicate = false))
        assertEquals(listOf("t1", "x"), repo.tasks.value.map { it.id })
        // Another device's copy of the same event changes nothing.
        frames.emit(HubIn.TaskChanged(hubTask("t1", "Buy milk")))
        assertEquals(listOf("t1", "x"), repo.tasks.value.map { it.id })
    }

    @Test
    fun tickAndUntick() = runTest(UnconfinedTestDispatcher()) {
        val repo = repo(backgroundScope)
        frames.emit(HubIn.Tasks(listOf(hubTask("t1", "Milk"))))
        repo.setDone("t1", true)
        assertEquals(TaskStatus.Done, repo.tasks.value.single().status)
        assertEquals(HubOut.TaskDone("t1", true), sent.last())
        frames.emit(HubIn.TaskChanged(hubTask("t1", "Milk", "done")))
        repo.setDone("t1", false)
        assertEquals(TaskStatus.Todo, repo.tasks.value.single().status)
        assertEquals(HubOut.TaskDone("t1", false), sent.last())
    }

    @Test
    fun offlineTickGoesBackAndSaysWhy() = runTest(UnconfinedTestDispatcher()) {
        val repo = repo(backgroundScope)
        frames.emit(HubIn.Tasks(listOf(hubTask("t1", "Milk"))))
        online = false
        repo.setDone("t1", true)
        assertEquals(TaskStatus.Todo, repo.tasks.value.single().status)
        assertEquals(HubTaskRepository.OFFLINE, repo.notice.value)
        repo.delete("t1")
        assertEquals(1, repo.tasks.value.size)
        online = true
        repo.delete("t1")
        assertTrue(repo.tasks.value.isEmpty())
        assertNull(repo.notice.value)
        assertEquals(HubOut.TaskDelete("t1"), sent.last())
    }

    @Test
    fun anAgentsTaskCantBeDeleted() = runTest(UnconfinedTestDispatcher()) {
        val repo = repo(backgroundScope)
        frames.emit(HubIn.Tasks(listOf(hubTask("a", "Router", "working", "flint"))))
        repo.delete("a")
        assertEquals(1, repo.tasks.value.size)
        assertTrue(sent.none { it is HubOut.TaskDelete })
    }

    @Test
    fun aRefusalShowsTheHubsWordsAndRelists() = runTest(UnconfinedTestDispatcher()) {
        val repo = repo(backgroundScope)
        frames.emit(HubIn.Tasks(listOf(hubTask("t1", "Milk"))))
        repo.delete("t1")
        frames.emit(HubIn.Error("task.delete", null, null, "That task is gone.", "t1"))
        assertEquals("That task is gone.", repo.notice.value)
        assertEquals(HubOut.TasksList, sent.last())

        // A refused new to-do comes off the list.
        repo.add("x".repeat(600))
        frames.emit(HubIn.Error("task.add", "c1", null, "title is longer than 500 characters"))
        assertTrue(repo.tasks.value.isEmpty())
    }

    @Test
    fun aNewToDoCantBeTickedBeforeTheHubHasIt() = runTest(UnconfinedTestDispatcher()) {
        val repo = repo(backgroundScope)
        repo.add("Fast")
        repo.setDone(repo.tasks.value.single().id, true)
        assertEquals(TaskStatus.Todo, repo.tasks.value.single().status)
        assertTrue(repo.notice.value!!.contains("still on its way"))
    }

    @Test
    fun deletedElsewhereGoesAway() = runTest(UnconfinedTestDispatcher()) {
        val repo = repo(backgroundScope)
        frames.emit(HubIn.Tasks(listOf(hubTask("t1", "Milk"), hubTask("t2", "Eggs"))))
        frames.emit(HubIn.TaskDeleted("t1"))
        assertEquals(listOf("t2"), repo.tasks.value.map { it.id })
    }

    @Test
    fun statusNames() {
        assertEquals(TaskStatus.NeedsInput, HubTaskRepository.status("needs_input"))
        assertEquals(TaskStatus.ReadyForReview, HubTaskRepository.status("ready_for_review"))
        assertEquals(TaskStatus.WaitingOnSomeone, HubTaskRepository.status("waiting"))
        assertEquals(TaskStatus.Working, HubTaskRepository.status("something new"))
    }
}
