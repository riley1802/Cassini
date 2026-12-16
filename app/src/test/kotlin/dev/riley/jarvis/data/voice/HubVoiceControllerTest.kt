package dev.riley.jarvis.data.voice

import dev.riley.jarvis.data.ChatMode
import dev.riley.jarvis.data.VoicePhase
import dev.riley.jarvis.data.hub.FakeHub
import dev.riley.jarvis.data.hub.HubAuth
import dev.riley.jarvis.data.hub.HubClient
import dev.riley.jarvis.data.hub.HubLink
import dev.riley.jarvis.data.hub.HubOut
import kotlinx.coroutines.CoroutineScope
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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class HubVoiceControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var fake: FakeHub
    private lateinit var client: HubClient
    private val mic = FakeMic()
    private val player = FakePlayer()
    private var clock = 0L

    private fun up() {
        fake = FakeHub()
        client = HubClient(scope, fake.start(), backoffMs = listOf(40))
        client.start()
        HubVoiceController(
            hub = client,
            scope = scope,
            chatId = { null },
            mode = { ChatMode.Auto },
            mic = mic,
            player = player,
            now = { clock },
        ).also { voice = it }
        await { client.auth.value is HubAuth.SignedOut }
        client.send(HubOut.Pin("4711"))
        fake.next()
        await { client.auth.value is HubAuth.SignedIn }
    }

    private lateinit var voice: HubVoiceController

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

    @Test fun aTurnStreamsPacketsAndStopsAfterThreeSecondsOfSilence() {
        up()
        voice.onOrb()
        val start = fake.next()
        assertEquals("voice.start", start.getString("type"))
        mic.packet(byteArrayOf(1, 2, 3))
        await { fake.bytes.isNotEmpty() }
        assertTrue(fake.bytes.poll().contentEquals(byteArrayOf(1, 2, 3)))

        clock = 0
        mic.quiet()
        clock = 2_999
        mic.quiet()
        assertEquals(VoicePhase.Listening, voice.state.value.phase)
        clock = 3_000
        mic.quiet()
        val stop = fake.next()
        assertEquals("voice.stop", stop.getString("type"))
        assertEquals(start.getString("client_id"), stop.getString("client_id"))
        await { voice.state.value.phase == VoicePhase.Thinking }
    }

    @Test fun aDroppedSocketSendsTheClipAfterSignIn() {
        up()
        voice.onOrb()
        val start = fake.next()
        mic.packet(byteArrayOf(9, 9))
        await { fake.bytes.isNotEmpty() }
        fake.drop()
        await { client.link.value is HubLink.Offline }
        mic.packet(byteArrayOf(8, 8))
        clock = 0
        mic.quiet()
        clock = 3_000
        mic.quiet()
        val clip = generateSequence { fake.received.poll(2, java.util.concurrent.TimeUnit.SECONDS) }
            .first { it.getString("type") == "voice.clip" }
        assertEquals(start.getString("client_id"), clip.getString("client_id"))
        val packets = clip.getJSONArray("packets")
        assertEquals(2, packets.length())
        assertTrue(Base64.getDecoder().decode(packets.getString(0)).contentEquals(byteArrayOf(9, 9)))
        assertTrue(Base64.getDecoder().decode(packets.getString(1)).contentEquals(byteArrayOf(8, 8)))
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
        val start = fake.next()
        assertEquals("voice.start", start.getString("type"))
        assertEquals(VoicePhase.Listening, voice.state.value.phase)
    }

    @Test fun partialsShowAndAnErrorUsesTheHubsWords() {
        up()
        val heard = mutableListOf<String>()
        scope.launch { voice.errors.collect { heard += it } }
        voice.onOrb()
        val start = fake.next()
        fake.send(JSONObject().put("type", "voice.partial").put("client_id", start.getString("client_id")).put("text", "what"))
        await { voice.state.value.partial == "what" }
        fake.send(JSONObject().put("type", "voice.partial").put("client_id", start.getString("client_id")).put("text", "what time"))
        await { voice.state.value.partial == "what time" }
        fake.send(
            JSONObject().put("type", "voice.error").put("client_id", start.getString("client_id"))
                .put("text", "I didn't hear anything.").put("reason", "empty"),
        )
        await { heard.singleOrNull() == "I didn't hear anything." }
        await { voice.state.value.phase == VoicePhase.Idle }
    }

    private fun say(seq: Int, audio: ByteArray, last: Boolean) = JSONObject()
        .put("type", "voice.say")
        .put("message_id", "reply")
        .put("seq", seq)
        .put("audio", Base64.getEncoder().encodeToString(audio))
        .put("last", last)

    private class FakeMic : MicCapture {
        var onPcm: ((ShortArray) -> Unit)? = null
        var onPacket: ((ByteArray) -> Unit)? = null
        override fun start(onPcm: (ShortArray) -> Unit, onPacket: (ByteArray) -> Unit) {
            this.onPcm = onPcm
            this.onPacket = onPacket
        }
        override fun stop() {}
        fun packet(bytes: ByteArray) = onPacket?.invoke(bytes)
        fun quiet() = onPcm?.invoke(ShortArray(FRAME_SAMPLES))
    }

    private class FakePlayer : SayPlayer {
        val played = mutableListOf<ByteArray>()
        private var done: (() -> Unit)? = null
        override fun play(audio: ByteArray, onDone: () -> Unit) {
            played += audio
            done = onDone
        }
        override fun stop() { done = null }
        fun finish() = done?.invoke()
    }
}
