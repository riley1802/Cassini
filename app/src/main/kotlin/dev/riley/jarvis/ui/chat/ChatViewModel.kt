package dev.riley.jarvis.ui.chat

import android.net.Uri
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.riley.jarvis.data.Attachment
import dev.riley.jarvis.data.Channel
import dev.riley.jarvis.data.ChatMessage
import dev.riley.jarvis.data.ChatMode
import dev.riley.jarvis.data.ChatRepository
import dev.riley.jarvis.data.VoiceController
import dev.riley.jarvis.data.voice.DictationController
import dev.riley.jarvis.data.voice.FakeDictationController
import dev.riley.jarvis.data.VoiceState
import dev.riley.jarvis.data.attachments.AttachmentStore
import dev.riley.jarvis.data.attachments.CameraTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Chat screen state: the open channel and its messages, the draft (text plus attachments),
 * and the live voice session.
 */
class ChatViewModel(
    private val chat: ChatRepository,
    private val voice: VoiceController,
    private val store: AttachmentStore,
    initialChannelId: Long = Channel.EVERYTHING_ID,
    private val dictation: DictationController = FakeDictationController(),
) : ViewModel() {
    private val _channelId = MutableStateFlow(initialChannelId)
    /** The channel the chat screen shows and sends to. */
    val channelId: StateFlow<Long> = _channelId.asStateFlow()

    /** Messages in the open channel only. */
    val messages: StateFlow<List<ChatMessage>> =
        combine(chat.messages, _channelId) { all, id -> all.filter { it.channelId == id } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, chat.messages.value.filter { it.channelId == _channelId.value })
    val voiceState: StateFlow<VoiceState> = voice.state

    /** The mic button is on and the words he says are going into the message box. */
    val dictating: StateFlow<Boolean> = dictation.active
    private var dictationBase = ""

    /** The chat's switch (Auto, Fast, Smart, Flint). */
    val mode: StateFlow<ChatMode> = chat.mode
    fun setMode(mode: ChatMode) = chat.setMode(mode)

    private val _draft = MutableStateFlow("")
    val draft: StateFlow<String> = _draft.asStateFlow()

    private val _pending = MutableStateFlow<List<Attachment>>(emptyList())
    /** Attachments waiting in the composer, in the order they were picked. */
    val pending: StateFlow<List<Attachment>> = _pending.asStateFlow()

    private val _importing = MutableStateFlow(0)
    /** How many picks are still being copied in; the send button waits for them. */
    val importing: StateFlow<Int> = _importing.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    init {
        viewModelScope.launch {
            voice.errors.collect { _error.value = it }
        }
        viewModelScope.launch {
            dictation.errors.collect { _error.value = it }
        }
        viewModelScope.launch {
            chat.errors.collect { _error.value = it }
        }
    }

    private var cameraTarget: CameraTarget? = null

    fun selectChannel(id: Long) {
        _channelId.value = id
    }

    fun onDraftChange(text: String) {
        // Typing takes over from the microphone: it stops, and what he typed stays.
        dictation.cancel()
        _draft.value = text
    }

    val loadingOlder: StateFlow<Boolean> get() = chat.loadingOlder

    /** Scrolled past the top of what is shown: fetch the page before it. */
    fun loadOlder() = chat.loadOlder(_channelId.value)

    fun undoChange(changeId: String) = chat.undoChange(changeId)

    /** Sends text and attachments together; returns whether anything was sent. */
    fun send(): Boolean {
        dictation.cancel()
        val text = _draft.value.trim()
        val files = _pending.value
        if (text.isEmpty() && files.isEmpty()) {
            // Spaces only: nothing to send. Drop them, so the box empties and its hint comes back.
            _draft.value = ""
            return false
        }
        if (_importing.value > 0) return false
        chat.send(_channelId.value, text, attachments = files)
        _draft.value = ""
        _pending.value = emptyList()
        return true
    }

    fun addPicked(uris: List<Uri>) = addImports(uris.map { uri -> suspend { store.import(uri) } })

    /** Runs each import, adding successes to the composer in pick order of completion. */
    @VisibleForTesting
    internal fun addImports(imports: List<suspend () -> Attachment>) {
        imports.forEach { launchImport(it) }
    }

    /** Called before opening the camera; returns where the camera should save the photo. */
    fun prepareCamera(): Uri = store.newCameraTarget().also { cameraTarget = it }.uri

    fun onCameraResult(saved: Boolean) {
        val target = cameraTarget ?: return
        cameraTarget = null
        if (saved) launchImport { store.adoptCameraPhoto(target) }
        else viewModelScope.launch { target.file.delete() }
    }

    fun remove(attachment: Attachment) {
        _pending.update { list -> list.filterNot { it.id == attachment.id } }
        viewModelScope.launch { store.delete(attachment) }
    }

    fun reportError(message: String) {
        _error.value = message
    }

    fun clearError() {
        _error.value = null
    }

    private fun launchImport(block: suspend () -> Attachment) {
        _importing.update { it + 1 }
        viewModelScope.launch {
            try {
                val a = block()
                _pending.update { it + a }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = "Couldn't add that file"
            } finally {
                _importing.update { it - 1 }
            }
        }
    }

    /**
     * The mic button with no live chat: speech-to-text into the message box, on and off. In live
     * chat the same button mutes instead (see [toggleMute]), so this does nothing then.
     */
    fun toggleDictation() {
        if (dictation.active.value) {
            dictation.stop { text -> _draft.value = joinSpoken(dictationBase, text) }
            return
        }
        if (voice.state.value.active) return
        dictationBase = _draft.value
        dictation.start { text -> _draft.value = joinSpoken(dictationBase, text) }
    }

    fun startVoice() {
        dictation.cancel()
        chat.setVoiceChannel(_channelId.value)
        voice.start()
    }
    fun onOrb() {
        dictation.cancel()
        chat.setVoiceChannel(_channelId.value)
        voice.onOrb()
    }
    fun micRefused() = voice.micRefused()
    fun endVoice() = voice.end()
    fun toggleMute() = voice.toggleMute()
}

/** What was already in the box, then what he said, with one space between them. */
internal fun joinSpoken(base: String, spoken: String): String {
    val said = spoken.trim()
    if (said.isEmpty()) return base
    return if (base.isBlank()) said else base.trimEnd() + " " + said
}
