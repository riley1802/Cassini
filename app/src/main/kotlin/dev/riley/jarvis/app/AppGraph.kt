package dev.riley.jarvis.app

import android.content.Context
import dev.riley.jarvis.data.ChatRepository
import dev.riley.jarvis.data.attachments.AttachmentStore
import dev.riley.jarvis.data.attachments.LocalAttachmentStore
import dev.riley.jarvis.data.FakeChatRepository
import dev.riley.jarvis.data.FakeScheduleRepository
import dev.riley.jarvis.data.FakeSessionRepository
import dev.riley.jarvis.data.FakeSettingsRepository
import dev.riley.jarvis.data.FakeTaskRepository
import dev.riley.jarvis.data.FakeVoiceController
import dev.riley.jarvis.data.FakeWorkspaceRepository
import dev.riley.jarvis.data.ScheduleRepository
import dev.riley.jarvis.data.SessionRepository
import dev.riley.jarvis.data.SettingsRepository
import dev.riley.jarvis.data.TaskRepository
import dev.riley.jarvis.data.VoiceController
import dev.riley.jarvis.data.WorkspaceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Hand-wired dependencies. Swapping a fake for the real backend is a one-line change here,
 * and nothing in the UI layer needs to know.
 */
class AppGraph(context: Context) {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val chat: ChatRepository = FakeChatRepository(appScope)
    val tasks: TaskRepository = FakeTaskRepository()
    val schedule: ScheduleRepository = FakeScheduleRepository()
    val workspace: WorkspaceRepository = FakeWorkspaceRepository()
    val sessions: SessionRepository = FakeSessionRepository()
    val settings: SettingsRepository = FakeSettingsRepository()
    val voice: VoiceController = FakeVoiceController(appScope)
    val attachments: AttachmentStore = LocalAttachmentStore(context.applicationContext)
}
