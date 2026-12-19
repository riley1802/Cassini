package dev.riley.jarvis.ui.cards

import dev.riley.jarvis.MainDispatcherRule
import dev.riley.jarvis.data.CardSource
import dev.riley.jarvis.data.CassiniCard
import dev.riley.jarvis.data.FakeCardsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CardsViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private fun card(id: String, title: String = "Title $id") = CassiniCard(
        id = id,
        day = "2026-12-19",
        slotHour = 15,
        slotLabel = "3 PM",
        topic = "homelab",
        status = "active",
        title = title,
        summary = "Summary $id",
        sources = listOf(CardSource("Src", "https://example.test/$id", "Feed", null)),
        createdAt = "2026-12-19T21:00:00Z",
    )

    @Test
    fun swipeRightOpensDeepPage() {
        val repo = FakeCardsRepository(listOf(card("a")))
        repo.deepPages["a"] = "Deep A"
        val vm = CardsViewModel(repo, undoMs = 50)
        vm.openDeep(repo.active.value.first())
        assertEquals("Deep A", vm.ui.value.deepMarkdown)
        assertEquals("a", vm.ui.value.deepCard?.id)
    }

    @Test
    fun swipeLeftHoldsForUndoThenArchives() {
        val repo = FakeCardsRepository(listOf(card("a"), card("b")))
        val vm = CardsViewModel(repo, undoMs = 40)
        val top = vm.ui.value.stack.first()
        vm.archive(top)
        assertEquals("a", vm.ui.value.held?.id)
        assertTrue(vm.ui.value.stack.none { it.id == "a" })
        vm.undo()
        assertNull(vm.ui.value.held)
        assertEquals("a", vm.ui.value.stack.first().id)
        vm.archive(vm.ui.value.stack.first())
        main.dispatcher.scheduler.advanceTimeBy(41)
        assertNull(vm.ui.value.held)
        assertTrue(repo.archived.value.any { it.id == "a" })
        assertTrue(vm.ui.value.stack.none { it.id == "a" })
    }

    @Test
    fun archivePagingLoadsTheNextPage() {
        val first = card("old1").copy(status = "archived")
        val second = card("old2").copy(status = "archived")
        val repo = FakeCardsRepository()
        repo.archivePages = listOf(listOf(first), listOf(second))
        val vm = CardsViewModel(repo)
        vm.showArchive()
        assertEquals(listOf("old1"), vm.ui.value.archive.map { it.id })
        assertTrue(vm.ui.value.archiveHasMore)
        vm.loadMoreArchive()
        assertEquals(listOf("old1", "old2"), vm.ui.value.archive.map { it.id })
    }

    @Test
    fun cardsNewInsertsOnTop() {
        val repo = FakeCardsRepository(listOf(card("a")))
        val vm = CardsViewModel(repo)
        vm.insertLive(card("n", "New card"))
        assertEquals("n", vm.ui.value.stack.first().id)
        assertEquals("New card", vm.ui.value.stack.first().title)
    }

    @Test
    fun emptyStatesTellTheTruth() {
        val offline = CardsViewModel(FakeCardsRepository(hubOnline = false))
        assertEquals("Hub offline", offline.ui.value.emptyText)
        val unset = CardsViewModel(FakeCardsRepository(freshrss = "not_set_up"))
        assertEquals("FreshRSS isn't set up on the hub", unset.ui.value.emptyText)
        val empty = CardsViewModel(FakeCardsRepository())
        assertEquals("No cards yet today", empty.ui.value.emptyText)
    }

    @Test
    fun popupOpensTheRightCard() {
        val repo = FakeCardsRepository(listOf(card("a"), card("b", "Other")))
        repo.deepPages["b"] = "Deep B"
        val vm = CardsViewModel(repo)
        vm.openDeepById("b")
        assertEquals("b", vm.ui.value.deepCard?.id)
        assertEquals("Deep B", vm.ui.value.deepMarkdown)
    }

    @Test
    fun deepPageErrorCanRetry() {
        val repo = FakeCardsRepository(listOf(card("a")))
        repo.deepFail = "Minty busy"
        val vm = CardsViewModel(repo)
        vm.openDeep(card("a"))
        assertEquals("Minty busy", vm.ui.value.deepError)
        repo.deepFail = null
        repo.deepPages["a"] = "Recovered"
        vm.retryDeep()
        assertEquals("Recovered", vm.ui.value.deepMarkdown)
    }
}
