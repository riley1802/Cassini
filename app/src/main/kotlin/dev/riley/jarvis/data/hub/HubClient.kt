package dev.riley.jarvis.data.hub

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import java.util.concurrent.TimeUnit

/** Whether the socket to the hub is up. */
sealed interface HubLink {
    data object Connecting : HubLink
    data class Online(val flint: String) : HubLink
    /** Down; [attempt] counts tries since it was last up, [reason] is the socket's own words. */
    data class Offline(val attempt: Int, val reason: String?) : HubLink
}

/** Where sign-in stands. A dropped socket doesn't sign the app out: it resumes on reconnect. */
sealed interface HubAuth {
    /** Waiting for the hub's `ready`, or for a resume to come back. */
    data object Checking : HubAuth
    data class SignedOut(val info: AuthInfo, val lastFail: HubIn.AuthFail? = null) : HubAuth
    data class SignedIn(val method: String) : HubAuth
}

/**
 * One WebSocket to the hub. It reconnects by itself with a growing pause (1, 2, 4, 8, then
 * 15 seconds), and keeps the sign-in's resume token in memory only, as PROTOCOL.md asks: on a
 * reconnect it resumes before anything else, and closing the app ends the sign-in.
 *
 * Chat sends and new to-dos wait in an outbox until the hub acks them, and are sent again with
 * the same client id after a reconnect; the hub answers a repeat with the same ack and does
 * nothing twice.
 */
