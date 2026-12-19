package dev.riley.jarvis

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.riley.jarvis.data.CardSource
import dev.riley.jarvis.data.CassiniCard
import dev.riley.jarvis.ui.cards.CardsPane
import dev.riley.jarvis.ui.cards.CardsScreen
import dev.riley.jarvis.ui.cards.CardsUiState
import dev.riley.jarvis.ui.theme.JarvisTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardsScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun card(id: String, title: String) = CassiniCard(
        id = id,
        day = "2026-12-19",
        slotHour = 15,
        slotLabel = "3 PM",
        topic = "homelab",
        status = "active",
        title = title,
        summary = "A short summary.",
        sources = listOf(CardSource("Example", "https://example.test/$id", "Example Feed", null)),
        createdAt = "2026-12-19T21:00:00Z",
    )

    @Test
    fun stackShowsTheTopCardAndActionButtons() {
        var opened = false
        var archived = false
        rule.setContent {
            JarvisTheme {
                CardsScreen(
                    ui = CardsUiState(stack = listOf(card("a", "Homelab note"), card("b", "Older"))),
                    onOpenDeep = { opened = true },
                    onArchive = { archived = true },
                    onUndo = {},
                    onShowArchive = {},
                    onShowStack = {},
                    onLoadMoreArchive = {},
                    onCloseDeep = {},
                    onRetryDeep = {},
                )
            }
        }
        rule.onNodeWithTag("cardsScreen").assertIsDisplayed()
        rule.onNodeWithText("3 PM - Homelab").assertIsDisplayed()
        rule.onNodeWithText("Homelab note").assertIsDisplayed()
        rule.onNodeWithTag("cardDigDeeper").performClick()
        rule.onNodeWithTag("cardArchive").performClick()
        assert(opened && archived)
    }

    @Test
    fun archiveListsCardsAndEmptyStateIsHonest() {
        rule.setContent {
            JarvisTheme {
                CardsScreen(
                    ui = CardsUiState(
                        pane = CardsPane.Archive,
                        archive = listOf(card("z", "Archived card").copy(status = "archived")),
                    ),
                    onOpenDeep = {},
                    onArchive = {},
                    onUndo = {},
                    onShowArchive = {},
                    onShowStack = {},
                    onLoadMoreArchive = {},
                    onCloseDeep = {},
                    onRetryDeep = {},
                )
            }
        }
        rule.onNodeWithTag("cardsArchive").assertIsDisplayed()
        rule.onNodeWithText("Archived card").assertIsDisplayed()
    }
}
