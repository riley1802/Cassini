package dev.riley.jarvis.data.hub

import android.content.SharedPreferences
import dev.riley.jarvis.data.Attachment
import dev.riley.jarvis.data.Author
import dev.riley.jarvis.data.Channel
import dev.riley.jarvis.data.ChatMessage
import dev.riley.jarvis.data.ChatMode
import dev.riley.jarvis.data.ChatRepository
import dev.riley.jarvis.data.ReplyStep
import dev.riley.jarvis.data.ToolChange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/** Where each channel's hub chat id is kept between launches (it isn't secret). */
interface ChatIdStore {
    fun load(): String?
    fun save(chatId: String)
    fun load(channelId: Long): String? = if (channelId == Channel.EVERYTHING_ID) load() else null
    fun save(channelId: Long, chatId: String) {
        if (channelId == Channel.EVERYTHING_ID) save(chatId)
    }
}

class PrefsChatIdStore(private val prefs: SharedPreferences) : ChatIdStore {
    override fun load(): String? = prefs.getString(KEY, null)
    override fun save(chatId: String) = prefs.edit().putString(KEY, chatId).apply()
    override fun load(channelId: Long): String? =
        if (channelId == Channel.EVERYTHING_ID) load() else prefs.getString("${KEY}_$channelId", null)
    override fun save(channelId: Long, chatId: String) {
        val k = if (channelId == Channel.EVERYTHING_ID) KEY else "${KEY}_$channelId"
        prefs.edit().putString(k, chatId).apply()
    }
    private companion object { const val KEY = "hub_chat_id" }
}

/**
 * The chat, talking to the hub. Riley's message shows at once; Flint's answer appears under it
 * as a pending bubble that shows each stage the hub reports, then fills in as the answer streams.
 *
 * The screen starts empty each launch; scrolling up asks the hub for older messages a page at a
 * time ([loadOlder]). Every channel goes to one hub chat for now, as there is only the Everything
 * channel.
 */
