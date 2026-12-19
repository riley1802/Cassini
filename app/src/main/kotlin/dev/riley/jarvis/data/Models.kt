package dev.riley.jarvis.data

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Plain data the UI renders. No Android types, so a real backend can fill them later. */

enum class Author { User, Jarvis }

data class ChatMessage(
    val id: Long,
    /** Which [Channel] the message belongs to. Every message has one, even with a single channel. */
    val channelId: Long,
    val author: Author,
    val text: String,
    /** True when the message was spoken, shown with a small waveform mark. */
    val spoken: Boolean = false,
    val attachments: List<Attachment> = emptyList(),
    /** A reply still on its way: [text] is Flint's stage ("Loading model") until the answer starts. */
    val pending: Boolean = false,
    /** The stages this reply went through, with times, for the status line above and under it. */
    val steps: List<ReplyStep> = emptyList(),
    /** ISO dates (YYYY-MM-DD) of old items used to answer this reply, if the search tool found hits. */
    val sourceDates: List<String> = emptyList(),
    /** Changes Cassini made while answering this reply, each shown with an Undo button. */
    val changes: List<ToolChange> = emptyList(),
)

/** One change Cassini made while answering ("Added task: Buy milk"), undoable from chat. */
data class ToolChange(
    val id: String,
    val kind: String,
    val summary: String,
    val undone: Boolean = false,
    val undoPending: Boolean = false,
)

/** One stage of a reply ("Loading model"), from when the hub reported it to when the next began. */
data class ReplyStep(val label: String, val startedAt: Long, val endedAt: Long? = null)

/** The status line's words, kept out of the UI so tests can check them. */
object ReplySteps {
    /** While waiting: the current stage and how long it has run, "Loading model 4 s". */
    fun live(steps: List<ReplyStep>, now: Long): String? {
        val step = steps.lastOrNull() ?: return null
        return "${step.label} ${seconds((step.endedAt ?: now) - step.startedAt)}"
    }

    /**
     * Once answered: each stage that took at least half a second, "Loading model 15 s · Thinking 3 s".
     * Null when every stage was quicker than that, so a fast answer gets no line.
     */
    fun summary(steps: List<ReplyStep>): String? = steps
        .filter { it.endedAt != null && it.endedAt - it.startedAt >= 500 }
        .joinToString(" · ") { "${it.label} ${seconds(it.endedAt!! - it.startedAt)}" }
        .ifEmpty { null }

    /** "from Dec 3" for the oldest valid ISO date in [dates], or null when none. */
    fun sourceTag(dates: List<String>, locale: Locale = Locale.US): String? {
        val oldest = dates.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.minOrNull() ?: return null
        return "from ${oldest.format(DateTimeFormatter.ofPattern("MMM d", locale))}"
    }

    /** Caption under a finished reply: optional source date tag at the front, then stage times. */
    fun caption(steps: List<ReplyStep>, dates: List<String> = emptyList(), locale: Locale = Locale.US): String? =
        listOfNotNull(sourceTag(dates, locale), summary(steps)).joinToString(" · ").ifEmpty { null }

    /** Whole seconds, rounded, never below 1 s once shown. */
    fun seconds(ms: Long): String = "${maxOf(1L, (ms + 500) / 1000)} s"
}

/** The per-chat switch: let the router pick, or send to one model. */
enum class ChatMode(val wire: String, val label: String) {
    Auto("auto", "Auto"), Fast("fast", "Fast"), Smart("smart", "Smart"), Flint("flint", "Flint"),
}

/**
 * A photo or file the user attached. The bytes live in the app's own storage at [path], so the
 * attachment outlives the picker's temporary permission and is ready to upload once a backend exists.
 */
data class Attachment(
    val id: Long,
    val name: String,
    val mimeType: String,
    val path: String,
    val sizeBytes: Long,
) {
    val isImage: Boolean get() = mimeType.startsWith("image/")
}

