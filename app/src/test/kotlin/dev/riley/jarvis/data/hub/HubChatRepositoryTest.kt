package dev.riley.jarvis.data.hub

import dev.riley.jarvis.data.Author
import dev.riley.jarvis.data.Channel
import dev.riley.jarvis.data.ChatMode
import dev.riley.jarvis.data.ReplySteps
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HubChatRepositoryTest {
    private class MemoryIds(var id: String? = null) : ChatIdStore {
        override fun load() = id
        override fun save(chatId: String) { id = chatId }
    }

    private val frames = MutableSharedFlow<HubIn>(extraBufferCapacity = 64)
    private val sent = mutableListOf<HubOut.ChatSend>()
    private val ids = MemoryIds()

    private fun ack(send: HubOut.ChatSend, route: String = "flint") =
        HubIn.ChatAck(send.clientId, "chat-1", "m1", route, null, duplicate = false)

    @Test
    fun aVoiceFinalIsHisMessageAndTheAckFindsIt() = runTest(UnconfinedTestDispatcher()) {
        val repo = HubChatRepository(frames, { sent += it }, ids, backgroundScope)
        frames.emit(HubIn.VoiceFinal("c-voice", "What time is it?"))
        val mine = repo.messages.value.single()
        assertEquals(Author.User, mine.author)
        assertEquals("What time is it?", mine.text)
        assertTrue(mine.spoken)
        frames.emit(HubIn.ChatAck("c-voice", "chat-1", "m-voice", "flint", "flint-test", duplicate = false))
        assertEquals("chat-1", ids.id)
        assertEquals(1, repo.messages.value.size)
    }

    @Test
    fun aFlintAnswerShowsItsStagesThenStreams() = runTest(UnconfinedTestDispatcher()) {
        val repo = HubChatRepository(frames, { sent += it }, ids, backgroundScope)
        repo.setMode(ChatMode.Flint)
        repo.send(Channel.EVERYTHING_ID, "  what's up  ")
        assertEquals("what's up", sent.single().text)
        assertEquals(ChatMode.Flint, sent.single().mode)

        frames.emit(ack(sent.single()))
        assertEquals("chat-1", ids.id)
        frames.emit(HubIn.FlintStage("m1", "loading", null))
        val pending = repo.messages.value.last()
        assertEquals(Author.Jarvis, pending.author)
        assertTrue(pending.pending)
        assertEquals("Loading model", pending.text)

        frames.emit(HubIn.ChatDelta("m1", "Not"))
        frames.emit(HubIn.ChatDelta("m1", " much."))
        assertEquals("Not much.", repo.messages.value.last().text)
        assertFalse(repo.messages.value.last().pending)

        frames.emit(HubIn.ChatReply("chat-1", "m1", "r1", "flint", "Not much."))
        assertEquals(2, repo.messages.value.size)
    }

    @Test
    fun theNextSendUsesTheHubsChatId() = runTest(UnconfinedTestDispatcher()) {
        val repo = HubChatRepository(frames, { sent += it }, ids, backgroundScope)
        repo.send(Channel.EVERYTHING_ID, "one")
        frames.emit(ack(sent[0]))
        repo.send(Channel.EVERYTHING_ID, "two")
        assertEquals(null, sent[0].chatId)
        assertEquals("chat-1", sent[1].chatId)
    }

    @Test
    fun aPhoneRouteSaysTheAppCantAnswerItYet() = runTest(UnconfinedTestDispatcher()) {
        val repo = HubChatRepository(frames, { sent += it }, ids, backgroundScope)
        repo.send(Channel.EVERYTHING_ID, "hi")
        frames.emit(ack(sent.single(), route = "phone"))
        assertTrue(repo.messages.value.last().text.contains("Set this chat to Flint"))
    }

    @Test
    fun anErrorReplacesThePendingBubble() = runTest(UnconfinedTestDispatcher()) {
        val repo = HubChatRepository(frames, { sent += it }, ids, backgroundScope)
        repo.send(Channel.EVERYTHING_ID, "hi")
        frames.emit(ack(sent.single()))
        frames.emit(HubIn.FlintStage("m1", "starting", null))
        frames.emit(HubIn.ChatError("Minty didn't answer within 30 seconds.", null, "m1"))
        val last = repo.messages.value.last()
        assertEquals("Minty didn't answer within 30 seconds.", last.text)
        assertFalse(last.pending)
        assertEquals(2, repo.messages.value.size)
    }

    @Test
    fun queuedSaysHowManyAreAhead() {
        assertEquals("Queued, you're next", HubChatRepository.stageLabel("queued", 1))
        assertEquals("Queued, 2 ahead of you", HubChatRepository.stageLabel("queued", 3))
    }

    @Test
    fun eachStageIsTimedForTheStatusLine() = runTest(UnconfinedTestDispatcher()) {
        var clock = 1_000L
        val repo = HubChatRepository(frames, { sent += it }, ids, backgroundScope, now = { clock })
        repo.send(Channel.EVERYTHING_ID, "hello")
        frames.emit(ack(sent.single()))

        frames.emit(HubIn.FlintStage("m1", "starting", null))
        clock += 2
        frames.emit(HubIn.FlintStage("m1", "loading", null))
        clock += 4_100
        // Waiting: the line shows the stage still running and its time so far.
        assertEquals("Loading model 4 s", ReplySteps.live(repo.messages.value.last().steps, clock))

        clock += 11_100
        frames.emit(HubIn.FlintStage("m1", "thinking", null))
        clock += 2_800
        frames.emit(HubIn.FlintStage("m1", "writing", null))
        clock += 250
        frames.emit(HubIn.ChatDelta("m1", "Hello!"))

        val reply = repo.messages.value.last()
        assertFalse(reply.pending)
        assertTrue(reply.steps.all { it.endedAt != null })
        // Answered: only the stages that took half a second or more.
        assertEquals("Loading model 15 s · Thinking 3 s", ReplySteps.summary(reply.steps))
    }

    // ---------------------------------------------------------------- scroll-up history

    private val asked = mutableListOf<HubOut.ChatHistory>()
    private var socketUp = true

    private fun historyRepo(scope: kotlinx.coroutines.CoroutineScope) = HubChatRepository(
        frames, { sent += it }, ids, scope, requestHistory = { asked += it; socketUp },
    )

    private fun item(id: String, author: String, text: String) = HubIn.HistoryItem(id, "chat-1", author, text)

    @Test
    fun olderMessagesGoAboveWhatIsShownAndAskForTheNewestFirst() = runTest(UnconfinedTestDispatcher()) {
        val repo = historyRepo(backgroundScope)
        repo.send(Channel.EVERYTHING_ID, "live")
        repo.loadOlder()
        assertEquals(listOf(HubOut.ChatHistory(null, HubChatRepository.HISTORY_PAGE)), asked)
        assertTrue(repo.loadingOlder.value)

        frames.emit(HubIn.ChatHistory(listOf(item("h1", "riley", "old q"), item("h2", "flint", "old a")), next = "cursor-1"))
        assertEquals(listOf("old q", "old a", "live"), repo.messages.value.map { it.text })
        assertEquals(listOf(Author.User, Author.Jarvis, Author.User), repo.messages.value.map { it.author })
        assertFalse(repo.loadingOlder.value)
    }

    @Test
    fun theNextPageStartsWhereTheLastEnded() = runTest(UnconfinedTestDispatcher()) {
        val repo = historyRepo(backgroundScope)
        repo.loadOlder()
        frames.emit(HubIn.ChatHistory(listOf(item("h3", "riley", "c")), next = "cursor-1"))
        repo.loadOlder()
        assertEquals("cursor-1", asked[1].before)
        frames.emit(HubIn.ChatHistory(listOf(item("h1", "riley", "a"), item("h2", "flint", "b")), next = null))
        assertEquals(listOf("a", "b", "c"), repo.messages.value.map { it.text })
    }

    @Test
    fun onceTheHubHasNothingOlderItIsNotAskedAgain() = runTest(UnconfinedTestDispatcher()) {
        val repo = historyRepo(backgroundScope)
        repo.loadOlder()
        frames.emit(HubIn.ChatHistory(emptyList(), next = null))
        repo.loadOlder()
        assertEquals(1, asked.size)
    }

    @Test
    fun aMessageAlreadyOnScreenIsNotShownTwice() = runTest(UnconfinedTestDispatcher()) {
        val repo = historyRepo(backgroundScope)
        repo.send(Channel.EVERYTHING_ID, "live question")
        frames.emit(HubIn.ChatAck(sent.single().clientId, "chat-1", "m1", "flint", null, duplicate = false))
        frames.emit(HubIn.ChatReply("chat-1", "m1", "r1", "flint", "live answer"))
        repo.loadOlder()
        frames.emit(HubIn.ChatHistory(
            listOf(item("h0", "riley", "older"), item("m1", "riley", "live question"), item("r1", "flint", "live answer")),
            next = null,
        ))
        assertEquals(listOf("older", "live question", "live answer"), repo.messages.value.map { it.text })
    }

    @Test
    fun askingWhileAPageIsOnItsWayDoesNothing() = runTest(UnconfinedTestDispatcher()) {
        val repo = historyRepo(backgroundScope)
        repo.loadOlder()
        repo.loadOlder()
        repo.loadOlder()
        assertEquals(1, asked.size)
    }

    @Test
    fun aDownSocketOrAnErrorEndsTheWaitSoRidingAgainTries() = runTest(UnconfinedTestDispatcher()) {
        val repo = historyRepo(backgroundScope)
        socketUp = false
        repo.loadOlder()
        assertFalse(repo.loadingOlder.value)
        socketUp = true
        repo.loadOlder()
        assertTrue(repo.loadingOlder.value)
        frames.emit(HubIn.Error("chat.history", null, null, "unknown message type", null))
        assertFalse(repo.loadingOlder.value)
        repo.loadOlder()
        assertEquals(3, asked.size)
    }

    @Test
    fun aPageThatNeverComesStopsWaitingAfterAWhile() = runTest(UnconfinedTestDispatcher()) {
        val repo = historyRepo(backgroundScope)
        repo.loadOlder()
        assertTrue(repo.loadingOlder.value)
        advanceTimeBy(HubChatRepository.HISTORY_WAIT_MS + 1)
        assertFalse(repo.loadingOlder.value)
    }

    @Test
    fun searchingStageAndReplyDatesShowInStatusAndCaption() = runTest(UnconfinedTestDispatcher()) {
        var clock = 1_000L
        val repo = HubChatRepository(frames, { sent += it }, ids, backgroundScope, now = { clock })
        repo.send(Channel.EVERYTHING_ID, "when did we pick Titanium?")
        frames.emit(ack(sent.single()))

        frames.emit(HubIn.FlintStage("m1", "searching", null))
        val searching = repo.messages.value.last()
        assertTrue(searching.pending)
        assertEquals("Searching old messages", searching.text)
        clock += 1_200
        assertEquals("Searching old messages 1 s", ReplySteps.live(searching.steps, clock))

        frames.emit(HubIn.ChatDelta("m1", "Dec 3."))
        frames.emit(HubIn.ChatReply("chat-1", "m1", "r1", "flint", "Dec 3.", listOf("2026-12-08", "2026-12-03")))
        val reply = repo.messages.value.last()
        assertFalse(reply.pending)
        assertEquals(listOf("2026-12-08", "2026-12-03"), reply.sourceDates)
        assertEquals("from Dec 3 · Searching old messages 1 s", ReplySteps.caption(reply.steps, reply.sourceDates))
    }

    @Test
    fun replyChangesShowAndUndoMarksThemUndone() = runTest(UnconfinedTestDispatcher()) {
        val out = mutableListOf<HubOut>()
        var socketOk = true
        val repo = HubChatRepository(frames, { sent += it }, ids, backgroundScope, sendOut = { out += it; socketOk })
        repo.send(Channel.EVERYTHING_ID, "add buy milk")
        frames.emit(ack(sent.single()))

        frames.emit(
            HubIn.ChatReply(
                "chat-1", "m1", "r1", "flint", "Added it.",
                changes = listOf(HubToolChange("ch-1", "task.add", "Added task: Buy milk", false)),
            ),
        )
        val change = repo.messages.value.last().changes.single()
        assertEquals("Added task: Buy milk", change.summary)
        assertFalse(change.undone)

        // When offline, undo reverts pending and does not stay stuck.
        socketOk = false
        repo.undoChange("ch-1")
        assertFalse(repo.messages.value.last().changes.single().undoPending)

        // When online, undo sends tool.undo and waits for tool.undone.
        socketOk = true
        repo.undoChange("ch-1")
        assertTrue(repo.messages.value.last().changes.single().undoPending)
        assertEquals(HubOut.ToolUndo("ch-1"), out.last())

        frames.emit(HubIn.ToolUndone("ch-1", "task.add", "Added task: Buy milk"))
        val done = repo.messages.value.last().changes.single()
        assertTrue(done.undone)
        assertFalse(done.undoPending)
    }

    @Test
    fun morningDreamSummaryLandsAsFirstMessageWithPerLineUndo() = runTest(UnconfinedTestDispatcher()) {
        val out = mutableListOf<HubOut>()
        val repo = HubChatRepository(frames, { sent += it }, ids, backgroundScope, sendOut = { out += it; true })

        frames.emit(
            HubIn.ChatReply(
                chatId = "chat-dream",
                replyTo = null,
                messageId = "msg-dream",
                author = "dreaming",
                text = "Good morning, Sir. Here's what I updated while dreaming:\n- Updated user.md: tea\n- Updated opinions.md (add): rust",
                changes = listOf(
                    HubToolChange("d1", "file.edit", "Updated user.md: tea", false),
                    HubToolChange("d2", "file.edit", "Updated opinions.md (add): rust", false),
                ),
            ),
        )
        assertEquals("chat-dream", ids.id)
        val first = repo.messages.value.single()
        assertEquals(Author.Jarvis, first.author)
        assertEquals(2, first.changes.size)

        repo.undoChange("d2")
        assertEquals(HubOut.ToolUndo("d2"), out.single())
        frames.emit(HubIn.ToolUndone("d2", "file.edit", "Updated opinions.md (add): rust"))
        assertFalse(repo.messages.value.single().changes[0].undone)
        assertTrue(repo.messages.value.single().changes[1].undone)
    }

    @Test
    fun aCardReadyMessageKeepsItsCardIdLiveAndFromHistory() = runTest(UnconfinedTestDispatcher()) {
        val repo = HubChatRepository(frames, { sent += it }, ids, backgroundScope, requestHistory = { true })
        frames.emit(
            HubIn.ChatReply(
                chatId = "chat-1", replyTo = null, messageId = "ready-1", author = "flint",
                text = "Your card about Rust is ready: Rust 2026", cardId = "card-1",
            ),
        )
        val live = repo.messages.value.single()
        assertEquals(Author.Jarvis, live.author)
        assertEquals("card-1", live.cardId)

        repo.loadOlder(Channel.EVERYTHING_ID)
        frames.emit(
            HubIn.ChatHistory(
                listOf(
                    HubIn.HistoryItem("old-0", "chat-1", "riley", "make me a card about Go"),
                    HubIn.HistoryItem("old-1", "chat-1", "flint", "Your card about Go is ready: Go 2", "card-0"),
                ),
                next = null,
            ),
        )
        assertEquals(listOf(null, "card-0", "card-1"), repo.messages.value.map { it.cardId })
    }

    @Test
    fun healthAndEverythingChannelsStayIsolatedAndLoadHistorySeparately() = runTest(UnconfinedTestDispatcher()) {
        val histRequests = mutableListOf<HubOut.ChatHistory>()
        val repo = HubChatRepository(
            frames = frames,
            sendChat = { sent += it },
            chatIds = ids,
            scope = backgroundScope,
            requestHistory = { histRequests += it; true },
        )

        repo.send(Channel.EVERYTHING_ID, "normal question")
        frames.emit(HubIn.ChatAck(sent[0].clientId, "chat-e", "me-1", "flint", null, false, channel = "everything"))

        repo.send(Channel.HEALTH_ID, "slept poorly")
        assertEquals("health", sent[1].channel)
        assertEquals(null, sent[1].chatId)
        frames.emit(HubIn.ChatAck(sent[1].clientId, "chat-h", "mh-1", "flint", null, false, channel = "health"))
        frames.emit(HubIn.ChatReply("chat-h", "mh-1", "rh-1", "flint", "Rest well tonight.", channel = "health"))

        assertEquals(1, repo.messages.value.count { it.channelId == Channel.EVERYTHING_ID })
        assertEquals(2, repo.messages.value.count { it.channelId == Channel.HEALTH_ID })
        assertEquals("chat-e", repo.currentChatId(Channel.EVERYTHING_ID))
        assertEquals("chat-h", repo.currentChatId(Channel.HEALTH_ID))

        repo.loadOlder(Channel.HEALTH_ID)
        assertEquals("health", histRequests.single().channel)
        frames.emit(
            HubIn.ChatHistory(
                messages = listOf(HubIn.HistoryItem("old-h", "chat-h", "riley", "past health log")),
                next = null,
                channel = "health",
            ),
        )
        assertTrue(repo.messages.value.any { it.channelId == Channel.HEALTH_ID && it.text == "past health log" })
        assertFalse(repo.messages.value.any { it.channelId == Channel.EVERYTHING_ID && it.text == "past health log" })
    }
}
