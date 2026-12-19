package dev.riley.jarvis

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpRect
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.riley.jarvis.data.VoiceState
import dev.riley.jarvis.ui.chat.ChatScreen
import dev.riley.jarvis.ui.theme.JarvisTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Riley's rule for the message bar: whatever mode it is in, nothing moves. The mic and the live /
 * X / send button each keep one fixed place and size, and the text box keeps its own.
 */
@RunWith(AndroidJUnit4::class)
class MessageBarTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private var voice by mutableStateOf(VoiceState())
    private var draft by mutableStateOf("")
    private var dictating by mutableStateOf(false)
    private val log = mutableListOf<String>()

    private fun show() = rule.setContent {
        JarvisTheme {
            ChatScreen(
                messages = emptyList(),
                draft = draft,
                voice = voice,
                channelName = null,
                pending = emptyList(),
                importing = 0,
                error = null,
                onRemoveAttachment = {},
                onDismissError = {},
                onDraftChange = { draft = it },
                onSend = { log += "send" },
                onAdd = {},
                onStartVoice = { log += "live"; voice = VoiceState(active = true) },
                onToggleMute = { log += "mute"; voice = voice.copy(muted = !voice.muted) },
                onEndVoice = { log += "cancel live"; voice = VoiceState() },
                dictating = dictating,
                onToggleDictation = { log += "dictate"; dictating = !dictating },
            )
        }
    }

    private fun bounds(tag: String): DpRect = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    /** The slot-two button is whichever of live, X or send is showing. */
    private fun slotTwo(): String = listOf("startVoice", "endVoice", "sendButton").first {
        rule.onAllNodes(androidx.compose.ui.test.hasTestTag(it)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun nothingInTheBarMovesInAnyMode() {
        show()
        rule.waitForIdle()
        val mic = bounds("micButton")
        val slot = bounds("startVoice")
        val field = bounds("messageField")
        val add = bounds("addButton")

        fun same(mode: String) {
            rule.waitForIdle()
            assertEquals("$mode: mic moved", mic, bounds("micButton"))
            assertEquals("$mode: live/X/send moved", slot, bounds(slotTwo()))
            assertEquals("$mode: text box moved", field, bounds("messageField"))
            assertEquals("$mode: plus moved", add, bounds("addButton"))
        }

        // Dictating (mic on).
        rule.onNodeWithTag("micButton").performClick()
        same("dictating")
        rule.onNodeWithTag("micButton").performClick()
        same("dictation off")
        // Text in the box: Send takes the live button's place.
        draft = "hello"
        same("with text")
        draft = ""
        // Live chat: the X is where live was; the mic mutes.
        rule.onNodeWithTag("startVoice").performClick()
        same("live")
        rule.onNodeWithTag("micButton").performClick()
        same("live, muted")
        rule.onNodeWithTag("micButton").performClick()
        same("live, unmuted")
        rule.onNodeWithTag("endVoice").performClick()
        same("back to idle")
    }

    @Test fun theMicTogglesDictationAndMutesInALiveChat() {
        show()
        rule.onNodeWithTag("micButton").assertContentDescriptionEquals("Dictate")
        rule.onNodeWithTag("micButton").performClick()
        rule.onNodeWithTag("micButton").assertContentDescriptionEquals("Stop dictating")
        rule.onNodeWithTag("micButton").performClick()
        rule.onNodeWithTag("micButton").assertContentDescriptionEquals("Dictate")

        rule.onNodeWithTag("startVoice").performClick()
        rule.onNodeWithTag("startVoice").assertDoesNotExist()
        rule.onNodeWithTag("endVoice").assertIsDisplayed().assertContentDescriptionEquals("Cancel live chat")
        rule.onNodeWithTag("micButton").assertContentDescriptionEquals("Mute")
        rule.onNodeWithTag("micButton").performClick()
        rule.onNodeWithTag("micButton").assertContentDescriptionEquals("Unmute")
        rule.onNodeWithTag("endVoice").performClick()
        rule.onNodeWithTag("startVoice").assertIsDisplayed()
        rule.onNodeWithTag("micButton").assertContentDescriptionEquals("Dictate")
        assertEquals(listOf("dictate", "dictate", "live", "mute", "cancel live"), log)
    }
}
