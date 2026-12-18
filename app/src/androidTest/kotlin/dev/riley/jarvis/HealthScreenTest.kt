package dev.riley.jarvis

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.riley.jarvis.data.FakeHealthRepository
import dev.riley.jarvis.data.HealthEntryKind
import dev.riley.jarvis.data.HealthLogItem
import dev.riley.jarvis.data.HealthPlanEntry
import dev.riley.jarvis.data.HealthPlanStatus
import dev.riley.jarvis.data.HealthStats
import dev.riley.jarvis.ui.health.HealthScreen
import dev.riley.jarvis.ui.health.HealthUiState
import dev.riley.jarvis.ui.health.HealthViewModel
import dev.riley.jarvis.ui.theme.JarvisTheme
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
    fun quickLogButtonsAndTimelineAndStatsRenderConditionally() {
        val day = LocalDate.of(2026, 12, 17)
        val repo = FakeHealthRepository(day)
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
                    onQuickMeal = { repo.quickLog(HealthEntryKind.Meal, "Meal") },
                    onQuickSnack = { repo.quickLog(HealthEntryKind.Snack, "Snack") },
                    onQuickWater = { repo.quickLog(HealthEntryKind.Water, "Water", value = 16.0, unit = "oz") },
                    onConnectHealthConnect = { connectedClicked = true },
                    chatContent = { Text("Health chat ready") },
                )
            }
        }

        rule.onNodeWithTag("healthScreen").assertIsDisplayed()
        rule.onNodeWithTag("quickLogMeal").assertIsDisplayed()
        rule.onNodeWithTag("quickLogSnack").assertIsDisplayed()
        rule.onNodeWithTag("quickLogWater").assertIsDisplayed()
        rule.onNodeWithTag("healthConnectButton").performClick()
        assertTrue(connectedClicked)
        rule.onNodeWithTag("healthStatsCard").assertIsDisplayed()
        rule.onNodeWithText("4,820 steps · 7h 30m sleep").assertIsDisplayed()
        rule.onNodeWithTag("plan:p1").assertExists()
        rule.onNodeWithTag("log:l1").assertExists()
        rule.onNodeWithText("Health chat ready").assertIsDisplayed()
    }
}
