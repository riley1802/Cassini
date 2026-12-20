package dev.riley.jarvis.data.hub

import dev.riley.jarvis.data.ChatMode
import dev.riley.jarvis.data.health.HealthSyncRecord
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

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

/** A task as the hub sends it (PROTOCOL.md, "Tasks"). Times are ISO 8601 with an offset. */
data class HubTask(
    val id: String,
    val title: String,
    val note: String?,
    val status: String,
    val owner: String,
    val updatedAt: String?,
)

/** A Schedule item as the hub sends it. [date] is YYYY-MM-DD and [time] HH:MM, Riley's local time. */
data class HubScheduleItem(
    val id: String,
    val kind: String,
    val title: String,
    val detail: String?,
    val date: String,
    val time: String?,
)

/** A tool mutation reported on [HubIn.ChatReply] so the app can show it with Undo. */
data class HubToolChange(
    val id: String,
    val kind: String,
    val summary: String,
    val undone: Boolean = false,
)

data class HubHealthLogItem(
    val id: String,
    val kind: String,
    val title: String,
    val detail: String?,
    val value: Double?,
    val unit: String?,
    val date: String,
    val time: String?,
    val source: String,
)

/** One med from the hub's history: its name as last written, and when it was last logged. */
data class HubHealthMed(val title: String, val lastAt: String)

data class HubCardSource(val title: String, val url: String, val feed: String, val published: String?)

data class HubCard(
    val id: String,
    val day: String,
    val slotHour: Int,
    val slotLabel: String,
    val topic: String,
    val status: String,
    val title: String,
    val summary: String,
    val sources: List<HubCardSource>,
    val createdAt: String,
    val archivedAt: String?,
)

data class HubHealthPlanItem(
    val id: String,
    val kind: String,
    val title: String,
    val detail: String?,
    val date: String,
    val time: String?,
    val status: String,
    val madeBy: String,
    val scheduleItemId: String?,
)

