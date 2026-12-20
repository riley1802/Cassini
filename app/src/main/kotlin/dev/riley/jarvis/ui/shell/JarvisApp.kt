package dev.riley.jarvis.ui.shell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.riley.jarvis.app.AppGraph
import dev.riley.jarvis.data.Channel
import dev.riley.jarvis.data.VoicePhase
import dev.riley.jarvis.ui.chat.AddToChatContent
import dev.riley.jarvis.ui.chat.ChatScreen
import dev.riley.jarvis.ui.chat.rememberAttachmentPickers
import dev.riley.jarvis.ui.chat.ChatViewModel
import dev.riley.jarvis.ui.components.JarvisSheet
import dev.riley.jarvis.ui.settings.MeteredDownloadDialog
import dev.riley.jarvis.ui.settings.SettingsActions
import dev.riley.jarvis.ui.settings.SpeechPickerState
import dev.riley.jarvis.ui.settings.SettingsSheetContent
import dev.riley.jarvis.ui.settings.SettingsViewModel
import dev.riley.jarvis.ui.schedule.AddScheduleContent
import dev.riley.jarvis.ui.schedule.ScheduleScreen
import dev.riley.jarvis.ui.schedule.ScheduleViewModel
import androidx.compose.ui.unit.Dp
import dev.riley.jarvis.ui.health.HealthLogButtons
import dev.riley.jarvis.ui.health.HealthScreen
import dev.riley.jarvis.ui.health.MedSheetContent
import dev.riley.jarvis.ui.health.HealthViewModel
import androidx.health.connect.client.PermissionController
import dev.riley.jarvis.ui.cards.CardsScreen
import dev.riley.jarvis.ui.cards.CardsViewModel
import dev.riley.jarvis.ui.tasks.TasksScreen
import dev.riley.jarvis.ui.tasks.TasksViewModel
import dev.riley.jarvis.ui.theme.JarvisMotion
import dev.riley.jarvis.ui.theme.JarvisTheme

/** Which sheet, if any, is over the page. Only one at a time, like the reference. */
enum class Overlay { None, Settings, AddToChat, AddSchedule, LogMed }

/**
 * The whole app: drawer underneath, the tabbed page on top, sheets above that.
 * Owns only navigation state; each screen's data comes from its ViewModel.
 */