class HubClient(
    private val scope: CoroutineScope,
    private val url: String = HubConfig.URL,
    private val http: OkHttpClient = defaultHttp(),
    private val backoffMs: List<Long> = listOf(1_000, 2_000, 4_000, 8_000, 15_000),
) {
    private val _link = MutableStateFlow<HubLink>(HubLink.Offline(0, null))
    val link: StateFlow<HubLink> = _link.asStateFlow()

    private val _auth = MutableStateFlow<HubAuth>(HubAuth.Checking)
    val auth: StateFlow<HubAuth> = _auth.asStateFlow()

    private val _frames = MutableSharedFlow<HubIn>(extraBufferCapacity = 256)
    /** Every frame from the hub, after this client has acted on it. */
    val frames: SharedFlow<HubIn> = _frames.asSharedFlow()

    private val lock = Any()
    private var socket: WebSocket? = null
    private var started = false
    private var attempt = 0
    private var retry: Job? = null
    private var resumeToken: String? = null
    private var lastInfo: AuthInfo? = null
    private val outbox = LinkedHashMap<String, HubOut.Acked>()

    fun start() = synchronized(lock) {
        if (started) return
        started = true
        open()
    }

    /** Closes the socket and stops reconnecting. The resume token is kept for a later [start]. */
    fun stop() = synchronized(lock) {
        started = false
        retry?.cancel()
        socket?.close(1000, null)
        socket = null
        _link.value = HubLink.Offline(0, null)
    }

    /** Try now instead of waiting out the pause, e.g. after Tailscale comes back on. */
    fun retryNow() = synchronized(lock) {
        if (!started || socket != null) return
        retry?.cancel()
        open()
    }

    /** Sends a frame if the socket is up; false when it isn't (nothing is queued). */
    fun send(out: HubOut): Boolean = synchronized(lock) { socket?.send(out.encode()) ?: false }

    /** One Opus packet for the open voice turn. False when the socket is down. */
    fun sendBytes(data: ByteArray): Boolean = synchronized(lock) {
        socket?.send(data.toByteString()) ?: false
    }

    /** Queues a message until the hub acks it, sending it now if signed in and online. */
    fun sendQueued(out: HubOut.Acked) = synchronized(lock) {
        outbox[out.clientId] = out
        if (_auth.value is HubAuth.SignedIn) socket?.send(out.encode())
    }

    fun sendChat(out: HubOut.ChatSend) = sendQueued(out)

    /** Asks for older messages. False when the socket is down; nothing is queued, the caller asks again. */
    fun requestHistory(out: HubOut.ChatHistory): Boolean = send(out)

    /** Ends the sign-in on the hub too; the app shows the sign-in screen again. */
    fun signOut() = synchronized(lock) {
        socket?.send(HubOut.SignOut.encode())
        resumeToken = null
        _auth.value = HubAuth.SignedOut(lastInfo?.copy(signedIn = false) ?: AuthInfo(false, true, null, false, 0))
    }

    private fun open() {
        _link.value = HubLink.Connecting
        val request = Request.Builder().url(url).build()
        socket = http.newWebSocket(request, Listener())
    }

    private inner class Listener : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            val frame = HubIn.parse(text)
            synchronized(lock) {
                if (webSocket !== socket) return
                handle(webSocket, frame)
            }
            _frames.tryEmit(frame)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            dropped(webSocket, reason.ifEmpty { "closed ($code)" })
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) =
            dropped(webSocket, reason.ifEmpty { "closed ($code)" })

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
            dropped(webSocket, t.message ?: t::class.java.simpleName)
    }

    private fun handle(ws: WebSocket, frame: HubIn) {
        when (frame) {
            is HubIn.Ready -> {
                attempt = 0
                lastInfo = frame.auth
                _link.value = HubLink.Online(frame.flint)
                val token = resumeToken
                if (token != null) {
                    _auth.value = HubAuth.Checking
                    ws.send(HubOut.Resume(token).encode())
                } else {
                    _auth.value = HubAuth.SignedOut(frame.auth)
                }
            }
            is HubIn.AuthOk -> {
                resumeToken = frame.resumeToken
                _auth.value = HubAuth.SignedIn(frame.method)
                outbox.values.forEach { ws.send(it.encode()) }
            }
            is HubIn.AuthFail -> {
                if (frame.reason == "resume_expired") resumeToken = null
                // A sign-in try that failed. A failed passkey add (passkey.add.*) leaves the
                // sign-in as it is; whoever asked reads it from [frames].
                if (frame.forType.startsWith("auth.")) {
                    val info = lastInfo ?: AuthInfo(false, true, null, false, 0)
                    val locked = if (frame.reason == "locked") frame.lockedUntil else info.pinLockedUntil
                    _auth.value = HubAuth.SignedOut(info.copy(pinLockedUntil = locked), frame)
                }
            }
            is HubIn.SignedOut -> {
                resumeToken = null
                _auth.value = HubAuth.SignedOut(lastInfo?.copy(signedIn = false) ?: AuthInfo(false, true, null, false, 0))
            }
            is HubIn.PasskeyAdded -> lastInfo = lastInfo?.copy(passkeyCount = (lastInfo?.passkeyCount ?: 0) + 1)
            is HubIn.ChatAck -> outbox.remove(frame.clientId)
            is HubIn.TaskAck -> outbox.remove(frame.clientId)
            is HubIn.ScheduleAck -> outbox.remove(frame.clientId)
            is HubIn.HealthLogAck -> outbox.remove(frame.clientId)
            // A queued message the hub refused (an empty title, say) would be refused again on
            // every reconnect, so it leaves the outbox; whoever sent it shows the hub's words.
            is HubIn.Error -> if (frame.reason != "sign_in_first") frame.clientId?.let { outbox.remove(it) }
            is HubIn.FlintState -> if (_link.value is HubLink.Online) _link.value = HubLink.Online(frame.state)
            else -> Unit
        }
    }

    private fun dropped(ws: WebSocket, reason: String?) = synchronized(lock) {
        if (ws !== socket) return
        socket = null
        if (!started) return
        attempt += 1
        _link.value = HubLink.Offline(attempt, reason)
        val wait = backoffMs[minOf(attempt - 1, backoffMs.lastIndex)]
        retry = scope.launch {
            delay(wait)
            synchronized(lock) { if (started && socket == null) open() }
        }
    }

    /** What sign-in the hub last described, for the sign-in screen. */
    val authInfo: AuthInfo? get() = synchronized(lock) { lastInfo }

    /** Messages still waiting for the hub's ack, for tests and the composer. */
    val unacked: Int get() = synchronized(lock) { outbox.size }

    companion object {
        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }
}
