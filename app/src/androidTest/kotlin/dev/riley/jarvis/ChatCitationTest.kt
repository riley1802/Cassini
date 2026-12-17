package dev.riley.jarvis

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.riley.jarvis.data.Author
import dev.riley.jarvis.data.Channel
import dev.riley.jarvis.data.ChatMessage
import dev.riley.jarvis.data.ReplyStep
import dev.riley.jarvis.data.VoiceState
import dev.riley.jarvis.ui.chat.ChatScreen
import dev.riley.jarvis.ui.theme.JarvisTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatCitationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun show(message: ChatMessage) {
        rule.setContent {
            JarvisTheme {
                ChatScreen(
                    messages = listOf(message),
                    draft = "",
                    voice = VoiceState(),
                    channelName = null,
                    pending = emptyList(),
                    importing = 0,
                    error = null,
                    onRemoveAttachment = {},
                    onDismissError = {},
                    onDraftChange = {},
                    onSend = {},
                    onAdd = {},
                    onStartVoice = {},
                    onToggleMute = {},
                    onEndVoice = {},
                )
            }
        }
    }

    @Test fun replyShowsOldestSourceDateAtFrontOfReplySteps() {
        show(
            ChatMessage(
                id = 1L,
                channelId = Channel.EVERYTHING_ID,
                author = Author.Jarvis,
                text = "You picked Titanium.",
                steps = listOf(ReplyStep("Searching old messages", 0L, 1_100L)),
                sourceDates = listOf("2026-12-09", "2026-12-03"),
            ),
        )
        rule.onNodeWithTag("replySteps").assertIsDisplayed()
        rule.onNodeWithTag("replySteps").assertTextEquals("from Dec 3 · Searching old messages 1 s")
    }

    @Test fun pendingSearchingShowsSearchingOldMessages() {
        show(
            ChatMessage(
                id = 2L,
                channelId = Channel.EVERYTHING_ID,
                author = Author.Jarvis,
                text = "Searching old messages",
                pending = true,
                steps = listOf(ReplyStep("Searching old messages", System.currentTimeMillis())),
            ),
        )
        rule.onNodeWithTag("bubblePending").assertIsDisplayed()
        rule.onNodeWithTag("bubblePending").assertTextContains("Searching old messages", substring = true)
    }
}
