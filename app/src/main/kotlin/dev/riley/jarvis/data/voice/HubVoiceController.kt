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
import kotlinx.coroutines.CoroutineScope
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
 * Tap to talk. The orb starts a turn, each Opus packet goes to the hub as a
 * binary frame, and 3 s of quiet (or another tap) ends it. If the socket
 * drops, the packets stay until the app is signed in again and go as voice.clip.
 */
class HubVoiceController(
    private val hub: HubClient,
    private val scope: CoroutineScope,
    private val chatId: () -> String?,
    private val mode: () -> ChatMode,
    private val mic: MicCapture,
    private val player: SayPlayer,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val channel: () -> String? = { null },
) : VoiceController {
    private val _state = MutableStateFlow(VoiceState())
    override val state: StateFlow<VoiceState> = _state.asStateFlow()

    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 8)
    override val errors: SharedFlow<String> = _errors.asSharedFlow()

    private val silence = SilenceWatch()
    private val queue = SayQueue()
    private val packetLock = Any()
    private val packets = ArrayList<ByteArray>()
    private var clientId: String? = null
    private var userMessageId: String? = null
    @Volatile private var streamBroken = false
    private var pendingClip = false
    private var playing = false
    @Volatile private var listening = false

    init {
        scope.launch { hub.frames.collect(::onFrame) }
        scope.launch {
            hub.link.collect { link ->
                if (link is HubLink.Offline && listening) streamBroken = true
                if (link is HubLink.Online) trySendClip()
            }
        }
        scope.launch {
            hub.auth.collect { if (it is HubAuth.SignedIn) trySendClip() }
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
        stopPlayback()
        clientId = UUID.randomUUID().toString()
        userMessageId = null
        synchronized(packetLock) { packets.clear() }
        streamBroken = hub.link.value !is HubLink.Online
        pendingClip = false
        silence.reset()
        val id = clientId ?: return
        if (!hub.send(HubOut.VoiceStart(id, chatId(), mode(), channel()))) streamBroken = true
        Log.i(TAG, "voice.start sent")
        listening = true
        _state.value = VoiceState(
            active = true,
            phase = VoicePhase.Listening,
            startedAtMs = monotonicMillis(),
            partial = "",
            micOff = false,
        )
        mic.start(
            onPcm = { samples ->
                val level = rms(samples)
                _state.update { it.copy(level = micLevel(level)) }
                if (listening && silence.heard(level, now())) scope.launch { endListening() }
            },
            onPacket = { packet ->
                synchronized(packetLock) { packets.add(packet) }
                if (!streamBroken) {
                    if (hub.sendBytes(packet)) Log.i(TAG, "Opus packet sent")
                    else streamBroken = true
                }
            },
        )
    }

    private fun endListening() {
        if (!listening) return
        listening = false
        mic.stop()
        _state.update { it.copy(phase = VoicePhase.Thinking, level = 0f) }
        val id = clientId ?: return
        if (streamBroken || hub.link.value !is HubLink.Online) {
            pendingClip = true
            trySendClip()
        } else if (hub.send(HubOut.VoiceStop(id))) {
            Log.i(TAG, "voice.stop sent")
        } else {
            streamBroken = true
            pendingClip = true
            trySendClip()
        }
    }

    private fun trySendClip() {
        if (!pendingClip) return
        if (hub.auth.value !is HubAuth.SignedIn) return
        if (hub.link.value !is HubLink.Online) return
        val id = clientId ?: return
        val clip = synchronized(packetLock) { packets.toList() }
        if (clip.isEmpty()) {
            pendingClip = false
            _errors.tryEmit("I didn't hear anything.")
            goIdle()
            return
        }
        if (hub.send(HubOut.VoiceClip(id, chatId(), mode(), clip, channel()))) {
            Log.i(TAG, "voice.clip sent")
            pendingClip = false
        }
    }

    private fun onFrame(frame: HubIn) {
        val id = clientId
        when (frame) {
            is HubIn.VoicePartial -> if (frame.clientId == id) {
                Log.i(TAG, "voice.partial received")
                _state.update { it.copy(partial = frame.text) }
            }
            is HubIn.VoiceFinal -> if (frame.clientId == id) {
                Log.i(TAG, "voice.final received")
                synchronized(packetLock) { packets.clear() }
                pendingClip = false
                streamBroken = false
                _state.update { it.copy(partial = null) }
            }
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
