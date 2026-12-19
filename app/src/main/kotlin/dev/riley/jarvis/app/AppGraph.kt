package dev.riley.jarvis.app

import android.content.Context
import dev.riley.jarvis.data.ChatRepository
import dev.riley.jarvis.data.attachments.AttachmentStore
import dev.riley.jarvis.data.attachments.LocalAttachmentStore
import dev.riley.jarvis.data.FakeChatRepository
import dev.riley.jarvis.data.FakeScheduleRepository
import dev.riley.jarvis.data.FakeSettingsRepository
import dev.riley.jarvis.data.FakeSpeechModelFiles
import dev.riley.jarvis.data.FakeTaskRepository
import dev.riley.jarvis.data.FakeVoiceController
import dev.riley.jarvis.data.FakeWorkspaceRepository
import dev.riley.jarvis.data.FakeHealthRepository
import dev.riley.jarvis.data.FakeCardsRepository
import dev.riley.jarvis.data.CardRepository
import dev.riley.jarvis.data.HealthRepository
import dev.riley.jarvis.data.PrefsRecentMedsStore
import dev.riley.jarvis.data.RecentMedsStore
import dev.riley.jarvis.data.ScheduleRepository
import dev.riley.jarvis.data.SettingsRepository
import dev.riley.jarvis.data.TaskRepository
import dev.riley.jarvis.data.VoiceController
import dev.riley.jarvis.data.WorkspaceRepository
import dev.riley.jarvis.data.hub.HubChatRepository
import dev.riley.jarvis.data.hub.HubClient
import dev.riley.jarvis.data.voice.AndroidDownloadNetwork
import dev.riley.jarvis.data.voice.AndroidMic
import dev.riley.jarvis.data.voice.DictationController
import dev.riley.jarvis.data.voice.DownloadNetwork
import dev.riley.jarvis.data.voice.FakeDictationController
import dev.riley.jarvis.data.voice.OnDeviceDictation
import dev.riley.jarvis.data.voice.MoonshineFiles
import dev.riley.jarvis.data.voice.PrefsSelectedSpeechModel
import dev.riley.jarvis.data.voice.SpeechModels
import dev.riley.jarvis.data.voice.AndroidSayPlayer
import dev.riley.jarvis.data.voice.HubVoiceController
import dev.riley.jarvis.data.hub.HubScheduleRepository
import dev.riley.jarvis.data.hub.HubTaskRepository
import dev.riley.jarvis.data.hub.HubHealthRepository
import dev.riley.jarvis.data.hub.HubCardsRepository
import dev.riley.jarvis.data.hub.PrefsChatIdStore
import dev.riley.jarvis.alerts.AlertScheduler
import dev.riley.jarvis.alerts.CardPopupAlerts
import dev.riley.jarvis.alerts.HealthCheckinAlerts
import dev.riley.jarvis.alerts.planAlerts
import dev.riley.jarvis.data.health.AndroidHealthConnectReader
import dev.riley.jarvis.data.health.HealthConnectReader
import dev.riley.jarvis.data.health.HealthConnectSyncer
import dev.riley.jarvis.data.hub.HubAuth
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/**
 * Hand-wired dependencies. Swapping a fake for the real backend is a one-line change here,
 * and nothing in the UI layer needs to know.
 */
class AppGraph(context: Context, sampleData: Boolean = false) {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The one connection to the hub; sign-in and chat both go through it. */
    val hub = HubClient(appScope)
    /** The hub's chat, tasks and schedule; [sampleData] swaps in placeholders for the on-device UI tests. */
    private val hubChat: HubChatRepository? = if (sampleData) null else HubChatRepository(
        hub,
        PrefsChatIdStore(context.applicationContext.getSharedPreferences("hub", Context.MODE_PRIVATE)),
        appScope,
    )
    val chat: ChatRepository = hubChat ?: FakeChatRepository(appScope)
    val tasks: TaskRepository = if (sampleData) FakeTaskRepository() else HubTaskRepository(hub, appScope)
    val schedule: ScheduleRepository = if (sampleData) FakeScheduleRepository() else HubScheduleRepository(hub, appScope)
    val recentMeds: RecentMedsStore =
        PrefsRecentMedsStore(context.applicationContext.getSharedPreferences("health", Context.MODE_PRIVATE))
    val health: HealthRepository = if (sampleData) FakeHealthRepository() else HubHealthRepository(hub, appScope)
    val cards: CardRepository = if (sampleData) FakeCardsRepository() else HubCardsRepository(hub, appScope)
    val workspace: WorkspaceRepository = FakeWorkspaceRepository()
    val settings: SettingsRepository = FakeSettingsRepository()
    /** Speech-to-text on the phone: the picked Moonshine model, downloaded when picked. */
    val speech = SpeechModels(
        files = if (sampleData) FakeSpeechModelFiles() else MoonshineFiles(context),
        store = PrefsSelectedSpeechModel(context.applicationContext.getSharedPreferences("speech", Context.MODE_PRIVATE)),
        scope = appScope,
        network = if (sampleData) DownloadNetwork { false } else AndroidDownloadNetwork(context),
    )
    val voice: VoiceController = hubChat?.let { repo ->
        HubVoiceController(
            hub = hub,
            scope = appScope,
            chatId = repo::currentVoiceChatId,
            mode = { repo.mode.value },
            mic = AndroidMic(),
            player = AndroidSayPlayer(context.applicationContext.cacheDir),
            speech = speech,
            channel = repo::currentVoiceChannelWire,
        )
    } ?: FakeVoiceController(appScope)
    /** The mic button with no live chat: speech-to-text into the message box. */
    val dictation: DictationController =
        if (hubChat != null) OnDeviceDictation(AndroidMic(), speech, appScope) else FakeDictationController()
    val attachments: AttachmentStore = LocalAttachmentStore(context.applicationContext)

    /** The phone's own Schedule alerts; none in the on-device UI tests. */
    private val alerts: AlertScheduler? = if (sampleData) null else AlertScheduler(context.applicationContext)
    val healthConnect: HealthConnectReader? = if (sampleData) null else AndroidHealthConnectReader(context.applicationContext)
    private val healthSyncer: HealthConnectSyncer? = healthConnect?.let { reader ->
        HealthConnectSyncer(reader, hub::send)
    }

    suspend fun syncHealthConnect(): Int = healthSyncer?.syncIfPermitted() ?: 0

    init {
        speech.start()
        // Each time the Schedule changes, the alarms follow it: new items get theirs, deleted
        // ones lose theirs. Nothing changes until the hub's own list has arrived.
        alerts?.let { scheduler ->
            appScope.launch {
                combine(schedule.items, schedule.synced) { items, synced -> if (synced) items else null }
                    .conflate()
                    .collect { items -> if (items != null) scheduler.apply(planAlerts(items, LocalDateTime.now())) }
            }
        }
        if (!sampleData) {
            HealthCheckinAlerts.observeHub(hub, context.applicationContext, appScope)
            CardPopupAlerts.observeHub(hub, context.applicationContext, appScope)
            healthSyncer?.let { syncer ->
                appScope.launch {
                    hub.auth.filterIsInstance<HubAuth.SignedIn>().collect {
                        syncer.syncIfPermitted()
                    }
                }
            }
        }
    }
}
