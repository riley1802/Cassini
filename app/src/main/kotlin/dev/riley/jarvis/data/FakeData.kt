package dev.riley.jarvis.data

import dev.riley.jarvis.data.voice.SpeechModel
import dev.riley.jarvis.data.voice.SpeechModelFiles
import dev.riley.jarvis.data.voice.SpeechToText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/** Stand-in content so every screen has something real-looking to draw. */

private val ids = AtomicLong(1_000)

class FakeChatRepository(private val scope: CoroutineScope) : ChatRepository {
    private val state = MutableStateFlow(
        listOf(
            ChatMessage(1, Channel.EVERYTHING_ID, Author.User, "Hey Jarvis, what's still open on the desktop?", spoken = true),
            ChatMessage(
                2, Channel.EVERYTHING_ID, Author.Jarvis,
                "Three things. The router build is running, the voice samples are waiting on you, " +
                    "and the PIA fix is waiting on campus IT.",
                spoken = true,
            ),
            ChatMessage(3, Channel.EVERYTHING_ID, Author.User, "Okay. Remind me about the voice samples after class.", spoken = true),
            ChatMessage(4, Channel.EVERYTHING_ID, Author.Jarvis, "Done. I'll nudge you at 3:15 when your class lets out.", spoken = true),
        ),
    )
    override val messages: StateFlow<List<ChatMessage>> = state.asStateFlow()

    private val _mode = MutableStateFlow(ChatMode.Auto)
    override val mode: StateFlow<ChatMode> = _mode.asStateFlow()
    override fun setMode(mode: ChatMode) { _mode.value = mode }

    override fun send(channelId: Long, text: String, spoken: Boolean, attachments: List<Attachment>) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() && attachments.isEmpty()) return
        state.update { it + ChatMessage(ids.incrementAndGet(), channelId, Author.User, trimmed, spoken, attachments) }
        // Fake reply so the bubble animation can be seen.
        scope.launch {
            delay(900)
            state.update {
                it + ChatMessage(ids.incrementAndGet(), channelId, Author.Jarvis, "Got it. (This is placeholder data, no model is connected yet.)", spoken)
            }
        }
    }
}

class FakeTaskRepository : TaskRepository {
    private val state = MutableStateFlow(
        listOf(
            JarvisTask("1", "Pick ASR and vision models for the desktop", TaskStatus.NeedsInput, "Your call: Fluid or Nemotron for speech", "now"),
            JarvisTask("2", "Auto-deploy the desktop from GitHub", TaskStatus.ReadyForReview, "Pushing to main now runs the checks", "1h"),
            JarvisTask("3", "Build the phone-or-Flint router", TaskStatus.Working, "Writing example messages for each route", "2m"),
            JarvisTask("4", "Pick and set up Jarvis's voice", TaskStatus.NeedsInput, null, "15m"),
            JarvisTask("5", "Fix the failed VPN service on the desktop", TaskStatus.WaitingOnSomeone, "Waiting on campus IT", "4h"),
            JarvisTask("8", "Pick up a USB-C cable", TaskStatus.Todo, null, "3h", mine = true),
            JarvisTask("6", "Restructure the Nix config for statix", TaskStatus.Working, "Due Wednesday", "1d", isToday = false),
            JarvisTask("7", "Export the Ledger Rush save", TaskStatus.Done, null, "3d", isToday = false, mine = true),
        ),
    )
    override val tasks: StateFlow<List<JarvisTask>> = state.asStateFlow()
    override val notice: StateFlow<String?> = MutableStateFlow(null)
    /** What each ticked task was before, so un-ticking puts it back. */
    private val before = HashMap<String, TaskStatus>()

    override fun add(title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        val task = JarvisTask(ids.incrementAndGet().toString(), trimmed, TaskStatus.Todo, null, "now", mine = true)
        state.update { listOf(task) + it }
    }

