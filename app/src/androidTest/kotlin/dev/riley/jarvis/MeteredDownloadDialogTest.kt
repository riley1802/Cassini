package dev.riley.jarvis

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.riley.jarvis.data.voice.SpeechModel
import dev.riley.jarvis.ui.settings.MeteredDownloadDialog
import dev.riley.jarvis.ui.theme.JarvisTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MeteredDownloadDialogTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun asksWithTheSizeAndAnswersYesOrNotNow() {
        val answers = mutableListOf<String>()
        rule.setContent {
            JarvisTheme {
                MeteredDownloadDialog(SpeechModel.Small, onAllow = { answers += "yes" }, onDecline = { answers += "no" })
            }
        }
        rule.onNodeWithTag("meteredDialog").assertIsDisplayed()
        rule.onNodeWithText("Download Moonshine v2 Small?").assertIsDisplayed()
        rule.onNodeWithText("It's 143 MB and you're not on Wi-Fi. Download it over mobile data?").assertIsDisplayed()
        rule.onNodeWithTag("meteredDecline").performClick()
        rule.onNodeWithTag("meteredAllow").performClick()
        assertEquals(listOf("no", "yes"), answers)
    }
}
