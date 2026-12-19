package dev.riley.jarvis.data.hub

import dev.riley.jarvis.data.CardRepository
import dev.riley.jarvis.data.CardSource
import dev.riley.jarvis.data.CassiniCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Cards from the hub: active stack, archive pages, and the deep page. */
class HubCardsRepository(
    frames: Flow<HubIn>,
    private val send: (HubOut) -> Boolean,
    scope: CoroutineScope,
) : CardRepository {
    constructor(hub: HubClient, scope: CoroutineScope) : this(hub.frames, hub::send, scope)

    private val lock = Any()
    private val _active = MutableStateFlow<List<CassiniCard>>(emptyList())
    override val active: StateFlow<List<CassiniCard>> = _active.asStateFlow()
    private val _archived = MutableStateFlow<List<CassiniCard>>(emptyList())
    override val archived: StateFlow<List<CassiniCard>> = _archived.asStateFlow()
    private val _archivedNext = MutableStateFlow<String?>(null)
    override val archivedNext: StateFlow<String?> = _archivedNext.asStateFlow()
    private val _freshrss = MutableStateFlow("ok")
    override val freshrss: StateFlow<String> = _freshrss.asStateFlow()
    private val _hubOnline = MutableStateFlow(false)
    override val hubOnline: StateFlow<Boolean> = _hubOnline.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    override val notice: StateFlow<String?> = _notice.asStateFlow()
    private val _deepMarkdown = MutableStateFlow<String?>(null)
    override val deepMarkdown: StateFlow<String?> = _deepMarkdown.asStateFlow()
    private val _deepLoading = MutableStateFlow(false)
    override val deepLoading: StateFlow<Boolean> = _deepLoading.asStateFlow()
    private val _deepError = MutableStateFlow<String?>(null)
    override val deepError: StateFlow<String?> = _deepError.asStateFlow()
    private val _deepCardId = MutableStateFlow<String?>(null)
    override val deepCardId: StateFlow<String?> = _deepCardId.asStateFlow()

    init {
        scope.launch { frames.collect { synchronized(lock) { onFrame(it) } } }
    }

    override fun refresh() {
        _notice.value = null
        if (!send(HubOut.CardsList)) {
            _hubOnline.value = false
            _notice.value = "Hub offline"
        }
    }

    override fun archive(id: String) {
        val card = _active.value.firstOrNull { it.id == id } ?: return
        _active.value = _active.value.filterNot { it.id == id }
        if (!send(HubOut.CardsArchive(id))) {
            _active.value = listOf(card) + _active.value
            _hubOnline.value = false
            _notice.value = "Hub offline"
        }
    }

    override fun loadArchived(before: String?) {
        if (before == null) {
            _archived.value = emptyList()
            _archivedNext.value = null
        }
        if (!send(HubOut.CardsArchived(before, 20))) {
            _hubOnline.value = false
            _notice.value = "Hub offline"
        }
    }

    override fun openDeep(id: String) {
        _deepCardId.value = id
        _deepMarkdown.value = null
        _deepError.value = null
        _deepLoading.value = true
        if (!send(HubOut.CardsDeep(id))) {
            _deepLoading.value = false
            _deepError.value = "Hub offline"
            _hubOnline.value = false
        }
    }

    override fun closeDeep() {
        _deepCardId.value = null
        _deepMarkdown.value = null
        _deepError.value = null
        _deepLoading.value = false
    }

    override fun clearNotice() {
        _notice.value = null
    }

    private fun onFrame(frame: HubIn) {
        when (frame) {
            is HubIn.AuthOk -> {
                _hubOnline.value = true
                send(HubOut.CardsList)
            }
            is HubIn.Cards -> {
                _hubOnline.value = true
                _freshrss.value = frame.freshrss
                _active.value = frame.items.map(::toCard)
            }
            is HubIn.CardNew -> {
                val card = toCard(frame.card)
                _active.value = listOf(card) + _active.value.filterNot { it.id == card.id }
            }
            is HubIn.CardChanged -> {
                val card = toCard(frame.card)
                if (card.status == "archived") {
                    _active.value = _active.value.filterNot { it.id == card.id }
                    _archived.value = listOf(card) + _archived.value.filterNot { it.id == card.id }
                } else {
                    _active.value = listOf(card) + _active.value.filterNot { it.id == card.id }
                }
            }
            is HubIn.CardsArchive -> {
                val page = frame.items.map(::toCard)
                _archived.value = if (_archived.value.isEmpty()) page
                else (_archived.value + page).distinctBy { it.id }
                _archivedNext.value = frame.next
            }
            is HubIn.CardDeepProgress -> {
                if (frame.id == _deepCardId.value) _deepLoading.value = true
            }
            is HubIn.CardDeep -> {
                if (frame.id != _deepCardId.value) return
                _deepLoading.value = false
                if (frame.error != null) {
                    _deepError.value = frame.error
                    _deepMarkdown.value = null
                } else {
                    _deepMarkdown.value = frame.markdown
                    _deepError.value = null
                }
            }
            is HubIn.Error -> {
                if (frame.forType?.startsWith("cards") == true) {
                    _notice.value = frame.text
                    if (frame.forType == "cards.deep") {
                        _deepLoading.value = false
                        _deepError.value = frame.text
                    }
                }
            }
            else -> {}
        }
    }

    private fun toCard(c: HubCard) = CassiniCard(
        id = c.id,
        day = c.day,
        slotHour = c.slotHour,
        slotLabel = c.slotLabel,
        topic = c.topic,
        status = c.status,
        title = c.title,
        summary = c.summary,
        sources = c.sources.map { CardSource(it.title, it.url, it.feed, it.published) },
        createdAt = c.createdAt,
        archivedAt = c.archivedAt,
    )
}
