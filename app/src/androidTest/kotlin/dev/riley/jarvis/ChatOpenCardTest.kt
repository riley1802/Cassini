package dev.riley.jarvis

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.riley.jarvis.data.Author
import dev.riley.jarvis.data.Channel
import dev.riley.jarvis.data.ChatMessage
import dev.riley.jarvis.data.VoiceState
import dev.riley.jarvis.ui.chat.ChatScreen
import dev.riley.jarvis.ui.theme.JarvisTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatOpenCardTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun aCardReadyMessageShowsOpenCardAndTapOpensThatCard() {
        val opened = mutableListOf<String>()
        rule.setContent {
            JarvisTheme {
                ChatScreen(
                    messages = listOf(
                        ChatMessage(
                            id = 1L,
                            channelId = Channel.EVERYTHING_ID,
                            author = Author.Jarvis,
                            text = "Your card about Rust is ready: Rust 2026",
                            cardId = "card-1",
                        ),
                        ChatMessage(
                            id = 2L,
                            channelId = Channel.EVERYTHING_ID,
                            author = Author.Jarvis,
                            text = "A plain answer.",
                        ),
                    ),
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
                    onOpenCard = { opened += it },
                )
            }
        }

        rule.onNodeWithTag("openCard:card-1").assertIsDisplayed().performClick()
        assertEquals(listOf("card-1"), opened)
        rule.onNodeWithTag("openCard:null").assertDoesNotExist()
    }
}
