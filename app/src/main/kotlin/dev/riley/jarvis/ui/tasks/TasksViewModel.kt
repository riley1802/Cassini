package dev.riley.jarvis.ui.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.riley.jarvis.data.JarvisTask
import dev.riley.jarvis.data.TaskRepository
import dev.riley.jarvis.data.TaskStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

enum class TaskFilter { Today, All }

class TasksViewModel(private val repo: TaskRepository) : ViewModel() {
    private val _filter = MutableStateFlow(TaskFilter.Today)
    val filter: StateFlow<TaskFilter> = _filter.asStateFlow()

    private val _draft = MutableStateFlow("")
    val draft: StateFlow<String> = _draft.asStateFlow()

    /** Today hides finished work and anything not marked for today; All shows everything. */
    val visible: StateFlow<List<JarvisTask>> = combine(repo.tasks, _filter) { tasks, f ->
        when (f) {
            TaskFilter.Today -> tasks.filter { it.isToday && it.status != TaskStatus.Done }
            TaskFilter.All -> tasks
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
}
