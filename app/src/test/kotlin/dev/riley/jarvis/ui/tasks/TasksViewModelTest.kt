package dev.riley.jarvis.ui.tasks

import dev.riley.jarvis.MainDispatcherRule
import dev.riley.jarvis.data.FakeTaskRepository
import dev.riley.jarvis.data.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun `adding puts the new task on top as working`() {
        vm.onDraftChange("  Pick a voice  ")
        assertTrue(vm.addTask())
        val top = vm.visible.value.first()
        assertEquals("Pick a voice", top.title)
        assertEquals(TaskStatus.Working, top.status)
        assertEquals("", vm.draft.value)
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
