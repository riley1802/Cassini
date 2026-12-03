package dev.riley.jarvis.ui.tasks

import dev.riley.jarvis.MainDispatcherRule
import dev.riley.jarvis.data.FakeTaskRepository
import dev.riley.jarvis.data.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TasksViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val repo = FakeTaskRepository()
    // Lazy: the ViewModel starts collecting on Main, which the rule only swaps in once the test starts.
    private val vm by lazy { TasksViewModel(repo) }

    @Test fun `today hides done work and tasks not marked for today`() {
        assertTrue(vm.visible.value.isNotEmpty())
        assertTrue(vm.visible.value.all { it.isToday && it.status != TaskStatus.Done })
    }

    @Test fun `all shows every task`() {
        vm.setFilter(TaskFilter.All)
        assertEquals(repo.tasks.value, vm.visible.value)
    }

    @Test fun `adding puts the new to-do on top`() {
        vm.onDraftChange("  Pick a voice  ")
        assertTrue(vm.addTask())
        val top = vm.visible.value.first()
        assertEquals("Pick a voice", top.title)
        assertEquals(TaskStatus.Todo, top.status)
        assertTrue(top.mine)
        assertEquals("", vm.draft.value)
    }

    @Test fun `the ring ticks and un-ticks`() {
        vm.setFilter(TaskFilter.All)
        val cable = vm.visible.value.first { it.title == "Pick up a USB-C cable" }
        vm.toggleDone(cable)
        assertEquals(TaskStatus.Done, repo.tasks.value.first { it.id == cable.id }.status)
        vm.toggleDone(repo.tasks.value.first { it.id == cable.id })
        assertEquals(TaskStatus.Todo, repo.tasks.value.first { it.id == cable.id }.status)
    }

    @Test fun `a swiped to-do is held for Undo, then deleted`() {
        vm.setFilter(TaskFilter.All)
        val cable = vm.visible.value.first { it.title == "Pick up a USB-C cable" }
        vm.delete(cable)
        assertEquals(cable, vm.held.value)
        assertFalse(vm.visible.value.any { it.id == cable.id })
        assertTrue(repo.tasks.value.any { it.id == cable.id }) // not deleted yet

        main.dispatcher.scheduler.advanceTimeBy(UNDO_MS + 1)
        assertNull(vm.held.value)
        assertFalse(repo.tasks.value.any { it.id == cable.id })
    }

    @Test fun `undo brings it back and nothing is deleted`() {
        vm.setFilter(TaskFilter.All)
        val cable = vm.visible.value.first { it.title == "Pick up a USB-C cable" }
        vm.delete(cable)
        vm.undo()
        main.dispatcher.scheduler.advanceTimeBy(UNDO_MS + 1)
        assertTrue(vm.visible.value.any { it.id == cable.id })
        assertTrue(repo.tasks.value.any { it.id == cable.id })
    }

    @Test fun `a second swipe deletes the first at once`() {
        vm.setFilter(TaskFilter.All)
        val cable = vm.visible.value.first { it.title == "Pick up a USB-C cable" }
        val save = vm.visible.value.first { it.title == "Export the Ledger Rush save" }
        vm.delete(cable)
        vm.delete(save)
        assertFalse(repo.tasks.value.any { it.id == cable.id })
        assertEquals(save, vm.held.value)
    }

    @Test fun `an agent's task can't be swiped away`() {
        val agents = vm.visible.value.first { !it.mine }
        vm.delete(agents)
        assertNull(vm.held.value)
    }

    @Test fun `blank task is ignored`() {
        val before = repo.tasks.value.size
        vm.onDraftChange("   ")
        assertFalse(vm.addTask())
        assertEquals(before, repo.tasks.value.size)
    }

    @Test fun `badge shows while a task needs input`() {
        assertEquals(repo.tasks.value.any { it.status == TaskStatus.NeedsInput }, vm.needsAttention.value)
    }
}