class HubChatRepository(
    frames: Flow<HubIn>,
    private val sendChat: (HubOut.ChatSend) -> Unit,
    private val chatIds: ChatIdStore,
    private val scope: CoroutineScope,
    /** Milliseconds, for the stages' timings; tests pass their own clock. */
    private val now: () -> Long = System::currentTimeMillis,
    /** Asks the hub for a page of older messages; false when the socket is down. */
    private val requestHistory: (HubOut.ChatHistory) -> Boolean = { false },
    /** Sends a direct frame such as [HubOut.ToolUndo]; false when the socket is down. */
    private val sendOut: (HubOut) -> Boolean = { false },
) : ChatRepository {
    constructor(hub: HubClient, chatIds: ChatIdStore, scope: CoroutineScope) :
        this(hub.frames, hub::sendChat, chatIds, scope, requestHistory = hub::requestHistory, sendOut = hub::send)

    private val ids = AtomicLong(0)
    private val state = MutableStateFlow<List<ChatMessage>>(emptyList())
    override val messages: StateFlow<List<ChatMessage>> = state.asStateFlow()

    private val _mode = MutableStateFlow(ChatMode.Auto)
    override val mode: StateFlow<ChatMode> = _mode.asStateFlow()

    private val _loadingOlder = MutableStateFlow(false)
    override val loadingOlder: StateFlow<Boolean> = _loadingOlder.asStateFlow()
    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 16)
    override val errors: Flow<String> = _errors.asSharedFlow()
    private data class HistoryState(
        var cursor: String? = null,
        var done: Boolean = false,
        var asked: Int = 0,
    )

    private val historyByChannel = HashMap<Long, HistoryState>()
    /** Hub ids of every message already on screen, so a history page never shows one twice. */
    private val shownIds = HashSet<String>()

    private val lock = Any()
    private val chatIdByChannel = HashMap<Long, String>().apply {
        chatIds.load(Channel.EVERYTHING_ID)?.let { put(Channel.EVERYTHING_ID, it) }
        chatIds.load(Channel.HEALTH_ID)?.let { put(Channel.HEALTH_ID, it) }
    }
    private var activeChannel = Channel.EVERYTHING_ID
    private var voiceChannelId = Channel.EVERYTHING_ID

    /** The hub chat the next voice turn should join, if one already exists. */
    fun currentChatId(channelId: Long = Channel.EVERYTHING_ID): String? = synchronized(lock) { chatIdByChannel[channelId] }
    fun currentVoiceChatId(): String? = synchronized(lock) { chatIdByChannel[voiceChannelId] }
    fun currentVoiceChannelWire(): String? = synchronized(lock) {
        if (voiceChannelId == Channel.HEALTH_ID) "health" else null
    }
    override fun setVoiceChannel(channelId: Long) {
        synchronized(lock) {
            voiceChannelId = channelId
            activeChannel = channelId
        }
    }
    /** Riley's messages by client id, so an ack can tie the hub's message id to the bubble. */
    private val byClientId = HashMap<String, Long>()
    /** The channel each of Riley's hub message ids was sent from. */
    private val channelOf = HashMap<String, Long>()
    /** The pending or finished reply bubble for each of Riley's hub message ids. */
    private val replyFor = HashMap<String, Long>()
    private var toldAboutFiles = false

    init {
        scope.launch { frames.collect(::onFrame) }
    }

    override fun setMode(mode: ChatMode) { _mode.value = mode }

    override fun loadOlder() = loadOlder(Channel.EVERYTHING_ID)

    override fun loadOlder(channelId: Long) {
        val wireChannel = if (channelId == Channel.HEALTH_ID) "health" else null
        val (request, asked) = synchronized(lock) {
            val h = historyByChannel.getOrPut(channelId) { HistoryState() }
            if (_loadingOlder.value || h.done) return
            _loadingOlder.value = true
            h.asked += 1
            HubOut.ChatHistory(h.cursor, HISTORY_PAGE, wireChannel) to h.asked
        }
        if (!requestHistory(request)) {
            synchronized(lock) { _loadingOlder.value = false }
            return
        }
        // A reply lost with a dropped socket must not leave the spinner up for good.
        scope.launch {
            delay(HISTORY_WAIT_MS)
            synchronized(lock) {
                if (historyByChannel[channelId]?.asked == asked) _loadingOlder.value = false
            }
        }
    }

    override fun send(channelId: Long, text: String, spoken: Boolean, attachments: List<Attachment>) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() && attachments.isEmpty()) return
        val clientId = UUID.randomUUID().toString()
        val out = synchronized(lock) {
            activeChannel = channelId
            val local = ids.incrementAndGet()
            byClientId[clientId] = local
            add(ChatMessage(local, channelId, Author.User, trimmed, spoken, attachments))
            if (attachments.isNotEmpty() && !toldAboutFiles) {
                toldAboutFiles = true
                note(channelId, "Photos and files stay on the phone for now; only the text goes to the hub.")
            }
            if (trimmed.isEmpty()) return
            val wireChannel = if (channelId == Channel.HEALTH_ID) "health" else null
            HubOut.ChatSend(clientId, trimmed, chatIdByChannel[channelId], _mode.value, wireChannel)
        }
        sendChat(out)
    }

    override fun undoChange(changeId: String) {
        val sentOk = synchronized(lock) {
            val found = state.value.any { msg -> msg.changes.any { it.id == changeId && !it.undone && !it.undoPending } }
            if (!found) return
            updateChange(changeId) { it.copy(undoPending = true) }
            sendOut(HubOut.ToolUndo(changeId))
        }
        if (!sentOk) {
            synchronized(lock) { updateChange(changeId) { it.copy(undoPending = false) } }
            _errors.tryEmit(HubTaskRepository.OFFLINE)
        }
    }

    private fun updateChange(changeId: String, change: (ToolChange) -> ToolChange) {
        state.update { all ->
            all.map { msg ->
                if (msg.changes.none { it.id == changeId }) msg
                else msg.copy(changes = msg.changes.map { if (it.id == changeId) change(it) else it })
            }
        }
    }

    private fun onFrame(frame: HubIn) {
        synchronized(lock) { onFrameLocked(frame) }
    }

    private fun onFrameLocked(frame: HubIn) {
        when (frame) {
            is HubIn.ChatHistory -> {
                val frameChannel = Channel.idForWire(frame.channel)
                val h = historyByChannel.getOrPut(frameChannel) { HistoryState() }
                h.cursor = frame.next
                h.done = frame.next == null
                val older = frame.messages.filter { shownIds.add(it.id) }.map {
                    val author = if (it.author == "riley") Author.User else Author.Jarvis
                    ChatMessage(ids.incrementAndGet(), frameChannel, author, it.text, cardId = it.cardId)
                }
                if (older.isNotEmpty()) state.update { older + it }
                _loadingOlder.value = false
            }
            is HubIn.Error -> {
                if (frame.forType == "chat.history") _loadingOlder.value = false
                if (frame.forType == "tool.undo") {
                    frame.id?.let { cid -> updateChange(cid) { it.copy(undoPending = false) } }
                    frame.text?.let { _errors.tryEmit(it) }
                }
            }
            is HubIn.ChatAck -> {
                shownIds += frame.messageId
                val frameChannel = Channel.idForWire(frame.channel)
                if (chatIdByChannel[frameChannel] != frame.chatId) {
                    chatIdByChannel[frameChannel] = frame.chatId
                    chatIds.save(frameChannel, frame.chatId)
                }
                val local = byClientId[frame.clientId] ?: return
                val channel = state.value.firstOrNull { it.id == local }?.channelId ?: frameChannel
                channelOf[frame.messageId] = channel
                if (frame.route == "phone" && !frame.duplicate) {
                    note(
                        channel,
                        "The router sent this one to the phone's own model, which isn't in the app yet, " +
                            "so it has no answer. Set this chat to Flint to send everything there.",
                    )
                }
            }
            is HubIn.ChatMessage -> {
                // Sent from another device on the same hub chat/channel.
                val frameChannel = Channel.idForWire(frame.channel)
                val knownChat = chatIdByChannel[frameChannel]
                if (knownChat != null && frame.chatId != knownChat) return
                if (knownChat == null && frame.chatId.isNotEmpty()) {
                    chatIdByChannel[frameChannel] = frame.chatId
                    chatIds.save(frameChannel, frame.chatId)
                }
                shownIds += frame.messageId
                channelOf[frame.messageId] = frameChannel
                add(ChatMessage(ids.incrementAndGet(), frameChannel, Author.User, frame.text))
            }
            is HubIn.FlintStage -> {
                val channel = channelOf[frame.messageId] ?: Channel.idForWire(frame.channel)
                val t = now()
                if (frame.stage == "writing") {
                    upsertReply(frame.messageId, channel) { it.copy(steps = closeSteps(it.steps, t)) }
                    return
                }
                val label = stageLabel(frame.stage, frame.position)
                upsertReply(frame.messageId, channel) {
                    it.copy(text = label, pending = true, steps = closeSteps(it.steps, t) + ReplyStep(label, t))
                }
            }
            is HubIn.ChatDelta -> {
                val channel = channelOf[frame.messageId] ?: Channel.idForWire(frame.channel)
                upsertReply(frame.messageId, channel) {
                    it.copy(
                        text = if (it.pending) frame.text else it.text + frame.text,
                        pending = false,
                        steps = closeSteps(it.steps, now()),
                    )
                }
            }
            is HubIn.ChatReply -> {
                val isNew = shownIds.add(frame.messageId)
                val frameChannel = Channel.idForWire(frame.channel)
                if (chatIdByChannel[frameChannel] == null && frame.chatId.isNotEmpty()) {
                    chatIdByChannel[frameChannel] = frame.chatId
                    chatIds.save(frameChannel, frame.chatId)
                }
                val replyTo = frame.replyTo
                val targetChannel = if (replyTo != null) channelOf[replyTo] else null
                val mappedChanges = frame.changes.map { c -> ToolChange(c.id, c.kind, c.summary, c.undone) }
                if (replyTo != null && targetChannel != null) {
                    upsertReply(replyTo, targetChannel) {
                        it.copy(
                            text = frame.text,
                            pending = false,
                            steps = closeSteps(it.steps, now()),
                            sourceDates = frame.dates,
                            changes = mappedChanges,
                            cardId = frame.cardId,
                        )
                    }
                } else if (isNew) {
                    add(
                        ChatMessage(
                            id = ids.incrementAndGet(),
                            channelId = targetChannel ?: frameChannel,
                            author = Author.Jarvis,
                            text = frame.text,
                            sourceDates = frame.dates,
                            changes = mappedChanges,
                            cardId = frame.cardId,
                        ),
                    )
                }
            }
            is HubIn.ToolUndone -> updateChange(frame.id) { it.copy(undone = true, undoPending = false) }
            is HubIn.VoiceFinal -> {
                if (frame.text.isBlank()) return
                val local = ids.incrementAndGet()
                byClientId[frame.clientId] = local
                add(ChatMessage(local, activeChannel, Author.User, frame.text, spoken = true))
            }
            is HubIn.ChatError -> {
                val channel = frame.messageId?.let { channelOf[it] }
                    ?: frame.clientId?.let { cid -> byClientId[cid]?.let { id -> state.value.firstOrNull { it.id == id }?.channelId } }
                    ?: return
                val mid = frame.messageId
                if (mid != null && replyFor.containsKey(mid)) {
                    upsertReply(mid, channel) { it.copy(text = frame.text, pending = false, steps = closeSteps(it.steps, now())) }
                } else {
                    note(channel, frame.text)
                }
            }
            else -> Unit
        }
    }

    private fun upsertReply(riley: String, channel: Long, change: (ChatMessage) -> ChatMessage) {
        val existing = replyFor[riley]
        if (existing == null) {
            val id = ids.incrementAndGet()
            replyFor[riley] = id
            add(change(ChatMessage(id, channel, Author.Jarvis, "", pending = true)))
        } else {
            state.update { all -> all.map { if (it.id == existing) change(it) else it } }
        }
    }

    private fun note(channel: Long, text: String) = add(ChatMessage(ids.incrementAndGet(), channel, Author.Jarvis, text))

    private fun add(message: ChatMessage) = state.update { it + message }

    companion object {
        /** Messages asked for per page of scroll-up history. */
        const val HISTORY_PAGE = 30
        /** How long to wait for a page before giving up on it (the socket may have dropped). */
        const val HISTORY_WAIT_MS = 15_000L

        /** Ends the stage still running, if any, at [t]. */
        fun closeSteps(steps: List<ReplyStep>, t: Long): List<ReplyStep> {
            val last = steps.lastOrNull() ?: return steps
            return if (last.endedAt != null) steps else steps.dropLast(1) + last.copy(endedAt = t)
        }

        /** Each stage as PROTOCOL.md says to show it. */
        fun stageLabel(stage: String, position: Int?): String = when (stage) {
            "queued" -> if (position == null || position <= 1) "Queued, you're next" else "Queued, ${position - 1} ahead of you"
            "starting" -> "Starting"
            "server_up" -> "Server up"
            "loading" -> "Loading model"
            "ready" -> "Ready"
            "thinking" -> "Thinking"
            "searching" -> "Searching old messages"
            else -> stage.replace('_', ' ').replaceFirstChar { it.uppercase() }
        }
    }
}
