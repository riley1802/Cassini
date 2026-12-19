package dev.riley.jarvis.ui.chat

import android.net.Uri
import dev.riley.jarvis.MainDispatcherRule
import dev.riley.jarvis.data.Attachment
import dev.riley.jarvis.data.Author
import dev.riley.jarvis.data.Channel
import dev.riley.jarvis.data.ChatMessage
import dev.riley.jarvis.data.ChatMode
import dev.riley.jarvis.data.ChatRepository
import dev.riley.jarvis.data.VoiceController
import dev.riley.jarvis.data.VoiceState
import dev.riley.jarvis.data.attachments.AttachmentStore
import dev.riley.jarvis.data.voice.DictationController
import dev.riley.jarvis.data.attachments.CameraTarget
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

class ChatViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private class RecordingChat : ChatRepository {
        val sent = mutableListOf<Pair<String, List<Attachment>>>()
        val sentTo = mutableListOf<Long>()
        val all = MutableStateFlow<List<ChatMessage>>(emptyList())
        override val messages: StateFlow<List<ChatMessage>> = all
        override fun send(channelId: Long, text: String, spoken: Boolean, attachments: List<Attachment>) {
            sent += text to attachments
            sentTo += channelId
        }
        override val mode = MutableStateFlow(ChatMode.Auto)
        override fun setMode(mode: ChatMode) { this.mode.value = mode }
    }

    private class StubVoice : VoiceController {
        val flow = MutableStateFlow(VoiceState())
        override val state: StateFlow<VoiceState> = flow
        override fun start() = flow.update { it.copy(active = true) }
        override fun end() = flow.update { it.copy(active = false) }
        override fun toggleMute() = flow.update { it.copy(muted = !it.muted) }
    }

    private class RecordingStore : AttachmentStore {
        val deleted = mutableListOf<Attachment>()
        override suspend fun import(uri: Uri): Attachment = error("not used")
        override fun newCameraTarget(): CameraTarget = error("not used")
        override suspend fun adoptCameraPhoto(target: CameraTarget): Attachment = error("not used")
        override suspend fun delete(attachment: Attachment) {
            deleted += attachment
        }
    }

    private fun photo(id: Long) = Attachment(id, "photo$id.jpg", "image/jpeg", "/data/photo$id.jpg", 1_000)

    private val chat = RecordingChat()
    private val store = RecordingStore()
    // Built on first use, after the rule has swapped in the test Main dispatcher.
    private val voice = StubVoice()
    private val dictation = RecordingDictation()
    private val vm by lazy { ChatViewModel(chat, voice, store, dictation = dictation) }

    private class RecordingDictation : DictationController {
        private val on = MutableStateFlow(false)
        override val active: StateFlow<Boolean> = on
        override val errors = kotlinx.coroutines.flow.emptyFlow<String>()
        var onText: (String) -> Unit = {}
        var cancels = 0
        var finalText = ""
        override fun start(onText: (String) -> Unit): Boolean {
            this.onText = onText
            on.value = true
            return true
        }
        override fun stop(onFinal: (String) -> Unit) {
            on.value = false
            onFinal(finalText)
        }
        override fun cancel() {
            if (on.value) cancels++
            on.value = false
        }
    }

    @Test fun `the mic button dictates into the box after what is already there, then stops`() {
        vm.onDraftChange("Remind me to")
        vm.toggleDictation()
        assertTrue(vm.dictating.value)
        dictation.onText("call the")
        assertEquals("Remind me to call the", vm.draft.value)
        dictation.onText("call the dentist")
        assertEquals("Remind me to call the dentist", vm.draft.value)
        dictation.finalText = "call the dentist tomorrow."
        vm.toggleDictation()
        assertFalse(vm.dictating.value)
        assertEquals("Remind me to call the dentist tomorrow.", vm.draft.value)
        // Nothing was sent: dictation only fills the box.
        assertTrue(chat.sent.isEmpty())
    }

    @Test fun `dictating into an empty box starts with the words and no stray space`() {
        vm.toggleDictation()
        dictation.onText("hello")
        assertEquals("hello", vm.draft.value)
    }

    @Test fun `typing or sending stops dictation and keeps the box`() {
        vm.toggleDictation()
        dictation.onText("hello there")
        vm.onDraftChange("hello there friend")
        assertFalse(vm.dictating.value)
        assertEquals("hello there friend", vm.draft.value)

        vm.toggleDictation()
        dictation.onText("more")
        assertTrue(vm.send())
        assertFalse(vm.dictating.value)
        assertEquals("hello there friend more", chat.sent.last().first)
    }

    @Test fun `starting a live chat stops dictation, and in a live chat the mic button does not dictate`() {
        vm.toggleDictation()
        vm.startVoice()
        assertFalse(vm.dictating.value)
        assertTrue(vm.voiceState.value.active)
        vm.toggleDictation()
        assertFalse(vm.dictating.value)
    }

    @Test fun `joinSpoken puts one space between the box and the words`() {
        assertEquals("a b", joinSpoken("a", "b"))
        assertEquals("a b", joinSpoken("a   ", "  b "))
        assertEquals("b", joinSpoken("", "b"))
        assertEquals("a", joinSpoken("a", "   "))
    }

    @Test fun `empty draft is not sent`() {
        vm.onDraftChange("   ")
        assertFalse(vm.send())
        assertTrue(chat.sent.isEmpty())
    }

    @Test fun `a spaces-only draft is cleared so the hint comes back`() {
        vm.onDraftChange("   ")
        assertFalse(vm.send())
        assertEquals("", vm.draft.value)
    }

    @Test fun `spaces with an attachment still send the attachment`() {
        vm.addImports(listOf(suspend { photo(1) }))
        vm.onDraftChange("   ")
        assertTrue(vm.send())
        assertEquals(listOf("" to listOf(photo(1))), chat.sent)
    }

    @Test fun `text is trimmed, sent and the draft cleared`() {
        vm.onDraftChange("  hello  ")
        assertTrue(vm.send())
        assertEquals(listOf("hello" to emptyList<Attachment>()), chat.sent)
        assertEquals("", vm.draft.value)
    }

    @Test fun `picked items land in the composer and go out with the message`() {
        vm.addImports(listOf(suspend { photo(1) }, suspend { photo(2) }))
        assertEquals(listOf(1L, 2L), vm.pending.value.map { it.id })

        assertTrue("attachments alone can be sent", vm.send())
        assertEquals(listOf(1L, 2L), chat.sent.single().second.map { it.id })
        assertTrue(vm.pending.value.isEmpty())
    }

    @Test fun `removing an attachment drops it and deletes its copy`() {
        vm.addImports(listOf(suspend { photo(1) }, suspend { photo(2) }))
        vm.remove(vm.pending.value.first())
        assertEquals(listOf(2L), vm.pending.value.map { it.id })
        assertEquals(listOf(1L), store.deleted.map { it.id })
    }

    @Test fun `send waits while an import is still copying`() {
        val gate = CompletableDeferred<Attachment>()
        vm.addImports(listOf(suspend { gate.await() }))
        assertEquals(1, vm.importing.value)
        vm.onDraftChange("look at this")
        assertFalse(vm.send())

        gate.complete(photo(7))
        assertEquals(0, vm.importing.value)
        assertTrue(vm.send())
        assertEquals(7L, chat.sent.single().second.single().id)
    }

    @Test fun `a failed import shows an error and adds nothing`() {
        vm.addImports(listOf(suspend { throw IOException("unreadable") }))
        assertTrue(vm.pending.value.isEmpty())
        assertEquals(0, vm.importing.value)
        assertEquals("Couldn't add that file", vm.error.value)
        vm.clearError()
        assertNull(vm.error.value)
    }

    @Test fun `voice controls pass through`() {
        vm.startVoice()
        assertTrue(vm.voiceState.value.active)
        vm.toggleMute()
        assertTrue(vm.voiceState.value.muted)
        vm.endVoice()
        assertFalse(vm.voiceState.value.active)
    }

    @Test fun `only the open channel's messages show`() {
        val home = ChatMessage(1, Channel.EVERYTHING_ID, Author.User, "in everything")
        val other = ChatMessage(2, 42L, Author.User, "in another channel")
        chat.all.value = listOf(home, other)
        assertEquals(listOf(home), vm.messages.value)

        vm.selectChannel(42L)
        assertEquals(listOf(other), vm.messages.value)
    }

    @Test fun `messages go to the open channel`() {
        vm.onDraftChange("first")
        vm.send()
        vm.selectChannel(42L)
        vm.onDraftChange("second")
        vm.send()
        assertEquals(listOf(Channel.EVERYTHING_ID, 42L), chat.sentTo)
    }

    @Test fun `size labels`() {
        assertEquals("512 B", formatSize(512))
        assertEquals("12 KB", formatSize(12_345))
        assertEquals("3.4 MB", formatSize(3_400_000))
    }

    @Suppress("unused") private val keepAuthor = Author.User
}