data class HubHealthCheckin(
    val id: String,
    val kind: String,
    val title: String,
    val body: String,
    val sentAt: String,
    val acked: Boolean = false,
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
        val channel: String = "everything",
    ) : HubIn
    data class ChatMessage(val chatId: String, val messageId: String, val text: String, val channel: String = "everything") : HubIn
    data class FlintStage(val messageId: String, val stage: String, val position: Int?, val channel: String = "everything") : HubIn
    data class ChatDelta(val messageId: String, val text: String, val channel: String = "everything") : HubIn
    data class ChatReply(
        val chatId: String,
        val replyTo: String?,
        val messageId: String,
        val author: String,
        val text: String,
        val dates: List<String> = emptyList(),
        val changes: List<HubToolChange> = emptyList(),
        val channel: String = "everything",
        /** The card this message points at, if any (a card asked for in chat is ready). */
        val cardId: String? = null,
    ) : HubIn
    data class ToolUndone(val id: String, val kind: String? = null, val summary: String? = null) : HubIn
    data class ChatError(val text: String, val clientId: String?, val messageId: String?, val channel: String = "everything") : HubIn
    /** One stored message from a [ChatHistory] page. [author] is the hub's: riley, flint, phone-fast... */
    data class HistoryItem(
        val id: String,
        val chatId: String,
        val author: String,
        val text: String,
        val cardId: String? = null,
    )
    /** A page of older messages, oldest first; [next] goes back as the next request's `before`, null when none are older. */
    data class ChatHistory(val messages: List<HistoryItem>, val next: String?, val channel: String = "everything") : HubIn
    data class FlintState(val state: String) : HubIn
    data class Error(
        val forType: String?,
        val clientId: String?,
        val reason: String?,
        val text: String?,
        val id: String? = null,
    ) : HubIn
    data class Tasks(val items: List<HubTask>) : HubIn
    data class TaskAck(val clientId: String, val task: HubTask, val duplicate: Boolean) : HubIn
    data class TaskChanged(val task: HubTask) : HubIn
    data class TaskDeleted(val id: String) : HubIn
    /** [automatic] is "ok", "unavailable" (a timer couldn't be read) or "off". */
    data class Schedule(val items: List<HubScheduleItem>, val automatic: String) : HubIn
    data class ScheduleAck(val clientId: String, val item: HubScheduleItem, val duplicate: Boolean) : HubIn
    data class ScheduleChanged(val item: HubScheduleItem) : HubIn
    data class ScheduleDeleted(val id: String) : HubIn
    data class HealthSynced(val count: Int) : HubIn
    data class HealthDay(
        val date: String,
        val plan: List<HubHealthPlanItem>,
        val logs: List<HubHealthLogItem>,
        val checkins: List<HubHealthCheckin>,
    ) : HubIn
    data class HealthLogAck(val clientId: String, val entry: HubHealthLogItem) : HubIn
    /** The meds ever logged, newest first, one per name: the answer to [HubOut.HealthMedsGet]. */
    data class HealthMeds(val meds: List<HubHealthMed>) : HubIn
    data class HealthCheckin(
        val id: String,
        val kind: String,
        val title: String,
        val body: String,
        val date: String,
        val sentAt: String,
    ) : HubIn
    data class Pong(val t: Long?) : HubIn
    data class VoicePartial(val clientId: String, val text: String) : HubIn
    data class VoiceFinal(val clientId: String, val text: String) : HubIn
    data class VoiceSay(val messageId: String, val seq: Int, val audio: ByteArray, val last: Boolean) : HubIn
    data class VoiceError(val clientId: String?, val text: String, val reason: String) : HubIn
    data class Cards(val items: List<HubCard>, val freshrss: String) : HubIn
    data class CardChanged(val card: HubCard) : HubIn
    data class CardsArchive(val items: List<HubCard>, val next: String?) : HubIn
    data class CardNew(val card: HubCard) : HubIn
    data class CardDeepProgress(val id: String, val stage: String) : HubIn
    data class CardDeep(
        val id: String,
        val markdown: String?,
        val cached: Boolean,
        val error: String?,
        val gaming: Boolean,
    ) : HubIn
    data class CardPopup(val id: String, val title: String, val summary: String, val score: Int) : HubIn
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
                    channel = o.str("channel") ?: "everything",
                )
                "chat.message" -> ChatMessage(
                    chatId = o.optString("chat_id"),
                    messageId = o.optString("message_id"),
                    text = o.optString("text"),
                    channel = o.str("channel") ?: "everything",
                )
                "flint.stage" -> FlintStage(
                    messageId = o.optString("message_id"),
                    stage = o.optString("stage"),
                    position = if (o.has("position") && !o.isNull("position")) o.optInt("position") else null,
                    channel = o.str("channel") ?: "everything",
                )
                "chat.delta" -> ChatDelta(
                    messageId = o.optString("message_id"),
                    text = o.optString("text"),
                    channel = o.str("channel") ?: "everything",
                )
                "chat.reply" -> ChatReply(
                    chatId = o.optString("chat_id"),
                    replyTo = o.str("reply_to"),
                    messageId = o.optString("message_id"),
                    author = o.optString("author"),
                    text = o.optString("text"),
                    dates = o.optJSONArray("dates").strings(),
                    changes = o.optJSONArray("changes").objects().mapNotNull(::toolChange),
                    channel = o.str("channel") ?: "everything",
                    cardId = o.str("card_id"),
                )
                "tool.undone" -> ToolUndone(o.optString("id"), o.str("kind"), o.str("summary"))
                "chat.history" -> ChatHistory(
                    messages = o.optJSONArray("messages").objects().map {
                        HistoryItem(
                            it.optString("id"), it.optString("chat_id"), it.optString("author"),
                            it.optString("text"), it.str("card_id"),
                        )
                    },
                    next = o.str("next"),
                    channel = o.str("channel") ?: "everything",
                )
                "chat.error" -> ChatError(
                    text = o.optString("text"),
                    clientId = o.str("client_id"),
                    messageId = o.str("message_id"),
                    channel = o.str("channel") ?: "everything",
                )
                "flint.state" -> FlintState(o.optString("state"))
                "error" -> Error(o.str("for"), o.str("client_id"), o.str("reason"), o.str("text"), o.str("id"))
                "tasks" -> Tasks(o.optJSONArray("items").objects().mapNotNull(::task))
                "task.ack" -> task(o.optJSONObject("task"))
                    ?.let { TaskAck(o.optString("client_id"), it, o.optBoolean("duplicate")) } ?: Unknown(type)
                "task.changed" -> task(o.optJSONObject("task"))?.let(::TaskChanged) ?: Unknown(type)
                "task.deleted" -> TaskDeleted(o.optString("id"))
                "schedule" -> Schedule(o.optJSONArray("items").objects().mapNotNull(::item), o.optString("automatic", "off"))
                "schedule.ack" -> item(o.optJSONObject("item"))
                    ?.let { ScheduleAck(o.optString("client_id"), it, o.optBoolean("duplicate")) } ?: Unknown(type)
                "schedule.changed" -> item(o.optJSONObject("item"))?.let(::ScheduleChanged) ?: Unknown(type)
                "schedule.deleted" -> ScheduleDeleted(o.optString("id"))
                "health.synced" -> HealthSynced(o.optInt("count"))
                "health.day" -> HealthDay(
                    date = o.optString("date"),
                    plan = o.optJSONArray("plan").objects().mapNotNull(::healthPlanItem),
                    logs = o.optJSONArray("logs").objects().mapNotNull(::healthLogItem),
                    checkins = o.optJSONArray("checkins").objects().mapNotNull(::healthCheckin),
                )
                "health.meds" -> HealthMeds(
                    o.optJSONArray("meds").objects().map { HubHealthMed(it.optString("title"), it.optString("last_at")) }
                        .filter { it.title.isNotBlank() },
                )
                "health.log.ack" -> healthLogItem(o.optJSONObject("entry"))
                    ?.let { HealthLogAck(o.optString("client_id"), it) } ?: Unknown(type)
                "health.checkin" -> HealthCheckin(
                    id = o.optString("id"),
                    kind = o.optString("kind"),
                    title = o.optString("title"),
                    body = o.optString("body"),
                    date = o.optString("date"),
                    sentAt = o.optString("sent_at"),
                )
                "pong" -> Pong(if (o.has("t") && !o.isNull("t")) o.optLong("t") else null)
                "voice.partial" -> VoicePartial(o.optString("client_id"), o.optString("text"))
                "voice.final" -> VoiceFinal(o.optString("client_id"), o.optString("text"))
                "voice.say" -> VoiceSay(
                    messageId = o.optString("message_id"),
                    seq = o.optInt("seq"),
                    audio = Base64.getDecoder().decode(o.optString("audio")),
                    last = o.optBoolean("last"),
                )
                "voice.error" -> VoiceError(o.str("client_id"), o.optString("text"), o.optString("reason"))
                "cards" -> Cards(o.optJSONArray("items").objects().mapNotNull(::card), o.optString("freshrss", "ok"))
                "cards.changed" -> card(o.optJSONObject("card"))?.let(::CardChanged) ?: Unknown(type)
                "cards.archive" -> CardsArchive(o.optJSONArray("items").objects().mapNotNull(::card), o.str("next"))
                "cards.new" -> card(o.optJSONObject("card"))?.let(::CardNew) ?: Unknown(type)
                "cards.deep.progress" -> CardDeepProgress(o.optString("id"), o.optString("stage"))
                "cards.popup" -> CardPopup(
                    id = o.optString("id"),
                    title = o.optString("title"),
                    summary = o.optString("summary"),
                    score = o.optInt("score"),
                )
                "cards.deep" -> CardDeep(
                    id = o.optString("id"),
                    markdown = o.str("markdown"),
                    cached = o.optBoolean("cached"),
                    error = o.str("error"),
                    gaming = o.optBoolean("gaming"),
                )
                else -> Unknown(type)
            }
        }

        private fun task(o: JSONObject?): HubTask? {
            if (o == null || o.str("id") == null) return null
            return HubTask(
                id = o.optString("id"),
                title = o.optString("title"),
                note = o.str("note"),
                status = o.optString("status"),
                owner = o.optString("owner"),
                updatedAt = o.str("updated_at"),
            )
        }

        private fun item(o: JSONObject?): HubScheduleItem? {
            if (o == null || o.str("id") == null || o.str("date") == null) return null
            return HubScheduleItem(
                id = o.optString("id"),
                kind = o.optString("kind"),
                title = o.optString("title"),
                detail = o.str("detail"),
                date = o.optString("date"),
                time = o.str("time"),
            )
        }

        private fun toolChange(o: JSONObject?): HubToolChange? {
            if (o == null) return null
            val id = o.str("id") ?: return null
            val summary = o.str("summary") ?: return null
            return HubToolChange(
                id = id,
                kind = o.optString("kind"),
                summary = summary,
                undone = o.optBoolean("undone"),
            )
        }

        private fun healthLogItem(o: JSONObject?): HubHealthLogItem? {
            val id = o?.str("id") ?: return null
            val date = o.str("date") ?: return null
            return HubHealthLogItem(
                id = id,
                kind = o.optString("kind"),
                title = o.optString("title"),
                detail = o.str("detail"),
                value = if (o.has("value") && !o.isNull("value")) o.optDouble("value") else null,
                unit = o.str("unit"),
                date = date,
                time = o.str("time"),
                source = o.optString("source", "chat"),
            )
        }

        private fun healthPlanItem(o: JSONObject?): HubHealthPlanItem? {
            val id = o?.str("id") ?: return null
            val date = o.str("date") ?: return null
            return HubHealthPlanItem(
                id = id,
                kind = o.optString("kind"),
                title = o.optString("title"),
                detail = o.str("detail"),
                date = date,
                time = o.str("time"),
                status = o.optString("status", "planned"),
                madeBy = o.optString("made_by", "dreaming"),
                scheduleItemId = o.str("schedule_item_id"),
            )
        }

        private fun card(o: JSONObject?): HubCard? {
            val id = o?.str("id") ?: return null
            return HubCard(
                id = id,
                day = o.optString("day"),
                slotHour = o.optInt("slot_hour"),
                slotLabel = o.optString("slot_label"),
                topic = o.optString("topic"),
                status = o.optString("status", "active"),
                title = o.optString("title"),
                summary = o.optString("summary"),
                sources = o.optJSONArray("source_items").objects().map {
                    HubCardSource(it.optString("title"), it.optString("url"), it.optString("feed"), it.str("published"))
                },
                createdAt = o.optString("created_at"),
                archivedAt = o.str("archived_at"),
            )
        }

        private fun healthCheckin(o: JSONObject?): HubHealthCheckin? {
            val id = o?.str("id") ?: return null
            return HubHealthCheckin(
                id = id,
                kind = o.optString("kind"),
                title = o.optString("title"),
                body = o.optString("body"),
                sentAt = o.optString("sent_at"),
                acked = o.optBoolean("acked"),
            )
        }

        private fun JSONArray?.objects(): List<JSONObject> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

        private fun JSONArray?.strings(): List<String> =
            if (this == null) emptyList() else (0 until length()).mapNotNull {
                if (isNull(it)) null else optString(it).takeIf { s -> s.isNotEmpty() }
            }

        /** A string field, or null when it is missing or JSON null (optString would give "null"). */
        private fun JSONObject.str(key: String): String? =
            if (has(key) && !isNull(key)) optString(key) else null
    }
}

