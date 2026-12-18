package dev.riley.jarvis.ui.health

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.riley.jarvis.data.HealthEntryKind
import dev.riley.jarvis.data.HealthLogItem
import dev.riley.jarvis.data.HealthPlanEntry
import dev.riley.jarvis.data.HealthPlanStatus
import dev.riley.jarvis.data.HealthRepository
import dev.riley.jarvis.data.HealthStats
import dev.riley.jarvis.data.RecentMeds
import dev.riley.jarvis.data.RecentMedsStore
import dev.riley.jarvis.data.health.HealthConnectAvailability
import dev.riley.jarvis.data.health.HealthConnectReader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

data class HealthTimelineItem(
    val id: String,
    val kind: HealthEntryKind,
    val title: String,
    val detail: String?,
    val time: LocalTime?,
    val isPlan: Boolean,
    val planStatus: HealthPlanStatus? = null,
    val madeBy: String? = null,
    val pending: Boolean = false,
)

data class HealthUiState(
    val date: LocalDate = LocalDate.now(),
    val timeline: List<HealthTimelineItem> = emptyList(),
    val stats: HealthStats = HealthStats(),
    val synced: Boolean = false,
    val needsHealthConnectPermission: Boolean = false,
    val notice: String? = null,
)

class HealthViewModel(
    private val repo: HealthRepository,
    private val healthConnect: HealthConnectReader? = null,
    private val syncHealthConnect: (suspend () -> Int)? = null,
    private val recentStore: RecentMedsStore? = null,
) : ViewModel() {
    private val _needsPermission = MutableStateFlow(false)
    private val storedMeds = MutableStateFlow(recentStore?.load().orEmpty())

    /**
     * Meds for the Med sheet: today's log first, then the hub's full history (every day, chat-logged
     * ones too), then the few remembered on this phone, which still show when the hub is out of reach.
     */
    val recentMeds: StateFlow<List<String>> = combine(storedMeds, repo.recentMeds, repo.logs) { stored, history, logs ->
        RecentMeds.merge(history + stored, logs.filter { it.kind == HealthEntryKind.Med }.map { it.title })
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        RecentMeds.merge(
            repo.recentMeds.value + storedMeds.value,
            repo.logs.value.filter { it.kind == HealthEntryKind.Med }.map { it.title },
        ),
    )

    /** The Med sheet is opening: ask the hub for the history again. */
    fun onMedSheetOpened() = repo.refreshRecentMeds()

    val ui: StateFlow<HealthUiState> = combine(
        repo.date,
        repo.plan,
        repo.logs,
        repo.synced,
        combine(_needsPermission, repo.notice, ::Pair),
    ) { date, plan, logs, synced, (needsPerm, notice) ->
        HealthUiState(
            date = date,
            timeline = buildTimeline(plan, logs),
            stats = buildStats(logs),
            synced = synced,
            needsHealthConnectPermission = needsPerm,
            notice = notice,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        HealthUiState(
            date = repo.date.value,
            timeline = buildTimeline(repo.plan.value, repo.logs.value),
            stats = buildStats(repo.logs.value),
            synced = repo.synced.value,
            needsHealthConnectPermission = _needsPermission.value,
            notice = repo.notice.value,
        ),
    )

    init {
        refreshPermissions()
    }

    fun refreshPermissions() {
        val hc = healthConnect ?: return
        if (hc.availability() != HealthConnectAvailability.Available) {
            _needsPermission.value = false
            return
        }
        viewModelScope.launch {
            _needsPermission.value = !hc.hasReadPermissions()
        }
    }

    fun onPermissionsResult() {
        viewModelScope.launch {
            val hc = healthConnect
            val granted = hc != null &&
                hc.availability() == HealthConnectAvailability.Available &&
                hc.hasReadPermissions()
            _needsPermission.value = hc != null &&
                hc.availability() == HealthConnectAvailability.Available &&
                !granted
            if (granted) {
                syncHealthConnect?.invoke()
                repo.refresh()
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            syncHealthConnect?.invoke()
            repo.refresh()
        }
    }

    fun quickMeal(note: String? = null) {
        val clean = note?.trim()?.takeIf { it.isNotEmpty() } ?: "Meal"
        repo.quickLog(HealthEntryKind.Meal, clean)
    }

    fun quickSnack(note: String? = null) {
        val clean = note?.trim()?.takeIf { it.isNotEmpty() } ?: "Snack"
        repo.quickLog(HealthEntryKind.Snack, clean)
    }

    fun quickWater(oz: Double = 16.0) {
        repo.quickLog(HealthEntryKind.Water, "Water", value = oz, unit = "oz")
    }

    /** Logs a med by name and remembers it for the Med sheet. Blank names are ignored. */
    fun logMed(name: String) {
        val clean = RecentMeds.clean(name) ?: return
        repo.quickLog(HealthEntryKind.Med, clean)
        val next = RecentMeds.remember(storedMeds.value, clean)
        storedMeds.value = next
        recentStore?.save(next)
    }

    fun clearNotice() = repo.clearNotice()

    companion object {
        fun buildTimeline(
            plan: List<HealthPlanEntry>,
            logs: List<HealthLogItem>,
        ): List<HealthTimelineItem> {
            val items = ArrayList<HealthTimelineItem>(plan.size + logs.size)
            for (p in plan) {
                if (p.status == HealthPlanStatus.Skipped) continue
                items += HealthTimelineItem(
                    id = "plan:${p.id}",
                    kind = p.kind,
                    title = p.title,
                    detail = p.detail,
                    time = p.time,
                    isPlan = true,
                    planStatus = p.status,
                    madeBy = p.madeBy,
                )
            }
            for (l in logs) {
                if (l.kind == HealthEntryKind.Steps || l.kind == HealthEntryKind.HeartRate) continue
                val detail = formatLogDetail(l)
                items += HealthTimelineItem(
                    id = "log:${l.id}",
                    kind = l.kind,
                    title = l.title,
                    detail = detail,
                    time = l.time,
                    isPlan = false,
                    pending = l.pending,
                )
            }
            return items.sortedWith(
                compareBy<HealthTimelineItem> { it.time ?: LocalTime.MAX }
                    .thenBy { if (it.isPlan) 1 else 0 }
                    .thenBy { it.title },
            )
        }

        fun buildStats(logs: List<HealthLogItem>): HealthStats {
            val steps = logs.lastOrNull { it.kind == HealthEntryKind.Steps }?.value?.toLong()
            val sleep = logs.lastOrNull { it.kind == HealthEntryKind.Sleep }
            val hr = logs.lastOrNull { it.kind == HealthEntryKind.HeartRate }

            val sleepLabel = sleep?.let { s ->
                val mins = s.value?.toLong()
                if (mins != null && mins > 0L) {
                    val h = mins / 60L
                    val m = mins % 60L
                    if (h > 0L) "${h}h ${m}m sleep" else "${m}m sleep"
                } else {
                    s.title
                }
            }
            val hrLabel = hr?.let { h ->
                h.value?.toLong()?.let { "$it bpm avg" } ?: h.title
            }
            return HealthStats(
                steps = steps,
                sleepLabel = sleepLabel,
                heartRateLabel = hrLabel,
            )
        }

        private fun formatLogDetail(item: HealthLogItem): String? {
            val qty = item.value?.let { v ->
                val formatted = if (v % 1.0 == 0.0) v.toLong().toString() else String.format(Locale.US, "%.1f", v)
                listOfNotNull(formatted, item.unit).joinToString(" ")
            }
            return listOfNotNull(qty, item.detail).joinToString(" · ").ifEmpty { null }
        }

        fun formatSteps(steps: Long): String =
            "${NumberFormat.getIntegerInstance(Locale.US).format(steps)} steps"
    }
}
