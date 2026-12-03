package dev.riley.jarvis.data.hub

import dev.riley.jarvis.data.ChatMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HubClientTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var hub: FakeHub
    private lateinit var client: HubClient

    private fun connect(fake: FakeHub = FakeHub()) {
        hub = fake
        client = HubClient(scope, hub.start(), backoffMs = listOf(50))
        client.start()
    }

    @After fun tearDown() {
        client.stop()
        hub.close()
        scope.cancel()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(5_000) { block() } }

    private fun signIn() {
        await { client.auth.first { it is HubAuth.SignedOut } }
        client.send(HubOut.Pin("4711"))
        await { client.auth.first { it is HubAuth.SignedIn } }
        hub.next() // the PIN
    }

    @Test
    fun firstPinSignsIn() {
        connect(FakeHub(pinSet = false))
        val out = await { client.auth.first { it is HubAuth.SignedOut } } as HubAuth.SignedOut
        assertEquals(false, out.info.pinSet)
        client.send(HubOut.PinFirst("1234"))
        assertEquals(HubAuth.SignedIn("pin"), await { client.auth.first { it is HubAuth.SignedIn } })
        assertEquals("1234", hub.next().getString("pin"))
    }

    @Test
    fun wrongPinStaysSignedOutWithTheFailure() {
        connect()
        await { client.auth.first { it is HubAuth.SignedOut } }
        client.send(HubOut.Pin("0000"))
        val out = await { client.auth.first { it is HubAuth.SignedOut && it.lastFail != null } } as HubAuth.SignedOut
        assertEquals("wrong_pin", out.lastFail!!.reason)
        assertEquals(9, out.lastFail!!.triesLeft)
    }

    @Test
    fun reconnectResumesBeforeAnythingElse() {
        connect()
        signIn()
        hub.drop()
        val first = hub.next()
        assertEquals("auth.resume", first.getString("type"))
        assertEquals("token-1", first.getString("token"))
        assertEquals(HubAuth.SignedIn("pin"), await { client.auth.first { it is HubAuth.SignedIn } })
    }

    @Test
    fun expiredResumeSignsOut() {
        connect()
        signIn()
        hub.tokens.clear()
        hub.drop()
        assertEquals("auth.resume", hub.next().getString("type"))
        val out = await { client.auth.first { it is HubAuth.SignedOut } } as HubAuth.SignedOut
        assertEquals("resume_expired", out.lastFail!!.reason)
    }

    @Test
    fun unackedChatIsSentAgainWithTheSameIdAfterAReconnect() {
        connect()
        signIn()
        hub.ackChats = false
        client.sendChat(HubOut.ChatSend("c-1", "hello", null, ChatMode.Auto))
        assertEquals("c-1", hub.next().getString("client_id"))
        hub.ackChats = true
        hub.drop()
        assertEquals("auth.resume", hub.next().getString("type"))
        val again = hub.next()
        assertEquals("chat.send", again.getString("type"))
        assertEquals("c-1", again.getString("client_id"))
        await { while (client.unacked != 0) kotlinx.coroutines.delay(10) }
    }

    @Test
    fun chatWaitsUntilSignedIn() {
        connect()
        await { client.auth.first { it is HubAuth.SignedOut } }
        client.sendChat(HubOut.ChatSend("c-2", "early", null, null))
        client.send(HubOut.Pin("4711"))
        assertEquals("auth.pin", hub.next().getString("type"))
        assertEquals("c-2", hub.next().getString("client_id"))
        assertTrue(client.auth.value is HubAuth.SignedIn)
    }
}
