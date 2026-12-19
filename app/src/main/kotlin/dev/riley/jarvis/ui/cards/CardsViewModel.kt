package dev.riley.jarvis.ui.cards

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.riley.jarvis.data.CardRepository
import dev.riley.jarvis.data.CassiniCard
import dev.riley.jarvis.data.FakeCardsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

const val CARD_UNDO_MS = 5_000L

enum class CardsPane { Stack, Archive }

data class CardsUiState(
    val pane: CardsPane = CardsPane.Stack,
    val stack: List<CassiniCard> = emptyList(),
    val archive: List<CassiniCard> = emptyList(),
    val archiveHasMore: Boolean = false,
    val emptyText: String? = null,
    val held: CassiniCard? = null,
    val deepCard: CassiniCard? = null,
    val deepMarkdown: String? = null,
    val deepLoading: Boolean = false,
    val deepError: String? = null,
)

class CardsViewModel(
    private val repo: CardRepository,
    private val undoMs: Long = CARD_UNDO_MS,
) : ViewModel() {
    private val _pane = MutableStateFlow(CardsPane.Stack)
    val pane: StateFlow<CardsPane> = _pane.asStateFlow()

    private val _held = MutableStateFlow<CassiniCard?>(null)
    val held: StateFlow<CassiniCard?> = _held.asStateFlow()
    private var commit: Job? = null

    val ui: StateFlow<CardsUiState> = combine(
        combine(_pane, repo.active, repo.archived, repo.archivedNext, _held) { pane, active, archived, next, held ->
            PaneBits(pane, active, archived, next, held)
        },
        combine(repo.freshrss, repo.hubOnline, repo.deepCardId, repo.deepMarkdown, repo.deepLoading) { freshrss, online, deepId, md, loading ->
            DeepBits(freshrss, online, deepId, md, loading)
        },
        repo.deepError,
    ) { paneBits, deepBits, deepError ->
        val shown = if (paneBits.held == null) paneBits.active else paneBits.active.filterNot { it.id == paneBits.held.id }
        val empty = emptyText(deepBits.online, deepBits.freshrss, shown, paneBits.pane, paneBits.archived)
        val deepCard = (paneBits.active + paneBits.archived).firstOrNull { it.id == deepBits.deepId }
            ?: paneBits.held?.takeIf { it.id == deepBits.deepId }
        CardsUiState(
            pane = paneBits.pane,
            stack = shown,
            archive = paneBits.archived,
            archiveHasMore = paneBits.next != null,
            emptyText = empty,
            held = paneBits.held,
            deepCard = deepCard,
            deepMarkdown = deepBits.markdown,
            deepLoading = deepBits.loading,
            deepError = deepError,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, CardsUiState())

    init {
        repo.refresh()
    }

    fun showArchive() {
        commitHeld()
        _pane.value = CardsPane.Archive
        repo.loadArchived(null)
    }

    fun showStack() {
        _pane.value = CardsPane.Stack
        repo.refresh()
    }

    fun loadMoreArchive() {
        val next = repo.archivedNext.value ?: return
        repo.loadArchived(next)
    }

    fun openDeep(card: CassiniCard) {
        repo.openDeep(card.id)
    }

    fun openDeepById(id: String) {
        val known = (repo.active.value + repo.archived.value).any { it.id == id }
        if (known) {
            repo.openDeep(id)
            return
        }
        repo.refresh()
        viewModelScope.launch {
            repo.active.first { list -> list.any { it.id == id } }
            repo.openDeep(id)
        }
    }

    fun closeDeep() = repo.closeDeep()

    fun retryDeep() {
        val id = repo.deepCardId.value ?: return
        repo.openDeep(id)
    }

    fun archive(card: CassiniCard) {
        commitHeld()
        _held.value = card
        if (repo is FakeCardsRepository) repo.archive(card.id)
        commit = viewModelScope.launch {
            delay(undoMs)
            commitHeld()
        }
    }

    fun undo() {
        commit?.cancel()
        val card = _held.value ?: return
        _held.value = null
        if (repo is FakeCardsRepository) repo.unarchive(card)
    }

    fun insertLive(card: CassiniCard) {
        if (repo is FakeCardsRepository) repo.insertNew(card)
    }

    private fun commitHeld() {
        commit?.cancel()
        val card = _held.value ?: return
        _held.value = null
        if (repo !is FakeCardsRepository) repo.archive(card.id)
    }

    override fun onCleared() {
        commitHeld()
        super.onCleared()
    }

    private data class PaneBits(
        val pane: CardsPane,
        val active: List<CassiniCard>,
        val archived: List<CassiniCard>,
        val next: String?,
        val held: CassiniCard?,
    )

    private data class DeepBits(
        val freshrss: String,
        val online: Boolean,
        val deepId: String?,
        val markdown: String?,
        val loading: Boolean,
    )

    companion object {
        fun emptyText(
            online: Boolean,
            freshrss: String,
            stack: List<CassiniCard>,
            pane: CardsPane,
            archive: List<CassiniCard>,
        ): String? {
            if (!online) return "Hub offline"
            if (freshrss == "not_set_up") return "FreshRSS isn't set up on the hub"
            if (pane == CardsPane.Stack && stack.isEmpty()) return "No cards yet today"
            if (pane == CardsPane.Archive && archive.isEmpty()) return "No archived cards yet"
            return null
        }
    }
}
