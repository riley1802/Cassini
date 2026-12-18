package dev.riley.jarvis

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import dev.riley.jarvis.ui.health.HealthLogButtons
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.riley.jarvis.data.HealthEntryKind
import dev.riley.jarvis.data.HealthLogItem
import dev.riley.jarvis.data.HealthPlanEntry
import dev.riley.jarvis.data.HealthPlanStatus
import dev.riley.jarvis.data.HealthStats
import dev.riley.jarvis.ui.health.HealthScreen
import dev.riley.jarvis.ui.health.HealthUiState
import dev.riley.jarvis.ui.health.HealthViewModel
import dev.riley.jarvis.ui.theme.JarvisTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
class HealthScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun timelineAndStatsRenderConditionally() {
        val day = LocalDate.of(2026, 12, 17)
        val timeline = HealthViewModel.buildTimeline(
            plan = listOf(
                HealthPlanEntry("p1", HealthEntryKind.Meal, "Lunch", "Balanced bowl", day, LocalTime.of(12, 30), HealthPlanStatus.Planned, "dreaming"),
            ),
            logs = listOf(
                HealthLogItem("l1", HealthEntryKind.Water, "Water", null, 16.0, "oz", day, LocalTime.of(9, 0)),
            ),
        )
        var connectedClicked = false
        val ui = HealthUiState(
            date = day,
            timeline = timeline,
            stats = HealthStats(steps = 4820L, sleepLabel = "7h 30m sleep"),
            synced = true,
            needsHealthConnectPermission = true,
        )
        rule.setContent {
            JarvisTheme {
                HealthScreen(
                    ui = ui,
                    onConnectHealthConnect = { connectedClicked = true },
                    chatContent = { Text("Health chat ready") },
                )
            }
        }

        rule.onNodeWithTag("healthScreen").assertIsDisplayed()
        // The old + Meal / + Snack / + Water pills are gone from the top, and the plan box is up there.
        rule.onNodeWithTag("quickLogMeal").assertDoesNotExist()
        rule.onNodeWithTag("healthTimeline").assertIsDisplayed()
        rule.onNodeWithTag("healthConnectButton").performClick()
        assertTrue(connectedClicked)
        rule.onNodeWithTag("healthStatsCard").assertIsDisplayed()
        rule.onNodeWithText("4,820 steps · 7h 30m sleep").assertIsDisplayed()
        rule.onNodeWithTag("plan:p1").assertExists()
        rule.onNodeWithTag("log:l1").assertExists()
        rule.onNodeWithText("Health chat ready").assertIsDisplayed()
    }

    @Test
    fun fourRoundLogButtonsStandInOneColumnAndEachDoesItsJob() {
        val calls = mutableListOf<String>()
        rule.setContent {
            JarvisTheme {
                HealthLogButtons(
                    room = 400.dp,
                    onWater = { calls += "water" },
                    onSnack = { calls += "snack" },
                    onMeal = { calls += "meal" },
                    onMed = { calls += "med" },
                )
            }
        }
        val tags = listOf("quickLogWater", "quickLogSnack", "quickLogMeal", "quickLogMed")
        val bounds = tags.map { rule.onNodeWithTag(it).assertIsDisplayed().getUnclippedBoundsInRoot() }
        // Same size circles, one straight column (same left edge), top to bottom in that order.
        assertTrue(bounds.all { it.width == bounds[0].width && it.height == bounds[0].width })
        assertTrue(bounds.all { it.left == bounds[0].left })
        assertTrue(bounds.zipWithNext().all { (a, b) -> a.top < b.top })
        // Evenly spaced.
        val gaps = bounds.zipWithNext().map { (a, b) -> b.top - a.bottom }
        assertTrue(gaps.all { it == gaps[0] })

        tags.forEach { rule.onNodeWithTag(it).performClick() }
        assertEquals(listOf("water", "snack", "meal", "med"), calls)
    }

    @Test
    fun logButtonsAreLeftOutWhenThereIsNoRoomForThem() {
        rule.setContent {
            JarvisTheme { HealthLogButtons(room = 100.dp, onWater = {}, onSnack = {}, onMeal = {}, onMed = {}) }
        }
        rule.onNodeWithTag("healthLogButtons").assertDoesNotExist()
    }
}
