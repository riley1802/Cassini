package dev.riley.jarvis.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** In-memory cards for JVM and sample-data UI tests. Production uses the hub. */
class FakeCardsRepository(
    initial: List<CassiniCard> = emptyList(),
    freshrss: String = "ok",
    hubOnline: Boolean = true,
) : CardRepository {
    private val _active = MutableStateFlow(initial.filter { it.status == "active" })
    override val active: StateFlow<List<CassiniCard>> = _active.asStateFlow()
    private val _archived = MutableStateFlow(initial.filter { it.status == "archived" })
    override val archived: StateFlow<List<CassiniCard>> = _archived.asStateFlow()
    private val _archivedNext = MutableStateFlow<String?>(null)
    override val archivedNext: StateFlow<String?> = _archivedNext.asStateFlow()
    private val _freshrss = MutableStateFlow(freshrss)
    override val freshrss: StateFlow<String> = _freshrss.asStateFlow()
    private val _hubOnline = MutableStateFlow(hubOnline)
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

    var archivePages: List<List<CassiniCard>> = listOf(_archived.value)
    var deepPages: MutableMap<String, String> = mutableMapOf()
    var deepFail: String? = null

    override fun refresh() {}

    override fun archive(id: String) {
        val card = _active.value.firstOrNull { it.id == id } ?: return
        _active.value = _active.value.filterNot { it.id == id }
        _archived.value = listOf(card.copy(status = "archived")) + _archived.value
    }

    fun unarchive(card: CassiniCard) {
        _archived.value = _archived.value.filterNot { it.id == card.id }
        _active.value = listOf(card.copy(status = "active")) + _active.value.filterNot { it.id == card.id }
    }

    override fun loadArchived(before: String?) {
        if (before == null) {
            _archived.value = archivePages.firstOrNull().orEmpty()
            _archivedNext.value = if (archivePages.size > 1) "page-2" else null
        } else {
            _archived.value = _archived.value + archivePages.getOrElse(1) { emptyList() }
            _archivedNext.value = null
        }
    }

    override fun openDeep(id: String) {
        _deepCardId.value = id
        _deepLoading.value = false
        val fail = deepFail
        if (fail != null) {
            _deepError.value = fail
            _deepMarkdown.value = null
        } else {
            _deepError.value = null
            _deepMarkdown.value = deepPages[id] ?: "A deep page for this card."
        }
    }

    override fun closeDeep() {
        _deepCardId.value = null
        _deepMarkdown.value = null
        _deepError.value = null
        _deepLoading.value = false
    }

    fun insertNew(card: CassiniCard) {
        _active.value = listOf(card) + _active.value.filterNot { it.id == card.id }
    }

    fun setHubOnline(online: Boolean) {
        _hubOnline.value = online
    }

    fun setFreshrss(state: String) {
        _freshrss.value = state
    }
}
