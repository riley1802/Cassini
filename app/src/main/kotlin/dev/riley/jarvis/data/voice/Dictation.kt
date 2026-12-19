package dev.riley.jarvis.data.voice

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The mic button in the message bar when no live chat is running: speech-to-text only. It listens
 * until the button is tapped again and puts the words in the message box. Nothing is sent. The words
 * show live while he talks; when he taps stop, the whole recording is run through the model once more
 * and that text replaces them (Riley's pick, Dec 19), so punctuation comes from full sentences.
 */
interface DictationController {
    val active: StateFlow<Boolean>
    /** Lines for where chat errors show, such as "the speech model isn't ready". */
    val errors: Flow<String>
    /** Starts listening; [onText] gets the words so far, as they change. False if it could not start. */
    fun start(onText: (String) -> Unit): Boolean
    /** Stops listening; [onFinal] gets the complete text. */
    fun stop(onFinal: (String) -> Unit)
    /** Stops listening and drops what is pending. */
    fun cancel()
}

class OnDeviceDictation(
    private val mic: MicCapture,
    private val speech: SpeechModels,
    private val scope: CoroutineScope,
    private val work: CoroutineDispatcher = Dispatchers.Default,
) : DictationController {
    private val _active = MutableStateFlow(false)
    override val active: StateFlow<Boolean> = _active.asStateFlow()

    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 4)
    override val errors: Flow<String> = _errors.asSharedFlow()

    private var engine: SpeechToText? = null
    private val recording = ArrayList<ShortArray>()
    private var recordedSamples = 0

    override fun start(onText: (String) -> Unit): Boolean {
        if (_active.value) return true
        val recognizer = speech.engine()
        if (recognizer == null) {
            _errors.tryEmit(speech.notReadyMessage())
            return false
        }
        engine = recognizer
        synchronized(recording) {
            recording.clear()
            recordedSamples = 0
        }
        recognizer.begin(onText)
        _active.value = true
        mic.start { samples ->
            if (_active.value) {
                recognizer.feed(samples)
                keep(samples)
            }
        }
        return true
    }

    /** The whole recording is kept so it can be re-run when he stops, up to [MAX_RERUN_SECONDS]. */
    private fun keep(samples: ShortArray) = synchronized(recording) {
        if (recordedSamples + samples.size <= MAX_RERUN_SECONDS * SAMPLE_RATE) {
            recording.add(samples)
            recordedSamples += samples.size
        } else {
            // Too long to re-run in a sensible wait: drop it and use the streaming words as they are.
            recording.clear()
            recordedSamples = Int.MAX_VALUE
        }
    }

    private fun wholeRecording(): ShortArray? = synchronized(recording) {
        if (recordedSamples == Int.MAX_VALUE || recording.isEmpty()) return null
        val all = ShortArray(recordedSamples)
        var at = 0
        for (frame in recording) {
            frame.copyInto(all, at)
            at += frame.size
        }
        recording.clear()
        all
    }

    override fun stop(onFinal: (String) -> Unit) {
        val recognizer = engine ?: return
        if (!_active.value) return
        _active.value = false
        engine = null
        mic.stop()
        val audio = wholeRecording()
        scope.launch(work) {
            val streamed = runCatching { recognizer.finish() }.getOrElse {
                _errors.tryEmit("Speech-to-text failed. Try again.")
                ""
            }.trim()
            // One fresh pass over everything he said: the model sees whole sentences, so punctuation
            // and the last words come out better than in the live words. If it comes back empty, keep
            // the live words.
            val whole = if (audio == null) "" else runCatching { recognizer.transcribeRecording(audio) }.getOrDefault("").trim()
            onFinal(whole.ifEmpty { streamed })
        }
    }

    override fun cancel() {
        val recognizer = engine ?: return
        _active.value = false
        engine = null
        mic.stop()
        recognizer.cancel()
        synchronized(recording) { recording.clear() }
    }

    companion object {
        /** A longer recording is not re-run (it would make him wait); its live words are used instead. */
        const val MAX_RERUN_SECONDS = 120
    }
}

/** On-device UI tests: the button toggles, nothing is heard. */
class FakeDictationController : DictationController {
    private val _active = MutableStateFlow(false)
    override val active: StateFlow<Boolean> = _active.asStateFlow()
    override val errors: Flow<String> = MutableSharedFlow()
    override fun start(onText: (String) -> Unit): Boolean {
        _active.value = true
        return true
    }
    override fun stop(onFinal: (String) -> Unit) {
        _active.value = false
        onFinal("")
    }
    override fun cancel() {
        _active.value = false
    }
}
