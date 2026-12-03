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

/**
 * The Schedule from the hub: what Riley or an agent added, and the desktop's timed jobs as
 * automatic runs. Asked for each time the app signs in, and again every [refreshMs] while the app
 * runs, so a new day's runs show up; added and deleted items arrive as events in between.
 */
class HubScheduleRepository(
    frames: Flow<HubIn>,
    private val send: (HubOut) -> Boolean,
    scope: CoroutineScope,
    refreshMs: Long? = 30 * 60_000L,
) : ScheduleRepository {
    constructor(hub: HubClient, scope: CoroutineScope) : this(hub.frames, hub::send, scope)

    private val lock = Any()
    private val state = MutableStateFlow<List<ScheduledItem>>(emptyList())
    override val items: StateFlow<List<ScheduledItem>> = state.asStateFlow()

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

    private fun onFrame(frame: HubIn) {
        when (frame) {
            is HubIn.AuthOk -> send(HubOut.ScheduleList())
            is HubIn.Schedule -> state.value = frame.items.mapNotNull(::toItem)
            is HubIn.ScheduleAck -> toItem(frame.item)?.let { upsert(it) }
            is HubIn.ScheduleChanged -> toItem(frame.item)?.let { upsert(it) }
            is HubIn.ScheduleDeleted -> state.value = state.value.filterNot { it.id == frame.id }
            else -> Unit
        }
    }

    private fun upsert(item: ScheduledItem) {
        state.value = state.value.filterNot { it.id == item.id } + item
    }

    companion object {
        fun kind(wire: String): ScheduleKind = when (wire) {
            "automatic" -> ScheduleKind.AutomaticRun
            "session" -> ScheduleKind.Session
            "due" -> ScheduleKind.DueDate
            else -> ScheduleKind.Reminder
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
