package dev.riley.jarvis.data.hub

import dev.riley.jarvis.data.Author
import dev.riley.jarvis.data.Channel
import dev.riley.jarvis.data.ChatMode
import dev.riley.jarvis.data.ReplySteps
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
}