@Composable
fun JarvisApp(
    graph: AppGraph,
    hubStatus: HubStatus? = null,
    openTab: Tab? = null,
    openCard: String? = null,
    onTabOpened: () -> Unit = {},
) {
    val chatVm = viewModel { ChatViewModel(graph.chat, graph.voice, graph.attachments, dictation = graph.dictation) }
    val healthChatVm = viewModel(key = "healthChat") {
        ChatViewModel(
            graph.chat, graph.voice, graph.attachments,
            initialChannelId = Channel.HEALTH_ID, dictation = graph.dictation,
        )
    }
    val healthVm = viewModel {
        HealthViewModel(graph.health, graph.healthConnect, graph::syncHealthConnect, graph.recentMeds)
    }
    val tasksVm = viewModel { TasksViewModel(graph.tasks) }
    val cardsVm = viewModel { CardsViewModel(graph.cards) }
    val settingsVm = viewModel { SettingsViewModel(graph.settings) }
    val scheduleVm = viewModel { ScheduleViewModel(graph.schedule) }

    var tab by rememberSaveable { mutableStateOf(Tab.Chat) }
    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    var overlay by rememberSaveable { mutableStateOf(Overlay.None) }
    val channel by chatVm.channelId.collectAsStateWithLifecycle()

    val voice by chatVm.voiceState.collectAsStateWithLifecycle()
    val settings by settingsVm.settings.collectAsStateWithLifecycle()
    val tasksBadge by tasksVm.needsAttention.collectAsStateWithLifecycle()
    val speechSelected by graph.speech.selected.collectAsStateWithLifecycle()
    val speechStatus by graph.speech.status.collectAsStateWithLifecycle()
    val speechAsking by graph.speech.asking.collectAsStateWithLifecycle()

    // A tap on "Open card" under a card-is-ready message in chat: the Cards tab, on that card.
    val openCardFromChat: (String) -> Unit = { id ->
        tab = Tab.Cards
        cardsVm.openDeepById(id)
    }

    // Opened from a Schedule alert: straight to that tab, with nothing covering it.
    LaunchedEffect(openTab, openCard) {
        if (openTab != null) {
            tab = openTab
            overlay = Overlay.None
            drawerOpen = false
            if (openTab == Tab.Cards && openCard != null) {
                cardsVm.openDeepById(openCard)
            }
            onTabOpened()
        }
    }

    Box(Modifier.fillMaxSize().background(JarvisTheme.colors.background)) {
        DrawerLayout(
            open = drawerOpen,
            onOpenChange = { drawerOpen = it },
            drawer = {
                DrawerMenu(
                    channels = graph.workspace.channels,
                    selectedChannel = channel,
                    onSelect = {
                        chatVm.selectChannel(it)
                        tab = Tab.Chat
                        drawerOpen = false
                    },
                )
            },
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(JarvisTheme.colors.background)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                TopBar(
                    onMenu = { drawerOpen = true },
                    onAvatar = { overlay = Overlay.Settings },
                    initial = settings.accountName,
                    voice = voice,
                    onToggleMute = chatVm::toggleMute,
                    onEndVoice = chatVm::endVoice,
                )
                if (hubStatus != null) HubStatusLine(hubStatus)
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        val forward = targetState.ordinal > initialState.ordinal
                        val dir = if (forward) 1 else -1
                        (slideInHorizontally(JarvisMotion.tabSwitch()) { it * dir } + fadeIn(JarvisMotion.tabSwitch())) togetherWith
                            (slideOutHorizontally(JarvisMotion.tabSwitch()) { -it * dir / 3 } + fadeOut(JarvisMotion.fadeOut()))
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth().testTag("tabContent"),
                    label = "tabs",
                ) { current ->
                    when (current) {
                        Tab.Chat -> ChatTab(
                            chatVm,
                            // Only a named channel gets a label; Everything is the default view.
                            channelName = graph.workspace.channels
                                .firstOrNull { it.id == channel && it.id != Channel.EVERYTHING_ID }?.name,
                            onOpenCard = openCardFromChat,
                        ) {
                            overlay = Overlay.AddToChat
                        }
                        Tab.Tasks -> TasksTab(tasksVm)
                        Tab.Cards -> CardsTab(cardsVm)
                        Tab.Schedule -> ScheduleTab(scheduleVm) { overlay = Overlay.AddSchedule }
                        Tab.Health -> HealthTab(
                            vm = healthVm,
                            healthChatVm = healthChatVm,
                            requiredHealthPermissions = graph.healthConnect?.requiredPermissions.orEmpty(),
                            onAddToChat = { overlay = Overlay.AddToChat },
                            onOpenCard = openCardFromChat,
                            onLogMed = {
                                healthVm.onMedSheetOpened()
                                overlay = Overlay.LogMed
                            },
                        )
                    }
                }
                BottomBar(
                    selected = tab,
                    onSelect = { tab = it },
                    tasksBadge = tasksBadge,
                )
            }
        }

        // Not on Wi-Fi and a speech model has to download: ask first.
        speechAsking?.let { model ->
            MeteredDownloadDialog(
                model = model,
                onAllow = { graph.speech.allowMeteredDownload(model) },
                onDecline = graph.speech::declineMeteredDownload,
            )
        }
        val close = { overlay = Overlay.None }
        val pickers = rememberAttachmentPickers(chatVm)
        JarvisSheet(overlay == Overlay.AddToChat, onDismiss = close, fullHeight = false, tag = "addSheet") {
            AddToChatContent(
                onCamera = { close(); pickers.camera() },
                onPhotos = { close(); pickers.photos() },
                onFiles = { close(); pickers.files() },
            )
        }
        JarvisSheet(overlay == Overlay.LogMed, onDismiss = close, fullHeight = false, tag = "medSheet") {
            val recent by healthVm.recentMeds.collectAsStateWithLifecycle()
            MedSheetContent(
                recent = recent,
                onLog = { healthVm.logMed(it); close() },
                onClose = close,
            )
        }
        JarvisSheet(overlay == Overlay.AddSchedule, onDismiss = close, fullHeight = false, tag = "addScheduleSheet") {
            AddScheduleContent(onAdd = scheduleVm::add, onClose = close)
        }
        JarvisSheet(overlay == Overlay.Settings, onDismiss = close, tag = "settingsSheet") {
            SettingsSheetContent(
                settings = settings,
                actions = SettingsActions(
                    onNotifications = settingsVm::setNotifications,
                    onBadges = settingsVm::setBadges,
                    onReadAloud = settingsVm::setReadAloud,
                    onShareLocation = settingsVm::setShareLocation,
                    onCycleSpeed = settingsVm::cycleSpeed,
                    onTool = settingsVm::setTool,
                    onSpeechModel = graph.speech::select,
                ),
                speech = SpeechPickerState(speechSelected, speechStatus),
                onDone = close,
            )
        }
    }
}

