package dev.riley.jarvis.data.hub

import dev.riley.jarvis.data.ChatMode
import org.json.JSONObject

/**
 * The hub's WebSocket protocol, as backend/hub/PROTOCOL.md describes it: one JSON object per
 * frame, each with a `type`. [HubIn] is what the hub sends, [HubOut] what the app sends.
 * Only the fields the app uses are read; anything unknown is kept as [HubIn.Unknown].
 */
object HubConfig {
    /** Tailnet only (Tailscale Serve), so Tailscale must be on for the app to reach it. */
    const val URL = "wss://nixos.taile9f484.ts.net:8443/v1/ws"
}

/** What the hub says about sign-in in its `ready` frame. */
data class AuthInfo(
    val signedIn: Boolean,
    val pinSet: Boolean,
    val pinLockedUntil: String?,
    val passkeyOn: Boolean,
    val passkeyCount: Int,
)

sealed interface HubIn {
    data class Ready(val flint: String, val auth: AuthInfo) : HubIn
    data class AuthOk(val method: String, val resumed: Boolean, val resumeToken: String) : HubIn
    data class AuthFail(
        val forType: String,
        val reason: String,
        val triesLeft: Int?,
        val lockedUntil: String?,
        val text: String?,
    ) : HubIn
    data object SignedOut : HubIn
    data class PasskeyOptions(val optionsJson: String) : HubIn
    data class PasskeyAddOptions(val optionsJson: String) : HubIn
    data class PasskeyAdded(val id: String, val name: String?) : HubIn
    data class ChatAck(
        val clientId: String,
        val chatId: String,
        val messageId: String,
        val route: String,
        val model: String?,
        val duplicate: Boolean,
    ) : HubIn
    data class ChatMessage(val chatId: String, val messageId: String, val text: String) : HubIn
    data class FlintStage(val messageId: String, val stage: String, val position: Int?) : HubIn
    data class ChatDelta(val messageId: String, val text: String) : HubIn
    data class ChatReply(
        val chatId: String,
        val replyTo: String,
        val messageId: String,
        val author: String,
        val text: String,
    ) : HubIn
    data class ChatError(val text: String, val clientId: String?, val messageId: String?) : HubIn
    data class FlintState(val state: String) : HubIn
    data class Error(val forType: String?, val clientId: String?, val reason: String?, val text: String?) : HubIn
    data class Pong(val t: Long?) : HubIn
    data class Unknown(val type: String) : HubIn

    companion object {
        /** Reads one frame; a frame that isn't JSON or has no type comes back as [Unknown]. */
        fun parse(frame: String): HubIn {
            val o = runCatching { JSONObject(frame) }.getOrNull() ?: return Unknown("")
            return when (val type = o.optString("type")) {
                "ready" -> {
                    val a = o.optJSONObject("auth") ?: JSONObject()
                    val p = a.optJSONObject("passkey") ?: JSONObject()
                    Ready(
                        flint = o.optString("flint", "unknown"),
                        auth = AuthInfo(
                            signedIn = a.optBoolean("signed_in"),
                            pinSet = a.optBoolean("pin_set"),
                            pinLockedUntil = a.str("pin_locked_until"),
                            passkeyOn = p.optBoolean("on"),
                            passkeyCount = p.optInt("count"),
                        ),
                    )
                }
                "auth.ok" -> AuthOk(o.optString("method"), o.optBoolean("resumed"), o.optString("resume_token"))
                "auth.fail" -> AuthFail(
                    forType = o.optString("for"),
                    reason = o.optString("reason"),
                    triesLeft = if (o.has("tries_left") && !o.isNull("tries_left")) o.optInt("tries_left") else null,
                    lockedUntil = o.str("locked_until"),
                    text = o.str("text"),
                )
                "auth.signed_out" -> SignedOut
                "auth.passkey.options" -> PasskeyOptions(o.optJSONObject("options")?.toString() ?: "{}")
                "passkey.add.options" -> PasskeyAddOptions(o.optJSONObject("options")?.toString() ?: "{}")
                "passkey.added" -> PasskeyAdded(o.optString("id"), o.str("name"))
                "chat.ack" -> ChatAck(
                    clientId = o.optString("client_id"),
                    chatId = o.optString("chat_id"),
                    messageId = o.optString("message_id"),
                    route = o.optString("route"),
                    model = o.str("model"),
                    duplicate = o.optBoolean("duplicate"),
                )
                "chat.message" -> ChatMessage(o.optString("chat_id"), o.optString("message_id"), o.optString("text"))
                "flint.stage" -> FlintStage(
                    o.optString("message_id"),
                    o.optString("stage"),
                    if (o.has("position") && !o.isNull("position")) o.optInt("position") else null,
                )
                "chat.delta" -> ChatDelta(o.optString("message_id"), o.optString("text"))
                "chat.reply" -> ChatReply(
                    chatId = o.optString("chat_id"),
                    replyTo = o.optString("reply_to"),
                    messageId = o.optString("message_id"),
                    author = o.optString("author"),
                    text = o.optString("text"),
                )
                "chat.error" -> ChatError(o.optString("text"), o.str("client_id"), o.str("message_id"))
                "flint.state" -> FlintState(o.optString("state"))
                "error" -> Error(o.str("for"), o.str("client_id"), o.str("reason"), o.str("text"))
                "pong" -> Pong(if (o.has("t") && !o.isNull("t")) o.optLong("t") else null)
                else -> Unknown(type)
            }
        }

        /** A string field, or null when it is missing or JSON null (optString would give "null"). */
        private fun JSONObject.str(key: String): String? =
            if (has(key) && !isNull(key)) optString(key) else null
    }
}

sealed interface HubOut {
    val type: String
    fun fields(o: JSONObject) {}

    data class PinFirst(val pin: String) : HubOut {
        override val type = "auth.pin.first"
        override fun fields(o: JSONObject) { o.put("pin", pin) }
    }
    data class Pin(val pin: String) : HubOut {
        override val type = "auth.pin"
        override fun fields(o: JSONObject) { o.put("pin", pin) }
    }
    data class Resume(val token: String) : HubOut {
        override val type = "auth.resume"
        override fun fields(o: JSONObject) { o.put("token", token) }
    }
    data object SignOut : HubOut { override val type = "auth.signout" }
    data object PasskeyStart : HubOut { override val type = "auth.passkey.start" }
    /** [credentialJson] is Credential Manager's authenticationResponseJson, sent as an object. */
    data class PasskeyFinish(val credentialJson: String) : HubOut {
        override val type = "auth.passkey.finish"
        override fun fields(o: JSONObject) { o.put("credential", JSONObject(credentialJson)) }
    }
    data object PasskeyAddStart : HubOut { override val type = "passkey.add.start" }
    data class PasskeyAddFinish(val credentialJson: String, val name: String?) : HubOut {
        override val type = "passkey.add.finish"
        override fun fields(o: JSONObject) {
            o.put("credential", JSONObject(credentialJson))
            if (name != null) o.put("name", name)
        }
    }
    data class ChatSend(val clientId: String, val text: String, val chatId: String?, val mode: ChatMode?) : HubOut {
        override val type = "chat.send"
        override fun fields(o: JSONObject) {
            o.put("client_id", clientId)
            o.put("text", text)
            if (chatId != null) o.put("chat_id", chatId)
            if (mode != null) o.put("mode", mode.wire)
        }
    }
    data class Ping(val t: Long) : HubOut {
        override val type = "ping"
        override fun fields(o: JSONObject) { o.put("t", t) }
    }

    fun encode(): String = JSONObject().put("type", type).also(::fields).toString()
}
