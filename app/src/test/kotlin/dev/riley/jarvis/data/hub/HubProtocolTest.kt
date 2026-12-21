package dev.riley.jarvis.data.hub

import dev.riley.jarvis.data.ChatMode
import dev.riley.jarvis.data.health.HealthSyncRecord
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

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

    @Test
    fun readsTasksAsTheHubSendsThem() {
        val f = HubIn.parse(
            """{"type":"tasks","items":[{"id":"8b1f","title":"Buy milk","note":null,"status":"todo",
               "owner":"riley","by":"riley","created_at":"2026-12-03T20:30:00.5+00:00",
               "updated_at":"2026-12-03T20:30:00.5+00:00","done_at":null}, 7]}""",
        ) as HubIn.Tasks
        val t = f.items.single()
        assertEquals(HubTask("8b1f", "Buy milk", null, "todo", "riley", "2026-12-03T20:30:00.5+00:00"), t)

        val ack = HubIn.parse(
            """{"type":"task.ack","client_id":"c1","task":{"id":"8b1f","title":"x","status":"todo","owner":"riley"},"duplicate":true}""",
        ) as HubIn.TaskAck
        assertTrue(ack.duplicate)
        assertEquals("c1", ack.clientId)
        assertEquals(HubIn.TaskDeleted("8b1f"), HubIn.parse("""{"type":"task.deleted","id":"8b1f"}"""))
        // A task event with no task in it is not acted on.
        assertTrue(HubIn.parse("""{"type":"task.changed"}""") is HubIn.Unknown)
    }

    @Test
    fun readsScheduleAsTheHubSendsIt() {
        val f = HubIn.parse(
            """{"type":"schedule","from":"2026-12-03","to":"2026-12-09","automatic":"ok","items":[
               {"id":"run:nix-gc:2026-12-07T00:00","kind":"automatic","title":"Nix cleanup","date":"2026-12-07",
                "time":"00:00","detail":null,"unit":"nix-gc","by":"desktop"},
               {"id":"u1","kind":"due","title":"Paper","detail":"HIST 1302","date":"2026-12-04","time":null,"by":"riley"}]}""",
        ) as HubIn.Schedule
        assertEquals("ok", f.automatic)
        assertEquals(HubScheduleItem("u1", "due", "Paper", "HIST 1302", "2026-12-04", null), f.items[1])
        assertEquals("00:00", f.items[0].time)
    }

    @Test
    fun errorsCarryTheIdTheyWereAbout() {
        val e = HubIn.parse("""{"type":"error","for":"task.delete","client_id":null,"id":"t1","text":"That task is gone."}""") as HubIn.Error
        assertEquals("t1", e.id)
        assertNull(e.clientId)
    }

    @Test
    fun writesTaskAndScheduleMessages() {
        assertEquals("""{"type":"tasks.list"}""", HubOut.TasksList.encode())
        val add = JSONObject(HubOut.TaskAdd("c1", "Buy milk").encode())
        assertEquals("task.add", add.getString("type"))
        assertEquals("c1", add.getString("client_id"))
        assertEquals("Buy milk", add.getString("title"))
        val done = JSONObject(HubOut.TaskDone("t1", false).encode())
        assertFalse(done.getBoolean("done"))
        assertEquals("t1", JSONObject(HubOut.TaskDelete("t1").encode()).getString("id"))
        assertFalse(JSONObject(HubOut.ScheduleList().encode()).has("days"))
        assertEquals(14, JSONObject(HubOut.ScheduleList(14).encode()).getInt("days"))
        val timed = JSONObject(HubOut.ScheduleAdd("c2", "reminder", "Call", "2026-12-04", "15:00").encode())
        assertEquals("schedule.add", timed.getString("type"))
        assertEquals("c2", timed.getString("client_id"))
        assertEquals("reminder", timed.getString("kind"))
        assertEquals("2026-12-04", timed.getString("date"))
        assertEquals("15:00", timed.getString("time"))
        assertFalse(JSONObject(HubOut.ScheduleAdd("c3", "due", "Essay", "2026-12-08", null).encode()).has("time"))
        val del = JSONObject(HubOut.ScheduleDelete("u9").encode())
        assertEquals("schedule.delete", del.getString("type"))
        assertEquals("u9", del.getString("id"))
    }

    @Test
    fun voiceMessagesRoundTrip() {
        val text = JSONObject(HubOut.VoiceText("c", "what time is it", null, ChatMode.Flint).encode())
        assertEquals("voice.text", text.getString("type"))
        assertEquals("what time is it", text.getString("text"))
        assertEquals("flint", text.getString("mode"))
        assertFalse(text.has("chat_id"))
        assertFalse(text.has("channel"))
        assertEquals("health", JSONObject(HubOut.VoiceText("c", "x", "chat1", null, "health").encode()).getString("channel"))
        assertEquals("voice.hush", HubOut.VoiceHush.encode().let { JSONObject(it).getString("type") })

        val audio = Base64.getEncoder().encodeToString(byteArrayOf(9))
        val say = HubIn.parse(
            """{"type":"voice.say","message_id":"m","seq":1,"audio":"$audio","last":true}""",
        ) as HubIn.VoiceSay
        assertEquals("m", say.messageId)
        assertEquals(1, say.seq)
        assertTrue(say.last)
        assertArrayEquals(byteArrayOf(9), say.audio)

        val err = HubIn.parse(
            """{"type":"voice.error","client_id":"c","text":"I didn't hear anything.","reason":"empty"}""",
        ) as HubIn.VoiceError
        assertEquals("empty", err.reason)
        assertEquals("I didn't hear anything.", err.text)
        val partial = HubIn.parse("""{"type":"voice.partial","client_id":"c","text":"what"}""") as HubIn.VoicePartial
        assertEquals("what", partial.text)
    }

    @Test
    fun aHistoryPageIsParsedOldestFirstWithItsCursor() {
        val page = HubIn.parse(
            """{"type":"chat.history","messages":[
                {"id":"a","chat_id":"c","author":"riley","text":"hi","at":"2026-12-01T12:00:00+00:00"},
                {"id":"b","chat_id":"c","author":"flint","text":"hello","at":"2026-12-01T12:01:00+00:00"}],
                "next":"2026-12-01T12:00:00+00:00|a"}""",
        ) as HubIn.ChatHistory
        assertEquals(listOf("a", "b"), page.messages.map { it.id })
        assertEquals(listOf("riley", "flint"), page.messages.map { it.author })
        assertEquals("2026-12-01T12:00:00+00:00|a", page.next)
        val last = HubIn.parse("""{"type":"chat.history","messages":[],"next":null}""") as HubIn.ChatHistory
        assertTrue(last.messages.isEmpty())
        assertEquals(null, last.next)
    }

    @Test
    fun aHistoryRequestCarriesOnlyWhatItIsGiven() {
        assertEquals("""{"type":"chat.history"}""", HubOut.ChatHistory(null).encode())
        val withBoth = org.json.JSONObject(HubOut.ChatHistory("c-1", 30).encode())
        assertEquals("chat.history", withBoth.getString("type"))
        assertEquals("c-1", withBoth.getString("before"))
        assertEquals(30, withBoth.getInt("limit"))
    }

    @Test
    fun readsChatReplyDatesWhenPresent() {
        val cited = HubIn.parse(
            """{"type":"chat.reply","chat_id":"c","reply_to":"m","message_id":"r","author":"flint",
                "text":"On Dec 3.","dates":["2026-12-03","2026-12-08"]}""",
        ) as HubIn.ChatReply
        assertEquals(listOf("2026-12-03", "2026-12-08"), cited.dates)

        val plain = HubIn.parse(
            """{"type":"chat.reply","chat_id":"c","reply_to":"m","message_id":"r","author":"flint","text":"Hi."}""",
        ) as HubIn.ChatReply
        assertEquals(emptyList<String>(), plain.dates)
        assertEquals(emptyList<HubToolChange>(), plain.changes)
    }

    @Test
    fun readsToolChangesAndToolUndoRoundTrip() {
        val reply = HubIn.parse(
            """{"type":"chat.reply","chat_id":"c","reply_to":"m","message_id":"r","author":"flint",
                "text":"Added.","changes":[{"id":"ch1","kind":"task.add","summary":"Added task: Buy milk","undone":false}]}""",
        ) as HubIn.ChatReply
        assertEquals(listOf(HubToolChange("ch1", "task.add", "Added task: Buy milk", false)), reply.changes)

        val undone = HubIn.parse("""{"type":"tool.undone","id":"ch1","kind":"task.add","summary":"Added task: Buy milk"}""") as HubIn.ToolUndone
        assertEquals("ch1", undone.id)
        assertEquals("task.add", undone.kind)

        val out = JSONObject(HubOut.ToolUndo("ch1").encode())
        assertEquals("tool.undo", out.getString("type"))
        assertEquals("ch1", out.getString("id"))

        val morning = HubIn.parse(
            """{"type":"chat.reply","chat_id":"c","reply_to":null,"message_id":"m-dream","author":"dreaming",
                "text":"Good morning, Sir.","changes":[{"id":"d1","kind":"file.edit","summary":"Updated user.md: tea","undone":false}]}""",
        ) as HubIn.ChatReply
        assertNull(morning.replyTo)
        assertEquals("dreaming", morning.author)
        assertEquals("d1", morning.changes.single().id)
    }

    @Test
    fun readsTheCardIdOnAReadyMessageAndInHistory() {
        val ready = HubIn.parse(
            """{"type":"chat.reply","chat_id":"c","channel":"everything","reply_to":null,"message_id":"m9",
                "author":"flint","text":"Your card about Rust is ready: Rust 2026","card_id":"card-1"}""",
        ) as HubIn.ChatReply
        assertNull(ready.replyTo)
        assertEquals("card-1", ready.cardId)

        val plain = HubIn.parse(
            """{"type":"chat.reply","chat_id":"c","reply_to":"m","message_id":"r","author":"flint","text":"Hi."}""",
        ) as HubIn.ChatReply
        assertNull(plain.cardId)

        val history = HubIn.parse(
            """{"type":"chat.history","channel":"everything","next":null,"messages":[
                {"id":"a","chat_id":"c","author":"flint","text":"Ready.","at":"2026-12-20T10:00:00Z","card_id":"card-1"},
                {"id":"b","chat_id":"c","author":"riley","text":"hi","at":"2026-12-20T09:00:00Z"}]}""",
        ) as HubIn.ChatHistory
        assertEquals(listOf("card-1", null), history.messages.map { it.cardId })
    }

    @Test
    fun healthSyncMessagesRoundTrip() {
        val out = JSONObject(
            HubOut.HealthSync(
                listOf(
                    HealthSyncRecord(
                        kind = "steps",
                        externalId = "steps:2026-12-17",
                        title = "5,100 steps",
                        detail = null,
                        value = 5100.0,
                        unit = "steps",
                        date = "2026-12-17",
                        time = null,
                        loggedAt = "2026-12-17T20:00:00Z",
                    ),
                ),
            ).encode(),
        )
        assertEquals("health.sync", out.getString("type"))
        val rec = out.getJSONArray("records").getJSONObject(0)
        assertEquals("steps:2026-12-17", rec.getString("external_id"))
        assertEquals(5100.0, rec.getDouble("value"), 0.0)
        assertTrue(rec.isNull("time"))

        val ack = HubIn.parse("""{"type":"health.synced","count":1}""") as HubIn.HealthSynced
        assertEquals(1, ack.count)
    }

    @Test
    fun healthTabMessagesAndChannelScopeRoundTrip() {
        val getOut = JSONObject(HubOut.HealthGet("2026-12-17").encode())
        assertEquals("health.get", getOut.getString("type"))
        assertEquals("2026-12-17", getOut.getString("date"))

        val addOut = JSONObject(HubOut.HealthLogAdd("c-h", "water", "Water", value = 16.0, unit = "oz").encode())
        assertEquals("health.log.add", addOut.getString("type"))
        assertEquals("water", addOut.getString("kind"))
        assertEquals(16.0, addOut.getDouble("value"), 0.0)

        val day = HubIn.parse(
            """{"type":"health.day","date":"2026-12-17",
               "plan":[{"id":"p1","kind":"meal","title":"Lunch","detail":null,"date":"2026-12-17","time":"12:30","status":"planned","made_by":"dreaming","schedule_item_id":"s1"}],
               "logs":[{"id":"l1","kind":"meal","title":"Breakfast","detail":null,"value":null,"unit":null,"date":"2026-12-17","time":"08:15","source":"button"}],
               "checkins":[]}""",
        ) as HubIn.HealthDay
        assertEquals("2026-12-17", day.date)
        assertEquals("Lunch", day.plan.single().title)
        assertEquals("Breakfast", day.logs.single().title)

        val logAck = HubIn.parse(
            """{"type":"health.log.ack","client_id":"c-h","entry":{"id":"l2","kind":"water","title":"Water","date":"2026-12-17","time":"10:00","source":"button"}}""",
        ) as HubIn.HealthLogAck
        assertEquals("c-h", logAck.clientId)
        assertEquals("l2", logAck.entry.id)

        val hSend = JSONObject(HubOut.ChatSend("c1", "ate", chatId = null, mode = ChatMode.Flint, channel = "health").encode())
        assertEquals("health", hSend.getString("channel"))
        val hHist = JSONObject(HubOut.ChatHistory(null, 30, channel = "health").encode())
        assertEquals("health", hHist.getString("channel"))
        val hReply = HubIn.parse(
            """{"type":"chat.reply","chat_id":"ch-h","channel":"health","reply_to":"m1","message_id":"r1","author":"flint","text":"Logged."}""",
        ) as HubIn.ChatReply
        assertEquals("health", hReply.channel)
    }

    @Test
    fun medHistoryRequestAndAnswerRoundTrip() {
        val out = JSONObject(HubOut.HealthMedsGet().encode())
        assertEquals("health.meds.get", out.getString("type"))
        assertFalse(out.has("limit"))
        assertEquals(5, JSONObject(HubOut.HealthMedsGet(5).encode()).getInt("limit"))

        val answer = HubIn.parse(
            """{"type":"health.meds","meds":[{"title":"2 ibuprofen","last_at":"2026-12-18T15:00:00Z"},""" +
                """{"title":"vitamin d","last_at":"2026-12-12T14:00:00Z"},{"title":"  ","last_at":"x"}]}""",
        ) as HubIn.HealthMeds
        assertEquals(listOf("2 ibuprofen", "vitamin d"), answer.meds.map { it.title })
        assertEquals("2026-12-18T15:00:00Z", answer.meds.first().lastAt)
        assertTrue((HubIn.parse("""{"type":"health.meds"}""") as HubIn.HealthMeds).meds.isEmpty())
    }

    @Test
    fun cardsMessagesRoundTrip() {
        assertEquals("cards.list", JSONObject(HubOut.CardsList.encode()).getString("type"))
        assertEquals("c1", JSONObject(HubOut.CardsArchive("c1").encode()).getString("id"))
        val listed = HubIn.parse(
            """{"type":"cards","freshrss":"ok","items":[{"id":"c1","day":"2026-12-19","slot_hour":15,
               "slot_label":"3 PM","topic":"homelab","status":"active","title":"T","summary":"S",
               "source_items":[{"title":"Src","url":"https://example.test","feed":"Feed","published":null}],
               "created_at":"2026-12-19T21:00:00Z","archived_at":null}]}""",
        ) as HubIn.Cards
        assertEquals("T", listed.items.single().title)
        assertEquals("ok", listed.freshrss)
        val deep = HubIn.parse("""{"type":"cards.deep","id":"c1","markdown":"Page","cached":false}""") as HubIn.CardDeep
        assertEquals("Page", deep.markdown)
        val popup = HubIn.parse(
            """{"type":"cards.popup","id":"c1","title":"Self-host release","summary":"Version 2 is out.","score":9}""",
        ) as HubIn.CardPopup
        assertEquals("c1", popup.id)
        assertEquals("Self-host release", popup.title)
        assertEquals("Version 2 is out.", popup.summary)
        assertEquals(9, popup.score)
    }
}
