package dev.riley.jarvis.data

import kotlinx.coroutines.flow.StateFlow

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
}

interface TaskRepository {
    val tasks: StateFlow<List<JarvisTask>>
    fun add(title: String)
}

interface ScheduleRepository {
    /** Everything scheduled, past and future; the Schedule screen picks what is still ahead. */
    val items: StateFlow<List<ScheduledItem>>
}

interface WorkspaceRepository {
    val templates: List<Template>
    val artifacts: List<Artifact>
    val channels: List<Channel>
}

interface SessionRepository {
    val sessions: List<SessionSummary>
    val computers: List<Computer>
}

interface SettingsRepository {
    val settings: StateFlow<JarvisSettings>
    fun update(change: (JarvisSettings) -> JarvisSettings)
}

interface VoiceController {
    val state: StateFlow<VoiceState>
    fun start()
    fun end()
    fun toggleMute()
}
