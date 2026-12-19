package dev.riley.jarvis.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * The seams between UI and data. Each has a fake in-memory version today; the real Jarvis
 * backend (phone model, router, Flint on the desktop) slots in behind the same interfaces.
 */
interface ChatRepository {
    /** Every message in every channel; screens filter by [ChatMessage.channelId]. */
    val messages: StateFlow<List<ChatMessage>>
    fun send(channelId: Long, text: String, spoken: Boolean = false, attachments: List<Attachment> = emptyList())

    /** The chat's switch: Auto lets the router pick the phone's model or Flint. */
    val mode: StateFlow<ChatMode>
    fun setMode(mode: ChatMode)

    /** True while a page of older messages is on its way. */
    val loadingOlder: StateFlow<Boolean> get() = NeverLoading
    /** Fetches the page of messages before the oldest one shown, if there are any. */
    fun loadOlder() {}
    /** Fetches older messages for a specific channel ([Channel.EVERYTHING_ID] or [Channel.HEALTH_ID]). */
    fun loadOlder(channelId: Long) {
        if (channelId == Channel.EVERYTHING_ID) loadOlder()
    }
    /** Undoes a tool change listed under one of Cassini's replies. */
    fun undoChange(changeId: String) {}
    /** Tracks which channel is active so voice turns target that channel too. */
    fun setVoiceChannel(channelId: Long) {}
    /** Errors from chat actions (e.g. a failed Undo) to show briefly above the input box. */
    val errors: Flow<String> get() = emptyFlow()
}

private val NeverLoading: StateFlow<Boolean> = kotlinx.coroutines.flow.MutableStateFlow(false)

interface TaskRepository {
    val tasks: StateFlow<List<JarvisTask>>
    /** Adds one of Riley's own to-dos. */
    fun add(title: String)
    /** Ticks a task done, or puts it back as it was. */
    fun setDone(id: String, done: Boolean)
    /** Deletes one of Riley's own to-dos for good (the screen holds it back for Undo first). */
    fun delete(id: String)
    /** A short line to show above the list when something didn't go through, else null. */
    val notice: StateFlow<String?>
}

interface ScheduleRepository {
    /** Everything scheduled, past and future; the Schedule screen picks what is still ahead. */
    val items: StateFlow<List<ScheduledItem>>
    /**
     * Adds one of Riley's own items: a reminder, a due date or a session. [time] is null for an
     * all-day item, and always null for a due date.
     */
    fun add(title: String, kind: ScheduleKind, date: java.time.LocalDate, time: java.time.LocalTime?)
    /**
     * Deletes an item Riley or an agent added, for good (the screen holds it back for Undo
     * first). Automatic runs come from the desktop's timers and can't be deleted.
     */
    fun delete(id: String)
    /** A short line to show on the Schedule when an add or a delete didn't go through, else null. */
    val notice: StateFlow<String?>
    /** Clears [notice] when Riley dismisses it. */
    fun clearNotice() {}
    /**
     * True once [items] holds the hub's own list. Before that it is empty because nothing has
     * arrived yet, not because nothing is scheduled, so alerts aren't cleared on it.
     */
    val synced: StateFlow<Boolean>
}

interface WorkspaceRepository {
    val templates: List<Template>
    val artifacts: List<Artifact>
    val channels: List<Channel>
}

interface SettingsRepository {
    val settings: StateFlow<JarvisSettings>
    fun update(change: (JarvisSettings) -> JarvisSettings)
}

interface VoiceController {
    val state: StateFlow<VoiceState>
    /** Lines to show where chat errors show. The text is already written for Riley. */
    val errors: Flow<String> get() = emptyFlow()
    fun start()
    fun end()
    fun toggleMute()
    /** Tap the orb: start, stop, or cut off the voice and start again. */
    fun onOrb() { start() }
    /** The first tap was refused. The screen says how to allow the mic. */
    fun micRefused() {}
}

interface HealthRepository {
    val date: StateFlow<java.time.LocalDate>
    val plan: StateFlow<List<HealthPlanEntry>>
    val logs: StateFlow<List<HealthLogItem>>
    val synced: StateFlow<Boolean>
    val notice: StateFlow<String?>
    /** Meds he has logged before, newest first, one per name. Filled by [refreshRecentMeds]. */
    val recentMeds: StateFlow<List<String>>
    fun refresh(date: java.time.LocalDate? = null)
    /** Asks the hub for the med history (all days, chat-logged ones included). */
    fun refreshRecentMeds() {}
    fun quickLog(
        kind: HealthEntryKind,
        title: String,
        detail: String? = null,
        value: Double? = null,
        unit: String? = null,
    )
    fun clearNotice() {}
}

interface CardRepository {
    val active: StateFlow<List<CassiniCard>>
    val archived: StateFlow<List<CassiniCard>>
    val archivedNext: StateFlow<String?>
    val freshrss: StateFlow<String>
    val hubOnline: StateFlow<Boolean>
    val notice: StateFlow<String?>
    val deepMarkdown: StateFlow<String?>
    val deepLoading: StateFlow<Boolean>
    val deepError: StateFlow<String?>
    val deepCardId: StateFlow<String?>
    fun refresh()
    fun archive(id: String)
    fun loadArchived(before: String? = null)
    fun openDeep(id: String)
    fun closeDeep()
    fun clearNotice() {}
}
