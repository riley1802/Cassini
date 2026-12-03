package dev.riley.jarvis.ui.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.riley.jarvis.data.JarvisTask
import dev.riley.jarvis.data.TaskRepository
import dev.riley.jarvis.data.TaskStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class TaskFilter { Today, All }

/** How long a swiped-away to-do can still be brought back with Undo. */
const val UNDO_MS = 5_000L

class TasksViewModel(private val repo: TaskRepository, private val undoMs: Long = UNDO_MS) : ViewModel() {
    private val _filter = MutableStateFlow(TaskFilter.Today)
    val filter: StateFlow<TaskFilter> = _filter.asStateFlow()

    private val _draft = MutableStateFlow("")
    val draft: StateFlow<String> = _draft.asStateFlow()

    /**
     * A to-do swiped away and not deleted yet: hidden from the list, and deleted for good once
     * Undo has passed (or another one is swiped, or the screen goes away).
     */
    private val _held = MutableStateFlow<JarvisTask?>(null)
    val held: StateFlow<JarvisTask?> = _held.asStateFlow()
    private var commit: Job? = null

    /** A line from the hub when something didn't go through. */
    val notice: StateFlow<String?> = repo.notice

    /** Today hides finished work and anything not marked for today; All shows everything. */
    val visible: StateFlow<List<JarvisTask>> = combine(repo.tasks, _filter, _held) { tasks, f, held ->
        val shown = if (held == null) tasks else tasks.filterNot { it.id == held.id }
        when (f) {
            TaskFilter.Today -> shown.filter { it.isToday && it.status != TaskStatus.Done }
            TaskFilter.All -> shown
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Drives the red dot on the Tasks tab: something is waiting on Riley. */
    val needsAttention: StateFlow<Boolean> = repo.tasks
        .map { list -> list.any { it.status == TaskStatus.NeedsInput } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setFilter(f: TaskFilter) {
        _filter.value = f
    }

    fun onDraftChange(text: String) {
        _draft.value = text
    }

    fun addTask(): Boolean {
        val title = _draft.value.trim()
        if (title.isEmpty()) return false
        repo.add(title)
        _draft.value = ""
        return true
    }

    /** The ring: ticks the task done, or un-ticks a done one. */
    fun toggleDone(task: JarvisTask) = repo.setDone(task.id, task.status != TaskStatus.Done)

    /** A swipe: only Riley's own to-dos can be deleted. */
    fun delete(task: JarvisTask) {
        if (!task.mine) return
        commitHeld()
        _held.value = task
        commit = viewModelScope.launch {
            delay(undoMs)
            commit = null
            commitHeld()
        }
    }

    fun undo() {
        commit?.cancel()
        commit = null
        _held.value = null
    }

    private fun commitHeld() {
        commit?.cancel()
        commit = null
        val task = _held.value ?: return
        _held.value = null
        repo.delete(task.id)
    }

    override fun onCleared() = commitHeld()
}