/** [Todo] is one of Riley's own to-dos; the rest describe an agent's work. */
enum class TaskStatus { Todo, NeedsInput, ReadyForReview, Working, WaitingOnSomeone, Done }

data class JarvisTask(
    val id: String,
    val title: String,
    val status: TaskStatus,
    /** One-line latest note, shown after the status label. */
    val note: String? = null,
    /** Short relative age, e.g. "now", "2m", "1h"; used when [updatedAt] is unknown. */
    val age: String = "",
    val isToday: Boolean = true,
    /** Riley's own to-do, which he can delete; an agent's task can only be ticked. */
    val mine: Boolean = false,
    /** When it last changed, for the age shown on the row. */
    val updatedAt: java.time.Instant? = null,
)

data class Template(val id: Long, val title: String, val subtitle: String)

enum class ArtifactKind { Document, Diagram }

data class Artifact(
    val id: Long,
    val title: String,
    val kind: ArtifactKind,
    val age: String,
    val previewHeadline: String,
    val previewLines: List<String>,
)

/**
 * A separate conversation. The app is built for many; for now only [Everything] exists
 * (Riley, Dec 1: "build it for multiple channels, but for now, I only want an everything channel").
 */
data class Channel(val id: Long, val name: String) {
    companion object {
        const val EVERYTHING_ID = 1L
        const val HEALTH_ID = 2L
        val Everything = Channel(EVERYTHING_ID, "Everything")
        val Health = Channel(HEALTH_ID, "Health")

        fun wireName(id: Long): String = if (id == HEALTH_ID) "health" else "everything"
        fun idForWire(wire: String?): Long = if (wire == "health") HEALTH_ID else EVERYTHING_ID
    }
}

enum class VoicePhase { Idle, Listening, Thinking, Speaking }

data class VoiceState(
    val active: Boolean = false,
    val muted: Boolean = false,
    val phase: VoicePhase = VoicePhase.Idle,
    /** When the turn started, on the [monotonicMillis] clock; drives the call timer. */
    val startedAtMs: Long = 0L,
    /** 0 to 1, how loud the mic is right now. The orb follows this while listening. */
    val level: Float = 0f,
    /** Live words from speech-to-text. They can change until the turn ends. */
    val partial: String? = null,
    /** He refused the microphone. One line stays up until a later tap is allowed. */
    val micOff: Boolean = false,
)

/** A clock that only moves forward (unaffected by the user changing the time), in milliseconds. */
fun monotonicMillis(): Long = System.nanoTime() / 1_000_000

/** The tools Flint can use. Each has an on/off switch in Settings. */
enum class FlintTool(val label: String, val description: String) {
    WebSearch("Web search", "Look things up online."),
    FilesAndNotes("Files and notes", "Read and write your files and notes."),
    HomelabControl("Homelab control", "Check and run things on your homelab."),
    Email("Email search and read", "Search your email and read messages."),
}

enum class SpeechSpeed(val label: String) { Slow("Slow"), Normal("Normal"), Fast("Fast") }

data class JarvisSettings(
    val accountName: String = "Riley",
    val devicesConnected: Int = 3,
    val notificationsOn: Boolean = true,
    val badgesOn: Boolean = false,
    val quietHours: String = "1 AM to 9 AM",
    val voice: String = "Jarvis",
    val speed: SpeechSpeed = SpeechSpeed.Normal,
    val speechLanguage: String = "English",
    val readRepliesAloud: Boolean = false,
    val shareLocation: Boolean = false,
    /** Which of Flint's tools are switched on. A tool missing from the map counts as on. */
    val tools: Map<FlintTool, Boolean> = FlintTool.entries.associateWith { true },
) {
    fun isToolOn(tool: FlintTool): Boolean = tools[tool] ?: true
}

