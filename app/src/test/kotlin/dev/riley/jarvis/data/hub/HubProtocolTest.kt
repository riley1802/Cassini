package dev.riley.jarvis.data.hub

import dev.riley.jarvis.data.ChatMode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HubProtocolTest {
    @Test
    fun readsReady() {
        val f = HubIn.parse(
            """{"type":"ready","hub":"ok","flint":"asleep","auto_phone_model":"fast",
               "auth":{"signed_in":false,"pin_set":true,"pin_locked_until":null,"passkey":{"on":true,"count":1}},"server_ms":0.4}""",
        ) as HubIn.Ready
        assertEquals("asleep", f.flint)
        assertEquals(AuthInfo(signedIn = false, pinSet = true, pinLockedUntil = null, passkeyOn = true, passkeyCount = 1), f.auth)
    }

    @Test
    fun readsAuthFailWithAndWithoutTries() {
        val wrong = HubIn.parse("""{"type":"auth.fail","for":"auth.pin","reason":"wrong_pin","tries_left":7}""") as HubIn.AuthFail
        assertEquals("wrong_pin", wrong.reason)
        assertEquals(7, wrong.triesLeft)
        val expired = HubIn.parse("""{"type":"auth.fail","for":"auth.resume","reason":"resume_expired","text":"sign in again"}""") as HubIn.AuthFail
        assertNull(expired.triesLeft)
        assertEquals("sign in again", expired.text)
    }

    @Test
    fun nullModelStaysNull() {
        val ack = HubIn.parse(
            """{"type":"chat.ack","client_id":"c","chat_id":"h","message_id":"m","route":"flint","model":null,"route_by":"router"}""",
        ) as HubIn.ChatAck
        assertNull(ack.model)
        assertFalse(ack.duplicate)
    }

    @Test
    fun keepsPasskeyOptionsAsJson() {
        val f = HubIn.parse("""{"type":"auth.passkey.options","options":{"challenge":"abc","rpId":"x"}}""") as HubIn.PasskeyOptions
        assertEquals("abc", JSONObject(f.optionsJson).getString("challenge"))
    }

    @Test
    fun junkIsUnknown() {
        assertTrue(HubIn.parse("not json") is HubIn.Unknown)
        assertEquals(HubIn.Unknown("something.new"), HubIn.parse("""{"type":"something.new"}"""))
    }

    @Test
    fun chatSendLeavesOutMissingFields() {
        val o = JSONObject(HubOut.ChatSend("c1", "hi", chatId = null, mode = ChatMode.Flint).encode())
        assertEquals("chat.send", o.getString("type"))
        assertEquals("flint", o.getString("mode"))
        assertFalse(o.has("chat_id"))
    }

    @Test
    fun passkeyFinishSendsTheCredentialAsAnObject() {
        val o = JSONObject(HubOut.PasskeyFinish("""{"id":"k","response":{}}""").encode())
        assertEquals("k", o.getJSONObject("credential").getString("id"))
    }
}
