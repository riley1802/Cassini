package dev.riley.jarvis.data.voice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnDeviceDictationTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val mic = FakeMic()
    private val recognizer = FakeRecognizer()

    @After fun tearDown() = scope.cancel()

    private fun dictation(ready: Boolean = true): OnDeviceDictation {
        val models = SpeechModels(FakeFiles(recognizer, ready), MemoryStore(), scope, Dispatchers.Unconfined)
        models.start()
        return OnDeviceDictation(mic, models, scope, Dispatchers.Unconfined)
    }

    @Test fun listensWhileOnFeedsTheRecognizerAndHandsBackTheFinalText() {
        val d = dictation()
        val shown = mutableListOf<String>()
        assertTrue(d.start { shown += it })
        assertTrue(d.active.value)
        mic.frame()
        mic.frame()
        assertEquals(2, recognizer.fed)
        recognizer.partial("hello")
        assertEquals(listOf("hello"), shown)
        recognizer.finalText = "  hello world  "
        var final: String? = null
        d.stop { final = it }
        assertFalse(d.active.value)
        assertFalse(mic.running)
        assertEquals("hello world", final)
    }

    @Test fun whenHeStopsTheWholeRecordingIsRunAgainAndThatTextIsUsed() {
        val d = dictation()
        d.start { }
        repeat(4) { mic.frame() }
        recognizer.finalText = "hello world what time is it"
        recognizer.wholeText = "  Hello world. What time is it?  "
        var final: String? = null
        d.stop { final = it }
        // One pass over everything heard: 4 frames of 320 samples.
        assertEquals(1, recognizer.wholeCalls)
        assertEquals(4 * FRAME_SAMPLES, recognizer.wholeSamples)
        assertEquals("Hello world. What time is it?", final)
    }

    @Test fun anEmptyRerunKeepsTheLiveWords() {
        val d = dictation()
        d.start { }
        mic.frame()
        recognizer.finalText = "hello there"
        recognizer.wholeText = "   "
        var final: String? = null
        d.stop { final = it }
        assertEquals("hello there", final)
    }

    @Test fun aRecordingTooLongToRerunUsesTheLiveWords() {
        val d = dictation()
        d.start { }
        val frames = OnDeviceDictation.MAX_RERUN_SECONDS * 1000 / FRAME_MS + 1
        repeat(frames) { mic.frame() }
        recognizer.finalText = "a very long talk"
        recognizer.wholeText = "should never be used"
        var final: String? = null
        d.stop { final = it }
        assertEquals(0, recognizer.wholeCalls)
        assertEquals("a very long talk", final)
    }

    @Test fun cancelThrowsTheRecordingAwayWithoutARerun() {
        val d = dictation()
        d.start { }
        mic.frame()
        d.cancel()
        assertEquals(0, recognizer.wholeCalls)
    }

    @Test fun framesAfterItStopsAreNotFed() {
        val d = dictation()
        d.start { }
        d.stop { }
        mic.frame()
        assertEquals(0, recognizer.fed)
    }

    @Test fun cancelStopsWithoutDeliveringText() {
        val d = dictation()
        d.start { }
        var delivered = false
        d.cancel()
        assertFalse(d.active.value)
        assertTrue(recognizer.cancelled)
        d.stop { delivered = true }
        assertFalse(delivered)
    }

    @Test fun aModelThatIsNotReadyExplainsAndDoesNotListen() = runBlocking {
        val d = dictation(ready = false)
        val heard = mutableListOf<String>()
        val job = scope.launch { d.errors.collect { heard += it } }
        assertFalse(d.start { })
        assertFalse(d.active.value)
        assertFalse(mic.running)
        assertTrue(heard.single(), heard.single().contains("Moonshine v2 Small"))
        job.cancel()
    }

    private class FakeMic : MicCapture {
        var onPcm: ((ShortArray) -> Unit)? = null
        var running = false
        override fun start(onPcm: (ShortArray) -> Unit) { this.onPcm = onPcm; running = true }
        override fun stop() { running = false }
        fun frame() = onPcm?.invoke(ShortArray(FRAME_SAMPLES))
    }

    private class FakeRecognizer : SpeechToText {
        var finalText = ""
        var wholeText = ""
        var wholeSamples = -1
        var wholeCalls = 0
        var fed = 0
        var cancelled = false
        private var onPartial: (String) -> Unit = {}
        override fun begin(onPartial: (String) -> Unit) { this.onPartial = onPartial }
        override fun feed(samples: ShortArray) { fed++ }
        override fun finish() = finalText
        override fun transcribeRecording(samples: ShortArray): String {
            wholeCalls++
            wholeSamples = samples.size
            return wholeText
        }
        override fun cancel() { cancelled = true }
        override fun close() {}
        fun partial(text: String) = onPartial(text)
    }

    private class FakeFiles(private val engine: SpeechToText, private val ready: Boolean) : SpeechModelFiles {
        override fun isPresent(model: SpeechModel) = ready
        override fun download(model: SpeechModel, onProgress: (Float) -> Unit) {}
        override fun load(model: SpeechModel) = if (ready) engine else throw IllegalStateException("not here")
    }

    private class MemoryStore : SelectedSpeechModelStore {
        override fun load() = SpeechModel.Default
        override fun save(model: SpeechModel) {}
    }
}
