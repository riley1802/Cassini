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
 * until the button is tapped again and puts the words in the message box. Nothing is sent.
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

    override fun start(onText: (String) -> Unit): Boolean {
        if (_active.value) return true
        val recognizer = speech.engine()
        if (recognizer == null) {
            _errors.tryEmit(speech.notReadyMessage())
            return false
        }
        engine = recognizer
        recognizer.begin(onText)
        _active.value = true
        mic.start { samples -> if (_active.value) recognizer.feed(samples) }
        return true
    }

    override fun stop(onFinal: (String) -> Unit) {
        val recognizer = engine ?: return
        if (!_active.value) return
        _active.value = false
        engine = null
        mic.stop()
        scope.launch(work) {
            val text = runCatching { recognizer.finish() }.getOrElse {
                _errors.tryEmit("Speech-to-text failed. Try again.")
                ""
            }
            onFinal(text.trim())
        }
    }

    override fun cancel() {
        val recognizer = engine ?: return
        _active.value = false
        engine = null
        mic.stop()
        recognizer.cancel()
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