@Composable
private fun ChatTab(
    vm: ChatViewModel,
    channelName: String?,
    aboveChips: (@Composable (Dp) -> Unit)? = null,
    onOpenCard: (String) -> Unit = {},
    onAdd: () -> Unit,
) {
    val messages by vm.messages.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val voice by vm.voiceState.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val importing by vm.importing.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val loadingOlder by vm.loadingOlder.collectAsStateWithLifecycle()
    val dictating by vm.dictating.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // What to do once the mic is allowed: start a live chat turn, or start dictating.
    var afterMicAllowed by remember { mutableStateOf<(() -> Unit)?>(null) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) afterMicAllowed?.invoke() else vm.micRefused()
        afterMicAllowed = null
    }
    fun withMic(action: () -> Unit) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) action() else {
            afterMicAllowed = action
            askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val talk = {
        val phase = vm.voiceState.value.phase
        // Stopping a turn does not need the mic again. Starting one does, the first time included.
        if (phase == VoicePhase.Listening) vm.onOrb() else withMic { vm.onOrb() }
    }
    // Turning dictation off never needs the mic; turning it on does.
    val dictate = { if (dictating) vm.toggleDictation() else withMic { vm.toggleDictation() } }
    ChatScreen(
        messages = messages,
        draft = draft,
        voice = voice,
        channelName = channelName,
        pending = pending,
        importing = importing,
        error = error,
        onRemoveAttachment = vm::remove,
        onDismissError = vm::clearError,
        onDraftChange = vm::onDraftChange,
        onSend = { vm.send() },
        onAdd = onAdd,
        onStartVoice = talk,
        dictating = dictating,
        onToggleDictation = dictate,
        onToggleMute = vm::toggleMute,
        onEndVoice = vm::endVoice,
        mode = mode,
        onMode = vm::setMode,
        loadingOlder = loadingOlder,
        onLoadOlder = vm::loadOlder,
        aboveChips = aboveChips,
        onUndoChange = vm::undoChange,
        onOpenCard = onOpenCard,
    )
}

@Composable
private fun CardsTab(vm: CardsViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    CardsScreen(
        ui = ui,
        onOpenDeep = vm::openDeep,
        onArchive = vm::archive,
        onUndo = vm::undo,
        onShowArchive = vm::showArchive,
        onShowStack = vm::showStack,
        onLoadMoreArchive = vm::loadMoreArchive,
        onCloseDeep = vm::closeDeep,
        onRetryDeep = vm::retryDeep,
    )
}

@Composable
private fun TasksTab(vm: TasksViewModel) {
    val tasks by vm.visible.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val held by vm.held.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    TasksScreen(
        tasks = tasks,
        filter = filter,
        draft = draft,
        onFilter = vm::setFilter,
        onDraftChange = vm::onDraftChange,
        onAdd = { vm.addTask() },
        onToggleDone = vm::toggleDone,
        onDelete = vm::delete,
        held = held,
        onUndo = vm::undo,
        notice = notice,
    )
}

@Composable
private fun ScheduleTab(vm: ScheduleViewModel, onAdd: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val held by vm.held.collectAsStateWithLifecycle()
    ScheduleScreen(
        ui,
        onAdd = onAdd,
        notice = notice,
        onDismissNotice = vm::dismissNotice,
        onDelete = vm::delete,
        held = held,
        onUndo = vm::undo,
    )
}

@Composable
private fun HealthTab(
    vm: HealthViewModel,
    healthChatVm: ChatViewModel,
    requiredHealthPermissions: Set<String>,
    onAddToChat: () -> Unit,
    onOpenCard: (String) -> Unit,
    onLogMed: () -> Unit,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val askPermissions = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract(),
    ) { _ ->
        vm.onPermissionsResult()
    }
    HealthScreen(
        ui = ui,
        onRefresh = vm::refresh,
        onDismissNotice = vm::clearNotice,
        onConnectHealthConnect = {
            if (requiredHealthPermissions.isNotEmpty()) {
                askPermissions.launch(requiredHealthPermissions)
            }
        },
        chatContent = {
            ChatTab(
                healthChatVm,
                channelName = null,
                onOpenCard = onOpenCard,
                onAdd = onAddToChat,
                aboveChips = { room ->
                    HealthLogButtons(
                        room = room,
                        onWater = { vm.quickWater() },
                        onSnack = { vm.quickSnack() },
                        onMeal = { vm.quickMeal() },
                        onMed = onLogMed,
                    )
                },
            )
        },
    )
}

/** The hub line: a dot in the stage colour, then the words. */
@Composable
private fun HubStatusLine(status: HubStatus) {
    val c = JarvisTheme.colors
    val dot = when (status.stage) {
        HubStage.Blue -> c.statusLinkBlue
        HubStage.Rose -> c.statusLinkRose
        HubStage.Red -> c.danger
    }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 4.dp).testTag("hubNote"),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(dot, CircleShape).testTag("hubDot"))
        Spacer(Modifier.width(8.dp))
        Text(status.text, style = JarvisTheme.type.caption, color = c.textSecondary)
    }
}
