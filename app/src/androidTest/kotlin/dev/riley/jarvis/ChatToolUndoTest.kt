package dev.riley.jarvis

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.riley.jarvis.data.Author
import dev.riley.jarvis.data.Channel
import dev.riley.jarvis.data.ChatMessage
import dev.riley.jarvis.data.ToolChange
import dev.riley.jarvis.data.VoiceState
import dev.riley.jarvis.ui.chat.ChatScreen
import dev.riley.jarvis.ui.theme.JarvisTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatToolUndoTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun replyShowsChangeLineAndUndoButton() {
        val undoneCalls = mutableListOf<String>()
        rule.setContent {
            JarvisTheme {
                ChatScreen(
                    messages = listOf(
                        ChatMessage(
                            id = 1L,
                            channelId = Channel.EVERYTHING_ID,
                            author = Author.Jarvis,
                            text = "Added it to your tasks.",
                            changes = listOf(
                                ToolChange("ch-1", "task.add", "Added task: Buy milk", undone = false),
                                ToolChange("ch-2", "schedule.add", "Added reminder: Dentist", undone = true),
                            ),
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
                    onUndoChange = { undoneCalls += it },
                )
            }
        }

        rule.onNodeWithTag("toolChangeLine:ch-1").assertIsDisplayed().assertTextEquals("Added task: Buy milk")
        rule.onNodeWithTag("undoChange:ch-1").assertIsDisplayed().performClick()
        assertEquals(listOf("ch-1"), undoneCalls)

        rule.onNodeWithTag("toolChangeLine:ch-2").assertIsDisplayed().assertTextEquals("Added reminder: Dentist")
        rule.onNodeWithTag("toolChangeUndone:ch-2").assertIsDisplayed().assertTextEquals("Undone")
        rule.onNodeWithTag("undoChange:ch-2").assertDoesNotExist()
    }

    @Test fun morningDreamSummaryShowsEachChangeWithUndoPerLine() {
        val undoneCalls = mutableListOf<String>()
        rule.setContent {
            JarvisTheme {
                ChatScreen(
                    messages = listOf(
                        ChatMessage(
                            id = 2L,
                            channelId = Channel.EVERYTHING_ID,
                            author = Author.Jarvis,
                            text = "Good morning, Sir. Here's what I updated while dreaming:\n- Updated user.md: tea\n- Updated opinions.md: rust",
                            changes = listOf(
                                ToolChange("d1", "file.edit", "Updated user.md: tea", undone = false),
                                ToolChange("d2", "file.edit", "Updated opinions.md: rust", undone = false),
                            ),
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
                    onUndoChange = { undoneCalls += it },
                )
            }
        }

        rule.onNodeWithTag("toolChangeLine:d1").assertIsDisplayed().assertTextEquals("Updated user.md: tea")
        rule.onNodeWithTag("toolChangeLine:d2").assertIsDisplayed().assertTextEquals("Updated opinions.md: rust")
        rule.onNodeWithTag("undoChange:d1").performClick()
        rule.onNodeWithTag("undoChange:d2").performClick()
        assertEquals(listOf("d1", "d2"), undoneCalls)
    }
}
