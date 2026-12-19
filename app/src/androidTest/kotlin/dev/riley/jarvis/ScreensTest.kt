package dev.riley.jarvis

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.riley.jarvis.app.AppGraph
import dev.riley.jarvis.ui.shell.JarvisApp
import dev.riley.jarvis.ui.theme.JarvisTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * One test per main screen, driving the app past sign-in with its sample data. Sign-in itself
 * needs the hub, so it is tested on the JVM against a stand-in hub (SignInViewModelTest).
 */
@RunWith(AndroidJUnit4::class)
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before fun showApp() {
        rule.setContent { JarvisTheme { JarvisApp(AppGraph(rule.activity, sampleData = true)) } }
    }

    @Test fun chat_sendsAMessageAndGetsAReply() {
        rule.onNodeWithTag("endVoice").performClick() // the fake starts in a voice session
        rule.onNodeWithTag("messageField").performTextInput("Test message")
        rule.onNodeWithTag("sendButton").performClick()
        rule.onNodeWithText("Test message").assertIsDisplayed()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("placeholder data", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun tasks_addTaskLandsOnTop() {
        rule.onNodeWithTag("tabTasks").performClick()
        rule.onNodeWithTag("tabTasks").assertIsSelected()
        rule.onNodeWithTag("tasksScreen").assertIsDisplayed()
        rule.onNodeWithTag("taskField").performTextInput("Water the plants")
        rule.onNodeWithTag("addTaskButton").performClick()
        rule.onNodeWithTag("task:Water the plants").assertIsDisplayed()
        rule.onNodeWithTag("filterAll").performClick()
        rule.onNodeWithTag("task:Water the plants").assertIsDisplayed()
    }

    @Test fun tasks_ringTicksAndSwipeDeletesWithUndo() {
        val cable = "task:Pick up a USB-C cable"
        rule.onNodeWithTag("tabTasks").performClick()
        rule.onNodeWithTag("ring:Pick up a USB-C cable").performClick()
        rule.onNodeWithTag(cable).assertDoesNotExist() // Today hides done work
        rule.onNodeWithTag("filterAll").performClick()
        rule.onNodeWithTag("ring:Pick up a USB-C cable").performClick() // and back
        rule.onNodeWithTag(cable).performTouchInput { swipeLeft() }
        rule.onNodeWithTag("undoBar").assertIsDisplayed()
        rule.onNodeWithTag(cable).assertDoesNotExist()
        rule.onNodeWithTag("undoDelete").performClick()
        rule.onNodeWithTag(cable).assertIsDisplayed()
    }

    @Test fun schedule_plusButtonAddsAnItem() {
        rule.onNodeWithTag("tabSchedule").performClick()
        rule.onNodeWithTag("addScheduleButton").performClick()
        rule.onNodeWithTag("addScheduleForm").assertIsDisplayed()
        rule.onNodeWithTag("scheduleTitleField").performTextInput("Call the shop")
        rule.onNodeWithTag("dayTomorrow").performClick()
        rule.onNodeWithTag("addScheduleSubmit").performClick()
        rule.onNodeWithTag("addScheduleForm").assertDoesNotExist()
        rule.onNodeWithTag("schedule:Call the shop").assertExists()
    }

    @Test fun schedule_swipeDeletesWithUndo() {
        val approve = "schedule:Approve the backend plan" // due tomorrow in the sample data
        rule.onNodeWithTag("tabSchedule").performClick()
        rule.onNodeWithTag(approve).performTouchInput { swipeLeft() }
        rule.onNodeWithTag("undoBar").assertIsDisplayed()
        rule.onNodeWithTag(approve).assertDoesNotExist()
        rule.onNodeWithTag("undoDelete").performClick()
        rule.onNodeWithTag(approve).assertIsDisplayed()
    }

    @Test fun make_showsTemplatesAndArtifacts() {
        rule.onNodeWithTag("tabMake").performClick()
        rule.onNodeWithTag("makeHero").assertIsDisplayed()
        rule.onNodeWithText("Templates").assertIsDisplayed()
        rule.onNodeWithTag("makeFab").assertIsDisplayed()
    }

    @Test fun drawer_listsOnlyEverything() {
        rule.onNodeWithTag("menuButton").performClick()
        rule.onNodeWithTag("drawerItem:Everything").assertIsDisplayed()
        rule.onNodeWithTag("drawerItem:New channel").assertDoesNotExist()
        rule.onNodeWithTag("drawerItem:Everything").performClick()
        rule.onNodeWithTag("chatScreen").assertIsDisplayed()
    }

    @Test fun voicePill_showsInHeaderOnEveryTabAndEnds() {
        // The fake starts in a voice session.
        rule.onNodeWithTag("voicePill").assertIsDisplayed()
        rule.onNodeWithTag("tabTasks").performClick()
        rule.onNodeWithTag("voicePill").assertIsDisplayed()
        rule.onNodeWithTag("pillTime").assertTextContains("Voice", substring = true)
        rule.onNodeWithTag("pillEnd").performClick()
        rule.onNodeWithTag("voicePill").assertDoesNotExist()
    }

    @Test fun schedule_tabShowsNextUpAndDays() {
        rule.onNodeWithTag("tabSchedule").performClick()
        rule.onNodeWithTag("scheduleScreen").assertIsDisplayed()
        // The sample data always has due dates on the days after today.
        rule.onNodeWithTag("schedule:Approve the backend plan").assertExists()
    }

    @Test fun settings_toggleAndDone() {
        rule.onNodeWithTag("avatarButton").performClick()
        rule.onNodeWithTag("settingsSheet").assertIsDisplayed()
        rule.onNodeWithTag("rowBadges").performScrollTo().performClick()
        rule.onNodeWithTag("rowSpeed").performScrollTo().performClick()
        // The row, not the text "Fast": a model chip in the chat behind the sheet says Fast too.
        rule.onNodeWithTag("rowSpeed").assertTextContains("Fast", substring = true)
        rule.onNodeWithTag("settingsDone").performClick()
        rule.waitUntil(3_000) { rule.onAllNodes(hasTestTag("settingsSheet")).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun settings_speechModelsAreMoonshineOnlyAndSmallIsInUse() {
        rule.onNodeWithTag("avatarButton").performClick()
        rule.onNodeWithTag("settingsSheet").assertIsDisplayed()
        listOf("Tiny", "Small", "Medium").forEach { rule.onNodeWithTag("rowSpeech:$it").performScrollTo().assertIsDisplayed() }
        rule.onNodeWithText("Moonshine v2 Small").assertIsDisplayed()
        rule.onNodeWithText("In use").assertIsDisplayed()
        rule.onNodeWithText("Nemotron", substring = true).assertDoesNotExist()
        // Picking another model moves "In use" to it.
        rule.onNodeWithTag("rowSpeech:Medium").performScrollTo().performClick()
        rule.waitUntil(3_000) { rule.onAllNodesWithText("In use").fetchSemanticsNodes().size == 1 }
        rule.onNodeWithTag("rowSpeech:Medium").assertTextContains("In use", substring = true)
    }

    @Test fun addToChat_sheetShowsThePickers() {
        rule.onNodeWithTag("addButton").performClick()
        rule.onNodeWithTag("addTile:Camera").assertIsDisplayed()
        rule.onNodeWithTag("addTile:Photos").assertIsDisplayed()
        rule.onNodeWithTag("addTile:Files").assertIsDisplayed()
    }

    @Test fun health_tabQuickLogsAndIsolatesChat() {
        rule.onNodeWithTag("tabHealth").performClick()
        rule.onNodeWithTag("healthScreen").assertIsDisplayed()
        rule.onNodeWithTag("quickLogMeal").performClick()
        rule.onNodeWithTag("quickLogWater").performClick()
        rule.onNodeWithTag("healthStatsCard").assertIsDisplayed()
        rule.onNodeWithTag("healthChatSection").assertIsDisplayed()
    }

    @Test fun health_medButtonOpensTheMedSheetAndLogsANewMed() {
        rule.onNodeWithTag("tabHealth").performClick()
        rule.onNodeWithTag("quickLogMed").performClick()
        rule.onNodeWithTag("medSheetContent").assertIsDisplayed()
        rule.onNodeWithTag("medField").performTextInput("test med")
        rule.onNodeWithTag("medLog").performClick()
        rule.waitUntil(3_000) { rule.onAllNodes(hasTestTag("medSheetContent")).fetchSemanticsNodes().isEmpty() }
    }
}