/** What kind of thing sits on the schedule. Decides its icon and the first words of its detail line. */
enum class ScheduleKind(val label: String) {
    /** Something the system runs by itself, such as a model switch on Minty. */
    AutomaticRun("Automatic run"),
    /** A time set aside to go over something together. */
    Session("Planned session"),
    /** A due date; it has no time of day. */
    DueDate("Due date"),
    Reminder("Reminder"),
    /** A health plan item (meal, water, rest) synced from the Health tab. */
    Health("Health"),
}

/** What kind of entry sits in the Health log or day plan. */
enum class HealthEntryKind(val wire: String, val label: String) {
    Meal("meal", "Meal"),
    Snack("snack", "Snack"),
    Water("water", "Water"),
    Med("med", "Medication"),
    Sleep("sleep", "Sleep"),
    Note("note", "Note"),
    Steps("steps", "Steps"),
    HeartRate("heart_rate", "Heart rate"),
    ;

    companion object {
        fun fromWire(wire: String): HealthEntryKind =
            entries.firstOrNull { it.wire == wire } ?: Note
    }
}

enum class HealthPlanStatus(val wire: String) {
    Planned("planned"),
    Done("done"),
    Skipped("skipped"),
    ;

    companion object {
        fun fromWire(wire: String): HealthPlanStatus =
            entries.firstOrNull { it.wire == wire } ?: Planned
    }
}

data class HealthLogItem(
    val id: String,
    val kind: HealthEntryKind,
    val title: String,
    val detail: String? = null,
    val value: Double? = null,
    val unit: String? = null,
    val date: java.time.LocalDate,
    val time: java.time.LocalTime? = null,
    val source: String = "chat",
    val pending: Boolean = false,
)

data class HealthPlanEntry(
    val id: String,
    val kind: HealthEntryKind,
    val title: String,
    val detail: String? = null,
    val date: java.time.LocalDate,
    val time: java.time.LocalTime? = null,
    val status: HealthPlanStatus = HealthPlanStatus.Planned,
    val madeBy: String = "dreaming",
    val scheduleItemId: String? = null,
)

data class HealthCheckinItem(
    val id: String,
    val kind: HealthEntryKind,
    val title: String,
    val body: String,
    val sentAt: String,
    val acked: Boolean = false,
)

/** Computed Health Connect summary; fields stay null unless real readings exist. */
data class HealthStats(
    val steps: Long? = null,
    val sleepLabel: String? = null,
    val heartRateLabel: String? = null,
) {
    val hasAny: Boolean get() = steps != null || sleepLabel != null || heartRateLabel != null
}

/**
 * One item on the Schedule tab. [time] is null for an all-day item, such as a due date.
 * Times are local wall-clock times; the hub will send them in Riley's time zone.
 */
data class ScheduledItem(
    val id: String,
    val title: String,
    val kind: ScheduleKind,
    val date: java.time.LocalDate,
    val time: java.time.LocalTime? = null,
    /** Words after the kind, such as "on Minty" or "yours". */
    val detail: String? = null,
) {
    val isAllDay: Boolean get() = time == null
    /** When a timed item starts. An all-day item has no start time. */
    val startsAt: java.time.LocalDateTime? get() = time?.let { date.atTime(it) }
    /** Anything added by Riley or an agent can be swiped away; the desktop's timer runs can't. */
    val deletable: Boolean get() = kind != ScheduleKind.AutomaticRun
}

data class CardSource(
    val title: String,
    val url: String,
    val feed: String,
    val published: String?,
)

/** One hourly card from the hub. */
data class CassiniCard(
    val id: String,
    val day: String,
    val slotHour: Int,
    val slotLabel: String,
    val topic: String,
    val status: String,
    val title: String,
    val summary: String,
    val sources: List<CardSource>,
    val createdAt: String,
    val archivedAt: String? = null,
) {
    val slotDisplay: String
        get() {
            val topicLabel = when (topic) {
                "U.S. news" -> "U.S. news"
                "Cassini picks" -> "Cassini picks"
                else -> topic.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
            return "$slotLabel - $topicLabel"
        }
}
