package dev.riley.jarvis.data.hub

import dev.riley.jarvis.data.HealthEntryKind
import dev.riley.jarvis.data.HealthLogItem
import dev.riley.jarvis.data.HealthPlanEntry
import dev.riley.jarvis.data.HealthPlanStatus
import dev.riley.jarvis.data.HealthRepository
import kotlinx.coroutines.CoroutineScope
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
 * Today's health day plan, logged entries, and Health Connect stats synced from the hub.
 */
class HubHealthRepository(
    frames: Flow<HubIn>,
    private val send: (HubOut) -> Boolean,
    private val sendQueued: (HubOut.Acked) -> Unit,
    scope: CoroutineScope,
    private val todayProvider: () -> LocalDate = { LocalDate.now() },
    private val nowTimeProvider: () -> LocalTime = { LocalTime.now().withSecond(0).withNano(0) },
    private val newId: () -> String = { UUID.randomUUID().toString() },
) : HealthRepository {
    constructor(hub: HubClient, scope: CoroutineScope) :
        this(hub.frames, hub::send, hub::sendQueued, scope)

    private val lock = Any()
    private val _date = MutableStateFlow(todayProvider())
    override val date: StateFlow<LocalDate> = _date.asStateFlow()

    private val _plan = MutableStateFlow<List<HealthPlanEntry>>(emptyList())
    override val plan: StateFlow<List<HealthPlanEntry>> = _plan.asStateFlow()

    private val _logs = MutableStateFlow<List<HealthLogItem>>(emptyList())
    override val logs: StateFlow<List<HealthLogItem>> = _logs.asStateFlow()

    private val _synced = MutableStateFlow(false)
    override val synced: StateFlow<Boolean> = _synced.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    override val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _recentMeds = MutableStateFlow<List<String>>(emptyList())
    override val recentMeds: StateFlow<List<String>> = _recentMeds.asStateFlow()

    /** Quick-logged items waiting for `health.log.ack` / `health.day`, keyed by client id. */
    private val pendingLogs = LinkedHashMap<String, HealthLogItem>()

    init {
        scope.launch { frames.collect { synchronized(lock) { onFrame(it) } } }
    }

    override fun refresh(date: LocalDate?) {
        val target = date ?: todayProvider()
        synchronized(lock) {
            _date.value = target
            _notice.value = null
        }
        send(HubOut.HealthGet(target.toString()))
    }

    override fun refreshRecentMeds() {
        send(HubOut.HealthMedsGet())
    }

    override fun quickLog(
        kind: HealthEntryKind,
        title: String,
        detail: String?,
        value: Double?,
        unit: String?,
    ) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        val clientId = newId()
        val targetDate = _date.value
        val at = nowTimeProvider()
        val optimistic = HealthLogItem(
            id = LOCAL_PREFIX + clientId,
            kind = kind,
            title = trimmed,
            detail = detail?.trim()?.takeIf { it.isNotEmpty() },
            value = value,
            unit = unit,
            date = targetDate,
            time = at,
            source = "button",
            pending = true,
        )
        synchronized(lock) {
            _notice.value = null
            pendingLogs[clientId] = optimistic
            _logs.value = _logs.value + optimistic
        }
        sendQueued(
            HubOut.HealthLogAdd(
                clientId = clientId,
                kind = kind.wire,
                title = trimmed,
                detail = optimistic.detail,
                value = value,
                unit = unit,
                date = targetDate.toString(),
                time = at.format(HH_MM),
            ),
        )
    }

    override fun clearNotice() {
        _notice.value = null
    }

    private fun onFrame(frame: HubIn) {
        when (frame) {
            is HubIn.AuthOk -> send(HubOut.HealthGet(_date.value.toString()))
            is HubIn.HealthDay -> {
                val parsedDate = runCatching { LocalDate.parse(frame.date) }.getOrNull() ?: return
                _date.value = parsedDate
                _plan.value = frame.plan.mapNotNull(::toPlanEntry)
                val serverLogs = frame.logs.mapNotNull(::toLogItem)
                val pending = pendingLogs.values.filter { p -> p.date == parsedDate }
                _logs.value = serverLogs + pending
                _synced.value = true
            }
            is HubIn.HealthMeds -> _recentMeds.value = frame.meds.map { it.title }
            is HubIn.HealthLogAck -> {
                pendingLogs.remove(frame.clientId)
                val localId = LOCAL_PREFIX + frame.clientId
                val entry = toLogItem(frame.entry)
                val current = _logs.value.filterNot { it.id == localId || (entry != null && it.id == entry.id) }
                _logs.value = if (entry != null) current + entry else current
            }
            is HubIn.HealthSynced,
            is HubIn.ToolUndone,
            is HubIn.HealthCheckin,
            -> send(HubOut.HealthGet(_date.value.toString()))
            is HubIn.ChatReply -> {
                if (frame.channel == "health" || frame.changes.any { it.kind.startsWith("health.") }) {
                    send(HubOut.HealthGet(_date.value.toString()))
                }
            }
            is HubIn.Error -> if (frame.forType == "health.log.add") {
                frame.clientId?.let { cid ->
                    pendingLogs.remove(cid)?.let { gone ->
                        _logs.value = _logs.value.filterNot { it.id == gone.id }
                    }
                }
                _notice.value = frame.text ?: "Couldn't save that health entry."
            }
            else -> Unit
        }
    }

    companion object {
        private val HH_MM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        private const val LOCAL_PREFIX = "local-health:"

        fun toLogItem(dto: HubHealthLogItem): HealthLogItem? {
            val d = runCatching { LocalDate.parse(dto.date) }.getOrNull() ?: return null
            val t = dto.time?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
            return HealthLogItem(
                id = dto.id,
                kind = HealthEntryKind.fromWire(dto.kind),
                title = dto.title,
                detail = dto.detail,
                value = dto.value,
                unit = dto.unit,
                date = d,
                time = t,
                source = dto.source,
                pending = false,
            )
        }

        fun toPlanEntry(dto: HubHealthPlanItem): HealthPlanEntry? {
            val d = runCatching { LocalDate.parse(dto.date) }.getOrNull() ?: return null
            val t = dto.time?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
            return HealthPlanEntry(
                id = dto.id,
                kind = HealthEntryKind.fromWire(dto.kind),
                title = dto.title,
                detail = dto.detail,
                date = d,
                time = t,
                status = HealthPlanStatus.fromWire(dto.status),
                madeBy = dto.madeBy,
                scheduleItemId = dto.scheduleItemId,
            )
        }
    }
}
