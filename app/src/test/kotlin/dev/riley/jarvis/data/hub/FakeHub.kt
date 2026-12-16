package dev.riley.jarvis.data.hub

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * A stand-in hub on loopback that speaks PROTOCOL.md's sign-in and chat.send, so the client is
 * tested over a real WebSocket. The PIN is [pin]; a first PIN sets it.
 */
class FakeHub(
    var pinSet: Boolean = true,
    var pin: String = "4711",
    var passkeys: Int = 0,
) : WebSocketListener() {
    val server = MockWebServer()
    val received = LinkedBlockingQueue<JSONObject>()
    val bytes = LinkedBlockingQueue<ByteArray>()
    @Volatile var socket: WebSocket? = null
    @Volatile var ackChats = true
    var tokens = mutableSetOf<String>()
    private var next = 0

    fun start(connections: Int = 8): String {
        repeat(connections) { server.enqueue(MockResponse.Builder().webSocketUpgrade(this).build()) }
        server.start()
        return "ws://${server.hostName}:${server.port}/v1/ws"
    }

    fun close() {
        socket?.close(1000, null)
        runCatching { server.close() }
    }

    /** Closes the current connection from the hub's side, as a restart or a network drop would. */
    fun drop() { socket?.close(1012, "restarting") }

    fun next(): JSONObject = received.poll(5, TimeUnit.SECONDS) ?: error("the hub got nothing")

    fun send(o: JSONObject) = socket!!.send(o.toString())

    override fun onOpen(webSocket: WebSocket, response: Response) {
        socket = webSocket
        webSocket.send(
            JSONObject().put("type", "ready").put("hub", "ok").put("flint", "asleep").put(
                "auth",
                JSONObject().put("signed_in", false).put("pin_set", pinSet).put("pin_locked_until", JSONObject.NULL)
                    .put("passkey", JSONObject().put("on", true).put("count", passkeys)),
            ).toString(),
        )
    }

    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
        this.bytes.add(bytes.toByteArray())
    }

    override fun onMessage(webSocket: WebSocket, text: String) {
        val m = JSONObject(text)
        received.add(m)
        when (m.getString("type")) {
            "auth.pin.first" -> if (pinSet) fail(webSocket, m, "pin_set") else { pinSet = true; pin = m.getString("pin"); ok(webSocket, "pin") }
            "auth.pin" -> if (m.getString("pin") == pin) ok(webSocket, "pin") else
                webSocket.send(JSONObject().put("type", "auth.fail").put("for", "auth.pin").put("reason", "wrong_pin").put("tries_left", 9).toString())
            "auth.resume" -> if (m.getString("token") in tokens) {
                webSocket.send(JSONObject().put("type", "auth.ok").put("method", "pin").put("resumed", true).put("resume_token", m.getString("token")).toString())
            } else fail(webSocket, m, "resume_expired")
            "chat.send" -> if (ackChats) webSocket.send(
                JSONObject().put("type", "chat.ack").put("client_id", m.getString("client_id")).put("chat_id", "chat-1")
                    .put("message_id", "m-${m.getString("client_id")}").put("route", "flint").put("model", JSONObject.NULL)
                    .put("route_by", "router").toString(),
            )
        }
    }

    private fun ok(ws: WebSocket, method: String) {
        val token = "token-${++next}"
        tokens += token
        ws.send(JSONObject().put("type", "auth.ok").put("method", method).put("resumed", false).put("resume_token", token).toString())
    }

    private fun fail(ws: WebSocket, m: JSONObject, reason: String) =
        ws.send(JSONObject().put("type", "auth.fail").put("for", m.getString("type")).put("reason", reason).toString())
}
