package dev.riley.jarvis.data.hub

import dev.riley.jarvis.data.ScheduleKind
import dev.riley.jarvis.data.ScheduleRepository
import dev.riley.jarvis.data.ScheduledItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * The Schedule from the hub: what Riley or an agent added, and the desktop's timed jobs as
 * automatic runs. Asked for each time the app signs in, and again every [refreshMs] while the app
 * runs, so a new day's runs show up; added and deleted items arrive as events in between.
 *
 * Riley's own items show the moment he adds them, and stay through a refresh until the hub
 * has acked them; [sendQueued] resends them after a dropped connection.
 */
class HubScheduleRepository(
    frames: Flow<HubIn>,
    private val send: (HubOut) -> Boolean,
    private val sendQueued: (HubOut.Acked) -> Unit,
    scope: CoroutineScope,
    refreshMs: Long? = 30 * 60_000L,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) : ScheduleRepository {
    constructor(hub: HubClient, scope: CoroutineScope) : this(hub.frames, hub::send, hub::sendQueued, scope)

    private val lock = Any()
    private val state = MutableStateFlow<List<ScheduledItem>>(emptyList())
    override val items: StateFlow<List<ScheduledItem>> = state.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    override val notice: StateFlow<String?> = _notice.asStateFlow()

    /** Added items the hub hasn't acked yet, by client id. */
    private val pending = LinkedHashMap<String, ScheduledItem>()

    init {
        scope.launch { frames.collect { synchronized(lock) { onFrame(it) } } }
        if (refreshMs != null) {
            scope.launch {
                while (true) {
                    delay(refreshMs)
                    send(HubOut.ScheduleList())
                }
            }
        }
    }

    override fun add(title: String, kind: ScheduleKind, date: LocalDate, time: LocalTime?) {
        val trimmed = title.trim()
        val wire = wire(kind) ?: return
        if (trimmed.isEmpty()) return
        // A due date is the day itself; the hub would take a time, but the screen never shows one.
        val at = if (kind == ScheduleKind.DueDate) null else time?.withSecond(0)?.withNano(0)
        val clientId = newId()
        synchronized(lock) {
            _notice.value = null
            val item = ScheduledItem(localId(clientId), trimmed, kind, date, at)
            pending[clientId] = item
            state.value = state.value + item
        }
        sendQueued(HubOut.ScheduleAdd(clientId, wire, trimmed, date.toString(), at?.format(HH_MM)))
    }

    private fun onFrame(frame: HubIn) {
        when (frame) {
            is HubIn.AuthOk -> send(HubOut.ScheduleList())
            is HubIn.Schedule -> state.value = frame.items.mapNotNull(::toItem) + pending.values
            is HubIn.ScheduleAck -> {
                pending.remove(frame.clientId)
                val local = localId(frame.clientId)
                state.value = state.value.filterNot { it.id == local }
                toItem(frame.item)?.let { upsert(it) }
            }
            is HubIn.ScheduleChanged -> toItem(frame.item)?.let { upsert(it) }
            is HubIn.ScheduleDeleted -> state.value = state.value.filterNot { it.id == frame.id }
            is HubIn.Error -> {
                if (frame.forType != "schedule.add") return
                frame.clientId?.let { cid ->
                    pending.remove(cid)?.let { gone -> state.value = state.value.filterNot { it.id == gone.id } }
                }
                _notice.value = frame.text ?: "The hub didn't take that."
            }
            else -> Unit
        }
    }

    private fun upsert(item: ScheduledItem) {
        state.value = state.value.filterNot { it.id == item.id } + item
    }

    companion object {
        private val HH_MM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        private fun localId(clientId: String) = "local:$clientId"

        fun kind(wire: String): ScheduleKind = when (wire) {
            "automatic" -> ScheduleKind.AutomaticRun
            "session" -> ScheduleKind.Session
            "due" -> ScheduleKind.DueDate
            else -> ScheduleKind.Reminder
        }

        /** The hub's name for a kind Riley can add; null for automatic runs, which only the desktop makes. */
        fun wire(kind: ScheduleKind): String? = when (kind) {
            ScheduleKind.Reminder -> "reminder"
            ScheduleKind.DueDate -> "due"
            ScheduleKind.Session -> "session"
            ScheduleKind.AutomaticRun -> null
        }

        /** Null for an item whose date or time can't be read, rather than a wrong day. */
        fun toItem(i: HubScheduleItem): ScheduledItem? {
            val date = runCatching { LocalDate.parse(i.date) }.getOrNull() ?: return null
            val time = i.time?.let { runCatching { LocalTime.parse(it) }.getOrNull() ?: return null }
            val kind = kind(i.kind)
            val detail = i.detail ?: if (kind == ScheduleKind.AutomaticRun) "on the desktop" else null
            return ScheduledItem(i.id, i.title, kind, date, time, detail)
        }
    }
}