    override fun setDone(id: String, done: Boolean) = state.update { list ->
        list.map { t ->
            when {
                t.id != id -> t
                done && t.status != TaskStatus.Done -> { before[id] = t.status; t.copy(status = TaskStatus.Done) }
                !done && t.status == TaskStatus.Done -> t.copy(status = before.remove(id) ?: TaskStatus.Todo)
                else -> t
            }
        }
    }

    override fun delete(id: String) = state.update { list -> list.filterNot { it.id == id && it.mine } }
}

class FakeWorkspaceRepository : WorkspaceRepository {
    override val templates = listOf(
        Template(1, "Daily todo", "Today's list, refreshed every morning"),
        Template(2, "Homelab check", "What's up, down or failing on the desktop"),
        Template(3, "Class prep", "Readings and due dates for the week"),
    )
    override val artifacts = listOf(
        Artifact(
            1, "Homelab Map", ArtifactKind.Diagram, "yesterday",
            "Homelab map", listOf("Your planned layout, as services in folders.", "media · infra · dev"),
        ),
        Artifact(
            2, "Jarvis voice pipeline plan", ArtifactKind.Document, "2 wk ago",
            "Jarvis voice pipeline", listOf("Phone mic to router to Flint.", "Dec 1, 2026"),
        ),
    )
    override val channels = listOf(Channel.Everything)
}

class FakeSettingsRepository : SettingsRepository {
    private val state = MutableStateFlow(JarvisSettings())
    override val settings: StateFlow<JarvisSettings> = state.asStateFlow()
    override fun update(change: (JarvisSettings) -> JarvisSettings) = state.update(change)
}

/** Cycles through listening / thinking / speaking so the orb has something to show. */
class FakeVoiceController(private val scope: CoroutineScope) : VoiceController {
    private val mutable = MutableStateFlow(
        VoiceState(active = true, phase = VoicePhase.Listening, startedAtMs = monotonicMillis()),
    )
    override val state: StateFlow<VoiceState> = mutable.asStateFlow()

    init {
        scope.launch {
            val cycle = listOf(VoicePhase.Listening to 3500L, VoicePhase.Thinking to 1800L, VoicePhase.Speaking to 4200L)
            while (true) {
                for ((phase, ms) in cycle) {
                    mutable.update { it.copy(phase = phase) }
                    delay(ms)
                }
            }
        }
    }

    override fun start() = mutable.update {
        if (it.active) it else it.copy(active = true, muted = false, startedAtMs = monotonicMillis())
    }
    override fun end() = mutable.update { it.copy(active = false, muted = false) }
    override fun toggleMute() = mutable.update { it.copy(muted = !it.muted) }
}

/**
 * Sample schedule, placed relative to today so the screen never shows only old items.
 * [today] is a parameter so tests can pin the date.
 */
class FakeScheduleRepository(today: java.time.LocalDate = java.time.LocalDate.now()) : ScheduleRepository {
    private val state = MutableStateFlow(
        listOf(
            ScheduledItem(
                "1", "Switch Flint to the faster server", ScheduleKind.AutomaticRun,
                today, java.time.LocalTime.of(17, 0), "on Minty",
            ),
            ScheduledItem("2", "Go over the Cassini plan", ScheduleKind.Session, today, java.time.LocalTime.of(22, 0), "you and me"),
            ScheduledItem("3", "Approve the backend plan", ScheduleKind.DueDate, today.plusDays(1)),
            ScheduledItem("4", "Statix restructure", ScheduleKind.DueDate, today.plusDays(1), detail = "yours"),
            ScheduledItem("5", "Morning brief", ScheduleKind.Reminder, today.plusDays(2), java.time.LocalTime.of(9, 0)),
            ScheduledItem("6", "Set up the PIA VPN", ScheduleKind.DueDate, today.plusDays(3)),
        ),
    )
    override val items: StateFlow<List<ScheduledItem>> = state.asStateFlow()
    override val notice: StateFlow<String?> = MutableStateFlow<String?>(null).asStateFlow()
    override val synced: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()
    private var nextId = 7

