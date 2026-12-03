package dev.riley.jarvis.data.hub

import dev.riley.jarvis.data.JarvisTask
import dev.riley.jarvis.data.TaskRepository
import dev.riley.jarvis.data.TaskStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID

/**
 * Tasks from the hub: agents' work and Riley's own to-dos. The list is asked for each time the
 * app signs in (a reconnect included), and kept current by the hub's task events after that.
 *
 * Changes show at once. A new to-do waits in the hub client's outbox until the hub has it, so it
 * survives a dropped connection. A tick or a delete needs the hub there and then: when it can't
 * be sent, the row goes back as it was and [notice] says why.
 */
class HubTaskRepository(
    frames: Flow<HubIn>,
    private val send: (HubOut) -> Boolean,
    private val sendQueued: (HubOut.Acked) -> Unit,
    scope: CoroutineScope,
    private val now: () -> Instant = Instant::now,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) : TaskRepository {
    constructor(hub: HubClient, scope: CoroutineScope) : this(hub.frames, hub::send, hub::sendQueued, scope)

    private val lock = Any()
    private val state = MutableStateFlow<List<JarvisTask>>(emptyList())
    override val tasks: StateFlow<List<JarvisTask>> = state.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    override val notice: StateFlow<String?> = _notice.asStateFlow()

    /** New to-dos the hub hasn't acked yet, by client id, shown on top until it has. */
    private val pending = LinkedHashMap<String, JarvisTask>()

    init {
        scope.launch { frames.collect { synchronized(lock) { onFrame(it) } } }
    }

    override fun add(title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        val clientId = newId()
        synchronized(lock) {
            _notice.value = null
            val task = JarvisTask(localId(clientId), trimmed, TaskStatus.Todo, mine = true, updatedAt = now())
            pending[clientId] = task
            state.value = listOf(task) + state.value
        }
        sendQueued(HubOut.TaskAdd(clientId, trimmed))
    }

    override fun setDone(id: String, done: Boolean) {
        synchronized(lock) { setDoneLocked(id, done) }
    }

    private fun setDoneLocked(id: String, done: Boolean) {
        val task = state.value.firstOrNull { it.id == id } ?: return
        if (isLocal(id)) {
            _notice.value = "That one is still on its way to the hub. Try again in a moment."
            return
        }
        _notice.value = null
        // An agent's task goes back to whatever the hub says it was; a to-do goes back to To do.
        val guess = when {
            done -> TaskStatus.Done
            task.mine -> TaskStatus.Todo
            else -> task.status
        }
        replace(task.copy(status = guess, updatedAt = now()))
        if (!send(HubOut.TaskDone(id, done))) {
            replace(task)
            _notice.value = OFFLINE
        }
    }

    override fun delete(id: String) {
        synchronized(lock) { deleteLocked(id) }
    }

    private fun deleteLocked(id: String) {
        val index = state.value.indexOfFirst { it.id == id }
        if (index < 0) return
        val task = state.value[index]
        if (!task.mine) return
        if (isLocal(id)) {
            _notice.value = "That one is still on its way to the hub, so it wasn't deleted. Try again in a moment."
            return
        }
        _notice.value = null
        state.value = state.value.filterNot { it.id == id }
        if (!send(HubOut.TaskDelete(id))) {
            state.value = state.value.toMutableList().apply { add(minOf(index, size), task) }
            _notice.value = OFFLINE
        }
    }

    private fun onFrame(frame: HubIn) {
        when (frame) {
            is HubIn.AuthOk -> send(HubOut.TasksList)
            is HubIn.Tasks -> {
                val fromHub = frame.items.map(::toTask)
                state.value = pending.values.toList() + fromHub
            }
            is HubIn.TaskAck -> {
                pending.remove(frame.clientId)
                val task = toTask(frame.task)
                val local = localId(frame.clientId)
                state.value = if (state.value.any { it.id == local }) {
                    state.value.filterNot { it.id == task.id }.map { if (it.id == local) task else it }
                } else {
                    upserted(state.value, task)
                }
            }
            is HubIn.TaskChanged -> state.value = upserted(state.value, toTask(frame.task))
            is HubIn.TaskDeleted -> state.value = state.value.filterNot { it.id == frame.id }
            is HubIn.Error -> {
                val forType = frame.forType ?: return
                if (!forType.startsWith("task")) return
                frame.clientId?.let { cid ->
                    pending.remove(cid)?.let { gone -> state.value = state.value.filterNot { it.id == gone.id } }
                }
                _notice.value = frame.text ?: "The hub didn't take that."
                // The row was changed before the hub answered; get the hub's own list back.
                if (forType == "task.done" || forType == "task.delete") send(HubOut.TasksList)
            }
            else -> Unit
        }
    }

    private fun replace(task: JarvisTask) {
        state.value = state.value.map { if (it.id == task.id) task else it }
    }

    companion object {
        const val OFFLINE = "Can't reach the hub right now, so that didn't change."

        private fun localId(clientId: String) = "local:$clientId"
        private fun isLocal(id: String) = id.startsWith("local:")

        /** The task in place if it's already listed, else on top. */
        fun upserted(list: List<JarvisTask>, task: JarvisTask): List<JarvisTask> =
            if (list.any { it.id == task.id }) list.map { if (it.id == task.id) task else it } else listOf(task) + list

        fun status(wire: String): TaskStatus = when (wire) {
            "todo" -> TaskStatus.Todo
            "needs_input" -> TaskStatus.NeedsInput
            "ready_for_review" -> TaskStatus.ReadyForReview
            "waiting" -> TaskStatus.WaitingOnSomeone
            "done" -> TaskStatus.Done
            else -> TaskStatus.Working
        }

        fun toTask(t: HubTask): JarvisTask = JarvisTask(
            id = t.id,
            title = t.title,
            status = status(t.status),
            note = t.note,
            mine = t.owner == "riley",
            updatedAt = t.updatedAt?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() },
        )
    }
}
