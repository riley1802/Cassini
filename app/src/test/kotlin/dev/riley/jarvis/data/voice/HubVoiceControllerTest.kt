package dev.riley.jarvis.data.voice

import dev.riley.jarvis.data.ChatMode
import dev.riley.jarvis.data.VoicePhase
import dev.riley.jarvis.data.hub.FakeHub
import dev.riley.jarvis.data.hub.HubAuth
import dev.riley.jarvis.data.hub.HubClient
import dev.riley.jarvis.data.hub.HubLink
import dev.riley.jarvis.data.hub.HubOut
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class HubVoiceControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var fake: FakeHub
    private lateinit var client: HubClient
    private val mic = FakeMic()
    private val player = FakePlayer()
    private val recognizer = FakeRecognizer()
    private var clock = 0L

    private fun up(ready: Boolean = true) {
        fake = FakeHub()
        client = HubClient(scope, fake.start(), backoffMs = listOf(40))
        client.start()
        // A model that is still downloading must not block the test thread, so that case works on its own thread.
        val models = SpeechModels(
            FakeFiles(recognizer, present = ready), MemoryStore(), scope,
            if (ready) Dispatchers.Unconfined else Dispatchers.Default,
        )
        models.start()
        speech = models
        voice = HubVoiceController(
            hub = client,
            scope = scope,
            chatId = { null },
            mode = { ChatMode.Auto },
            mic = mic,
            player = player,
            speech = models,
            work = Dispatchers.Unconfined,
            now = { clock },
        )
        await { client.auth.value is HubAuth.SignedOut }
        client.send(HubOut.Pin("4711"))
        fake.next()
        await { client.auth.value is HubAuth.SignedIn }
        if (ready) await { speech.engine() != null }
    }

    private lateinit var voice: HubVoiceController
    private lateinit var speech: SpeechModels

    @After fun tearDown() {
        if (this::client.isInitialized) client.stop()
        if (this::fake.isInitialized) fake.close()
        scope.cancel()
    }

    private fun await(check: () -> Boolean) = runBlocking {
        withTimeout(4_000) {
            while (!check()) delay(15)
        }
    }

    private fun speak(frames: Int = 5) = repeat(frames) { mic.loud() }

    private fun endBySilence() {
        clock = 0
        mic.quiet()
        clock = 2_999
        mic.quiet()
        assertEquals(VoicePhase.Listening, voice.state.value.phase)
        clock = 3_000
        mic.quiet()
    }

    @Test fun aTurnFeedsTheRecognizerAndSendsItsTextAfterThreeSecondsOfSilence() {
        up()
        recognizer.finalText = "what time is it in Canyon Texas"
        voice.onOrb()
        assertEquals(VoicePhase.Listening, voice.state.value.phase)
        // The hub hears nothing until the words are ready: no audio, no voice.start.
        speak(5)
        assertEquals(5, recognizer.fed)
        endBySilence()
        val sent = fake.next()
        assertEquals("voice.text", sent.getString("type"))
        assertEquals("what time is it in Canyon Texas", sent.getString("text"))
        assertEquals("auto", sent.getString("mode"))
        await { voice.state.value.phase == VoicePhase.Thinking }
        assertTrue(fake.bytes.isEmpty())
    }

    @Test fun aMutedMicIsNotHeardAndSilenceDoesNotEndTheTurn() {
        up()
        recognizer.finalText = "never sent"
        voice.onOrb()
        speak(2)
        assertEquals(2, recognizer.fed)
        voice.toggleMute()
        assertTrue(voice.state.value.muted)
        // Muted: frames are not fed, and 3 s of quiet does not end the turn.
        speak(3)
        assertEquals(2, recognizer.fed)
        clock = 0
        mic.quiet()
        clock = 10_000
        mic.quiet()
        assertEquals(VoicePhase.Listening, voice.state.value.phase)
        assertTrue(fake.received.isEmpty())
        // Unmuted: heard again.
        voice.toggleMute()
        speak(1)
        assertEquals(3, recognizer.fed)
    }

    @Test fun partialWordsShowWhileHeSpeaks() {
        up()
        voice.onOrb()
        recognizer.partial("what")
        await { voice.state.value.partial == "what" }
        recognizer.partial("what time")
        await { voice.state.value.partial == "what time" }
    }

    @Test fun aTurnWithNoWordsSaysSoAndSendsNothing() {
        up()
        val heard = mutableListOf<String>()
        // Subscribed before anything can be emitted: the errors flow keeps no history, so a late collector misses them.
        scope.launch(start = CoroutineStart.UNDISPATCHED) { voice.errors.collect { heard += it } }
        recognizer.finalText = "  "
        voice.onOrb()
        speak(2)
        endBySilence()
        await { heard.singleOrNull() == "I didn't hear anything." }
        await { voice.state.value.phase == VoicePhase.Idle }
        assertTrue(fake.received.isEmpty())
    }

    @Test fun textWaitsForTheHubWhenTheSocketIsDownAtTheEndOfTheTurn() {
        up()
        recognizer.finalText = "remind me at five"
        voice.onOrb()
        speak(3)
        fake.drop()
        await { client.link.value is HubLink.Offline }
        endBySilence()
        val sent = generateSequence { fake.received.poll(3, java.util.concurrent.TimeUnit.SECONDS) }
            .first { it.getString("type") == "voice.text" }
        assertEquals("remind me at five", sent.getString("text"))
    }

    @Test fun aTapEndsTheTurnLikeSilenceDoes() {
        up()
        recognizer.finalText = "hello"
        voice.onOrb()
        speak(2)
        voice.onOrb()
        assertEquals("voice.text", fake.next().getString("type"))
    }

    @Test fun tappingBeforeTheModelIsReadyExplainsAndDoesNotListen() {
        up(ready = false)
        val heard = mutableListOf<String>()
        // Subscribed before anything can be emitted: the errors flow keeps no history, so a late collector misses them.
        scope.launch(start = CoroutineStart.UNDISPATCHED) { voice.errors.collect { heard += it } }
        voice.onOrb()
        await { heard.isNotEmpty() }
        assertTrue(heard.single().contains("Moonshine v2 Small"))
        assertEquals(VoicePhase.Idle, voice.state.value.phase)
        assertFalse(mic.started)
    }

    @Test fun sayPlaysInOrderAndATapWhileSpeakingHushesThenListens() {
        up()
        fake.send(say(1, byteArrayOf(2), last = true))
        Thread.sleep(80)
        assertTrue(player.played.isEmpty())
        fake.send(say(0, byteArrayOf(1), last = false))
        await { player.played.size == 1 && voice.state.value.phase == VoicePhase.Speaking }
        assertTrue(player.played[0].contentEquals(byteArrayOf(1)))
        voice.onOrb()
        val hush = fake.next()
        assertEquals("voice.hush", hush.getString("type"))
        assertEquals(VoicePhase.Listening, voice.state.value.phase)
        assertTrue(mic.started)
    }

    @Test fun aHubErrorUsesItsWordsAndStopsTheRecognizer() {
        up()
        val heard = mutableListOf<String>()
        // Subscribed before anything can be emitted: the errors flow keeps no history, so a late collector misses them.
        scope.launch(start = CoroutineStart.UNDISPATCHED) { voice.errors.collect { heard += it } }
        voice.onOrb()
        fake.send(JSONObject().put("type", "voice.error").put("text", "The voice service is down.").put("reason", "stt_down"))
        await { heard.singleOrNull() == "The voice service is down." }
        await { voice.state.value.phase == VoicePhase.Idle }
        assertTrue(recognizer.cancelled)
    }

    private fun say(seq: Int, audio: ByteArray, last: Boolean) = JSONObject()
        .put("type", "voice.say")
        .put("message_id", "reply")
        .put("seq", seq)
        .put("audio", Base64.getEncoder().encodeToString(audio))
        .put("last", last)

    private class FakeMic : MicCapture {
        var onPcm: ((ShortArray) -> Unit)? = null
        var started = false
        override fun start(onPcm: (ShortArray) -> Unit) {
            this.onPcm = onPcm
            started = true
        }
        override fun stop() { started = false }
        fun quiet() = onPcm?.invoke(ShortArray(FRAME_SAMPLES))
        fun loud() = onPcm?.invoke(ShortArray(FRAME_SAMPLES) { 3_000 })
    }

    private class FakePlayer : SayPlayer {
        val played = mutableListOf<ByteArray>()
        private var done: (() -> Unit)? = null
        override fun play(audio: ByteArray, onDone: () -> Unit) {
            played += audio
            done = onDone
        }
        override fun stop() { done = null }
    }

    private class FakeRecognizer : SpeechToText {
        var finalText = ""
        var fed = 0
        var cancelled = false
        private var onPartial: (String) -> Unit = {}
        override fun begin(onPartial: (String) -> Unit) { this.onPartial = onPartial }
        override fun feed(samples: ShortArray) { fed++ }
        override fun finish() = finalText
        override fun transcribeRecording(samples: ShortArray) = ""
        override fun cancel() { cancelled = true }
        override fun close() {}
        fun partial(text: String) = onPartial(text)
    }

    private class FakeFiles(private val engine: SpeechToText, private val present: Boolean) : SpeechModelFiles {
        // When not present, downloading never finishes, as on a phone that is still fetching.
        override fun isPresent(model: SpeechModel) = present
        override fun download(model: SpeechModel, onProgress: (Float) -> Unit) {
            onProgress(0.4f)
            Thread.sleep(60_000)
        }
        override fun load(model: SpeechModel) = engine
    }

    private class MemoryStore : SelectedSpeechModelStore {
        var model = SpeechModel.Default
        override fun load() = model
        override fun save(model: SpeechModel) { this.model = model }
    }
}
