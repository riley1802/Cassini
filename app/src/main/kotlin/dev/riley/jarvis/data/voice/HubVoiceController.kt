package dev.riley.jarvis.data.voice

import android.util.Log
import dev.riley.jarvis.data.ChatMode
import dev.riley.jarvis.data.VoiceController
import dev.riley.jarvis.data.VoicePhase
import dev.riley.jarvis.data.VoiceState
import dev.riley.jarvis.data.hub.HubAuth
import dev.riley.jarvis.data.hub.HubClient
import dev.riley.jarvis.data.hub.HubIn
import dev.riley.jarvis.data.hub.HubLink
import dev.riley.jarvis.data.hub.HubOut
import dev.riley.jarvis.data.monotonicMillis
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Tap to talk. The orb starts a turn and the mic's speech goes to the phone's own speech-to-text
 * (Moonshine, see [SpeechModels]), which shows the words as they come. 3 s of quiet (or another tap)
 * ends the turn; the final text goes to the hub as `voice.text`, and the hub answers and speaks the
 * reply back. No audio leaves the phone. If the hub can't be reached when the turn ends, the text
 * waits until the app is signed in again.
 */
class HubVoiceController(
    private val hub: HubClient,
    private val scope: CoroutineScope,
    private val chatId: () -> String?,
    private val mode: () -> ChatMode,
    private val mic: MicCapture,
    private val player: SayPlayer,
    private val speech: SpeechModels,
    private val work: CoroutineDispatcher = Dispatchers.Default,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val channel: () -> String? = { null },
) : VoiceController {
    private val _state = MutableStateFlow(VoiceState())
    override val state: StateFlow<VoiceState> = _state.asStateFlow()

    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 8)
    override val errors: SharedFlow<String> = _errors.asSharedFlow()

    private val silence = SilenceWatch()
    private val queue = SayQueue()
    private var clientId: String? = null
    private var userMessageId: String? = null
    private var recognizer: SpeechToText? = null
    @Volatile private var pendingText: String? = null
    private var playing = false
    @Volatile private var listening = false

    init {
        scope.launch { hub.frames.collect(::onFrame) }
        scope.launch {
            hub.link.collect { link -> if (link is HubLink.Online) trySendText() }
        }
        scope.launch {
            hub.auth.collect { if (it is HubAuth.SignedIn) trySendText() }
        }
    }

    override fun start() = onOrb()

    override fun onOrb() {
        when (_state.value.phase) {
            VoicePhase.Listening -> endListening()
            VoicePhase.Speaking, VoicePhase.Thinking -> {
                stopPlayback()
                hub.send(HubOut.VoiceHush)
                startTurn()
            }
            VoicePhase.Idle -> startTurn()
        }
    }

    override fun end() {
        when (_state.value.phase) {
            VoicePhase.Listening -> endListening()
            VoicePhase.Speaking, VoicePhase.Thinking -> {
                stopPlayback()
                hub.send(HubOut.VoiceHush)
                goIdle()
            }
            VoicePhase.Idle -> Unit
        }
    }

    override fun toggleMute() = _state.update { it.copy(muted = !it.muted) }

    override fun micRefused() {
        _state.update { it.copy(micOff = true) }
    }

    private fun startTurn() {
        if (hub.auth.value !is HubAuth.SignedIn) {
            _errors.tryEmit("Sign in first.")
            return
        }
        val engine = speech.engine()
        if (engine == null) {
            _errors.tryEmit(speech.notReadyMessage())
            return
        }
        stopPlayback()
        clientId = UUID.randomUUID().toString()
        userMessageId = null
        pendingText = null
        silence.reset()
        recognizer = engine
        engine.begin { text -> _state.update { it.copy(partial = text) } }
        listening = true
        _state.value = VoiceState(
            active = true,
            phase = VoicePhase.Listening,
            startedAtMs = monotonicMillis(),
            partial = "",
            micOff = false,
        )
        mic.start { samples ->
            if (_state.value.muted) {
                // Muted: the words aren't heard, the orb is flat, and silence doesn't end the turn.
                silence.reset()
                _state.update { it.copy(level = 0f) }
            } else {
                val level = rms(samples)
                _state.update { it.copy(level = micLevel(level)) }
                if (listening) {
                    engine.feed(samples)
                    if (silence.heard(level, now())) scope.launch { endListening() }
                }
            }
        }
    }

    private fun endListening() {
        if (!listening) return
        listening = false
        mic.stop()
        _state.update { it.copy(phase = VoicePhase.Thinking, level = 0f) }
        val engine = recognizer ?: return
        scope.launch(work) {
            val text = runCatching { engine.finish() }.getOrElse {
                Log.w(TAG, "speech-to-text failed", it)
                _errors.tryEmit("Speech-to-text failed. Try again.")
                goIdle()
                return@launch
            }.trim()
            if (text.isEmpty()) {
                _errors.tryEmit("I didn't hear anything.")
                goIdle()
                return@launch
            }
            Log.i(TAG, "speech-to-text done")
            pendingText = text
            _state.update { it.copy(partial = null) }
            trySendText()
        }
    }

    private fun trySendText() {
        val text = pendingText ?: return
        if (hub.auth.value !is HubAuth.SignedIn) return
        if (hub.link.value !is HubLink.Online) return
        val id = clientId ?: return
        if (hub.send(HubOut.VoiceText(id, text, chatId(), mode(), channel()))) {
            Log.i(TAG, "voice.text sent")
            pendingText = null
        }
    }

    private fun onFrame(frame: HubIn) {
        val id = clientId
        when (frame) {
            is HubIn.ChatAck -> if (frame.clientId == id) userMessageId = frame.messageId
            is HubIn.VoiceSay -> {
                // A new turn already has the mic. Late audio from the old reply is dropped.
                if (_state.value.phase == VoicePhase.Listening) return
                queue.add(frame.seq, frame.audio, frame.last)
                pump()
            }
            is HubIn.VoiceError -> {
                Log.i(TAG, "voice.error ${frame.reason}")
                _errors.tryEmit(frame.text)
                if (frame.reason != "tts_down") {
                    listening = false
                    mic.stop()
                    recognizer?.cancel()
                    stopPlayback()
                    goIdle()
                }
            }
            is HubIn.ChatReply -> {
                if (frame.replyTo == userMessageId &&
                    _state.value.phase == VoicePhase.Thinking && !playing
                ) {
                    // The text is on screen. Spoken audio, if it is still coming, moves to speaking.
                    goIdle()
                }
            }
            else -> Unit
        }
    }

    private fun pump() {
        if (playing) return
        val clip = queue.poll() ?: return
        playing = true
        _state.update { it.copy(active = true, phase = VoicePhase.Speaking, partial = null) }
        player.play(clip.audio) {
            playing = false
            if (clip.last && queue.isEmpty()) goIdle() else pump()
        }
    }

    private fun stopPlayback() {
        player.stop()
        queue.clear()
        playing = false
    }

    private fun goIdle() {
        _state.update {
            it.copy(active = false, phase = VoicePhase.Idle, level = 0f, partial = null, muted = false)
        }
    }

    private companion object {
        const val TAG = "CassiniVoice"
    }
}