sealed interface HubOut {
    val type: String
    fun fields(o: JSONObject) {}

    /** A message the hub acks by its client id; it waits in [HubClient]'s outbox until then. */
    sealed interface Acked : HubOut { val clientId: String }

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
    data class ChatSend(
        override val clientId: String,
        val text: String,
        val chatId: String?,
        val mode: ChatMode?,
        val channel: String? = null,
    ) : Acked {
        override val type = "chat.send"
        override fun fields(o: JSONObject) {
            o.put("client_id", clientId)
            o.put("text", text)
            if (chatId != null) o.put("chat_id", chatId)
            if (mode != null) o.put("mode", mode.wire)
            if (channel != null) o.put("channel", channel)
        }
    }
    /** A page of messages older than [before] (a hub cursor); null asks for the newest. */
    data class ChatHistory(val before: String?, val limit: Int? = null, val channel: String? = null) : HubOut {
        override val type = "chat.history"
        override fun fields(o: JSONObject) {
            if (before != null) o.put("before", before)
            if (limit != null) o.put("limit", limit)
            if (channel != null) o.put("channel", channel)
        }
    }
    data object TasksList : HubOut { override val type = "tasks.list" }
    data class TaskAdd(override val clientId: String, val title: String) : Acked {
        override val type = "task.add"
        override fun fields(o: JSONObject) {
            o.put("client_id", clientId)
            o.put("title", title)
        }
    }
    data class TaskDone(val id: String, val done: Boolean) : HubOut {
        override val type = "task.done"
        override fun fields(o: JSONObject) {
            o.put("id", id)
            o.put("done", done)
        }
    }
    data class TaskDelete(val id: String) : HubOut {
        override val type = "task.delete"
        override fun fields(o: JSONObject) { o.put("id", id) }
    }
    /** One of Riley's own items. [kind] is the wire name: `reminder`, `due` or `session`. */
    data class ScheduleAdd(
        override val clientId: String,
        val kind: String,
        val title: String,
        /** `YYYY-MM-DD`. */
        val date: String,
        /** `HH:MM`, 24-hour, or null for all day. */
        val time: String?,
    ) : Acked {
        override val type = "schedule.add"
        override fun fields(o: JSONObject) {
            o.put("client_id", clientId)
            o.put("kind", kind)
            o.put("title", title)
            o.put("date", date)
            if (time != null) o.put("time", time)
        }
    }
    /** The hub answers with today and the next six days unless [days] says otherwise. */
    /** Deletes an added item; the hub refuses automatic runs. */
    data class ScheduleDelete(val id: String) : HubOut {
        override val type = "schedule.delete"
        override fun fields(o: JSONObject) { o.put("id", id) }
    }
    data class ScheduleList(val days: Int? = null) : HubOut {
        override val type = "schedule.list"
        override fun fields(o: JSONObject) { if (days != null) o.put("days", days) }
    }
    data class Ping(val t: Long) : HubOut {
        override val type = "ping"
        override fun fields(o: JSONObject) { o.put("t", t) }
    }
    /**
     * A turn the phone already transcribed itself (speech-to-text on the phone). The hub answers it
     * like a typed message and speaks the reply back on this device.
     */
    data class VoiceText(
        val clientId: String,
        val text: String,
        val chatId: String?,
        val mode: ChatMode?,
        val channel: String? = null,
    ) : HubOut {
        override val type = "voice.text"
        override fun fields(o: JSONObject) {
            o.put("client_id", clientId)
            o.put("text", text)
            if (chatId != null) o.put("chat_id", chatId)
            if (mode != null) o.put("mode", mode.wire)
            if (channel != null) o.put("channel", channel)
        }
    }
    data class HealthGet(val date: String? = null) : HubOut {
        override val type = "health.get"
        override fun fields(o: JSONObject) { if (date != null) o.put("date", date) }
    }
    /** Asks for the meds ever logged (newest first, one per name). Answered with `health.meds`. */
    data class HealthMedsGet(val limit: Int? = null) : HubOut {
        override val type = "health.meds.get"
        override fun fields(o: JSONObject) { if (limit != null) o.put("limit", limit) }
    }
    data class HealthLogAdd(
        override val clientId: String,
        val kind: String,
        val title: String,
        val detail: String? = null,
        val value: Double? = null,
        val unit: String? = null,
        val date: String? = null,
        val time: String? = null,
    ) : Acked {
        override val type = "health.log.add"
        override fun fields(o: JSONObject) {
            o.put("client_id", clientId)
            o.put("kind", kind)
            o.put("title", title)
            if (detail != null) o.put("detail", detail)
            if (value != null) o.put("value", value)
            if (unit != null) o.put("unit", unit)
            if (date != null) o.put("date", date)
            if (time != null) o.put("time", time)
        }
    }
    data object CardsList : HubOut { override val type = "cards.list" }
    data class CardsArchive(val id: String) : HubOut {
        override val type = "cards.archive"
        override fun fields(o: JSONObject) { o.put("id", id) }
    }
    data class CardsArchived(val before: String? = null, val limit: Int? = null) : HubOut {
        override val type = "cards.archived"
        override fun fields(o: JSONObject) {
            if (before != null) o.put("before", before)
            if (limit != null) o.put("limit", limit)
        }
    }
    data class CardsDeep(val id: String) : HubOut {
        override val type = "cards.deep"
        override fun fields(o: JSONObject) { o.put("id", id) }
    }
    data object VoiceHush : HubOut { override val type = "voice.hush" }
    data class ToolUndo(val id: String) : HubOut {
        override val type = "tool.undo"
        override fun fields(o: JSONObject) { o.put("id", id) }
    }
    data class HealthSync(val records: List<HealthSyncRecord>) : HubOut {
        override val type = "health.sync"
        override fun fields(o: JSONObject) {
            val arr = JSONArray()
            records.forEach { r ->
                arr.put(JSONObject().apply {
                    put("kind", r.kind)
                    put("external_id", r.externalId)
                    put("title", r.title)
                    if (r.detail != null) put("detail", r.detail)
                    if (r.value != null) put("value", r.value)
                    if (r.unit != null) put("unit", r.unit)
                    put("date", r.date)
                    if (r.time != null) put("time", r.time) else put("time", JSONObject.NULL)
                    put("logged_at", r.loggedAt)
                })
            }
            o.put("records", arr)
        }
    }

    fun encode(): String = JSONObject().put("type", type).also(::fields).toString()
}