    override fun add(title: String, kind: ScheduleKind, date: java.time.LocalDate, time: java.time.LocalTime?) {
        val trimmed = title.trim()
        if (trimmed.isEmpty() || kind == ScheduleKind.AutomaticRun) return
        val at = if (kind == ScheduleKind.DueDate) null else time
        state.value = state.value + ScheduledItem((nextId++).toString(), trimmed, kind, date, at)
    }

    override fun delete(id: String) {
        state.value = state.value.filterNot { it.id == id && it.kind != ScheduleKind.AutomaticRun }
    }
}

class FakeHealthRepository(
    today: java.time.LocalDate = java.time.LocalDate.now(),
) : HealthRepository {
    private val _date = MutableStateFlow(today)
    override val date: StateFlow<java.time.LocalDate> = _date.asStateFlow()

    private val _plan = MutableStateFlow(
        listOf(
            HealthPlanEntry(
                id = "hp-1",
                kind = HealthEntryKind.Meal,
                title = "Lunch",
                detail = "Protein + complex carbs",
                date = today,
                time = java.time.LocalTime.of(12, 30),
                status = HealthPlanStatus.Planned,
                madeBy = "dreaming",
                scheduleItemId = "hs-1",
            ),
            HealthPlanEntry(
                id = "hp-2",
                kind = HealthEntryKind.Water,
                title = "Water",
                detail = "16 oz bottle",
                date = today,
                time = java.time.LocalTime.of(15, 0),
                status = HealthPlanStatus.Planned,
                madeBy = "dreaming",
                scheduleItemId = "hs-2",
            ),
            HealthPlanEntry(
                id = "hp-3",
                kind = HealthEntryKind.Meal,
                title = "Dinner",
                date = today,
                time = java.time.LocalTime.of(18, 30),
                status = HealthPlanStatus.Planned,
                madeBy = "dreaming",
                scheduleItemId = "hs-3",
            ),
        ),
    )
    override val plan: StateFlow<List<HealthPlanEntry>> = _plan.asStateFlow()

    private val _logs = MutableStateFlow(
        listOf(
            HealthLogItem(
                id = "hl-1",
                kind = HealthEntryKind.Meal,
                title = "Breakfast",
                detail = "Eggs & oats",
                date = today,
                time = java.time.LocalTime.of(8, 15),
                source = "button",
            ),
            HealthLogItem(
                id = "hl-2",
                kind = HealthEntryKind.Steps,
                title = "4,820 steps",
                value = 4820.0,
                unit = "steps",
                date = today,
                source = "health_connect",
            ),
        ),
    )
    override val logs: StateFlow<List<HealthLogItem>> = _logs.asStateFlow()
    override val synced: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    override val notice: StateFlow<String?> = _notice.asStateFlow()
    override val recentMeds: StateFlow<List<String>> = MutableStateFlow<List<String>>(emptyList()).asStateFlow()

    override fun refresh(date: java.time.LocalDate?) {
        if (date != null) _date.value = date
    }

    override fun quickLog(
        kind: HealthEntryKind,
        title: String,
        detail: String?,
        value: Double?,
        unit: String?,
    ) {
        val now = java.time.LocalTime.now().withSecond(0).withNano(0)
        val entry = HealthLogItem(
            id = "hl-${ids.incrementAndGet()}",
            kind = kind,
            title = title,
            detail = detail,
            value = value,
            unit = unit,
            date = _date.value,
            time = now,
            source = "button",
        )
        _logs.update { it + entry }
    }

    override fun clearNotice() {
        _notice.value = null
    }
}

/** On-device UI tests: every speech model is already "downloaded", and nothing is recognized. */
class FakeSpeechModelFiles : SpeechModelFiles {
    override fun isPresent(model: SpeechModel) = true
    override fun download(model: SpeechModel, onProgress: (Float) -> Unit) = onProgress(1f)
    override fun load(model: SpeechModel): SpeechToText = object : SpeechToText {
        override fun begin(onPartial: (String) -> Unit) {}
        override fun feed(samples: ShortArray) {}
        override fun finish() = ""
        override fun transcribeRecording(samples: ShortArray) = ""
        override fun cancel() {}
        override fun close() {}
    }
}
