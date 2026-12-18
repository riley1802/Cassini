package dev.riley.jarvis.ui.health

import dev.riley.jarvis.data.FakeHealthRepository
import dev.riley.jarvis.data.HealthEntryKind
import dev.riley.jarvis.data.HealthLogItem
import dev.riley.jarvis.data.HealthPlanEntry
import dev.riley.jarvis.data.HealthPlanStatus
import dev.riley.jarvis.data.RecentMedsStore
import dev.riley.jarvis.data.health.HealthConnectAvailability
import dev.riley.jarvis.data.health.HealthConnectReader
import dev.riley.jarvis.data.health.HealthSyncRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HealthViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val day = LocalDate.of(2026, 12, 17)

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun timelineMergesPlanAndLogsChronologicallyAndStatsStayHiddenUntilPresent() {
        val timeline = HealthViewModel.buildTimeline(
            plan = listOf(
                HealthPlanEntry("p1", HealthEntryKind.Meal, "Lunch", null, day, LocalTime.of(12, 30), HealthPlanStatus.Planned, "rules"),
                HealthPlanEntry("p2", HealthEntryKind.Water, "Water", null, day, LocalTime.of(9, 0), HealthPlanStatus.Skipped, "rules"),
            ),
            logs = listOf(
                HealthLogItem("l1", HealthEntryKind.Meal, "Breakfast", null, null, null, day, LocalTime.of(8, 15)),
                HealthLogItem("l2", HealthEntryKind.Steps, "5,200 steps", null, 5200.0, "steps", day),
            ),
        )
        assertEquals(listOf("Breakfast", "Lunch"), timeline.map { it.title })
        assertEquals(HealthViewModel.buildStats(emptyList()).hasAny, false)

        val stats = HealthViewModel.buildStats(
            listOf(
                HealthLogItem("s", HealthEntryKind.Steps, "6,400 steps", null, 6400.0, "steps", day),
                HealthLogItem("sl", HealthEntryKind.Sleep, "Sleep", null, 450.0, "min", day, LocalTime.of(7, 30)),
                HealthLogItem("hr", HealthEntryKind.HeartRate, "HR", null, 66.0, "bpm", day),
            ),
        )
        assertTrue(stats.hasAny)
        assertEquals(6400L, stats.steps)
        assertEquals("7h 30m sleep", stats.sleepLabel)
        assertEquals("66 bpm avg", stats.heartRateLabel)
    }

    @Test
    fun permissionBannerHidesOnceGrantedAndSyncs() = runTest(dispatcher) {
        var granted = false
        var syncedCount = 0
        val reader = object : HealthConnectReader {
            override fun availability() = HealthConnectAvailability.Available
            override val requiredPermissions = setOf("perm.STEPS")
            override suspend fun hasReadPermissions() = granted
            override suspend fun readRecords(daysBack: Int) = emptyList<HealthSyncRecord>()
        }
        val repo = FakeHealthRepository(day)
        val vm = HealthViewModel(
            repo = repo,
            healthConnect = reader,
            syncHealthConnect = { syncedCount += 1; 2 },
        )
        assertTrue(vm.ui.value.needsHealthConnectPermission)

        granted = true
        vm.onPermissionsResult()
        assertFalse(vm.ui.value.needsHealthConnectPermission)
        assertEquals(1, syncedCount)

        val beforeLogs = repo.logs.value.size
        vm.quickWater()
        assertEquals(beforeLogs + 1, repo.logs.value.size)
        assertEquals(HealthEntryKind.Water, repo.logs.value.last().kind)
    }

    @Test
    fun logMedLogsItRemembersItAndOffersItAgainNewestFirst() = runTest(dispatcher) {
        val repo = FakeHealthRepository(day)
        val saved = mutableListOf<List<String>>()
        val store = object : RecentMedsStore {
            override fun load() = listOf("vitamin d")
            override fun save(meds: List<String>) { saved += meds }
        }
        val vm = HealthViewModel(repo = repo, recentStore = store)
        assertEquals(listOf("vitamin d"), vm.recentMeds.value)

        vm.logMed("  2 ibuprofen ")
        val last = repo.logs.value.last()
        assertEquals(HealthEntryKind.Med, last.kind)
        assertEquals("2 ibuprofen", last.title)
        assertEquals(listOf("2 ibuprofen", "vitamin d"), vm.recentMeds.value)
        assertEquals(listOf("2 ibuprofen", "vitamin d"), saved.last())

        // Logging an old one again moves it to the front without a second copy.
        vm.logMed("Vitamin D")
        assertEquals(listOf("Vitamin D", "2 ibuprofen"), vm.recentMeds.value)
    }

    @Test
    fun logMedIgnoresABlankName() = runTest(dispatcher) {
        val repo = FakeHealthRepository(day)
        val before = repo.logs.value.size
        val vm = HealthViewModel(repo = repo)
        vm.logMed("   ")
        assertEquals(before, repo.logs.value.size)
    }

    @Test
    fun medSheetShowsTheHubsFullHistoryAfterTodaysAndAsksForItWhenOpened() = runTest(dispatcher) {
        val frames = kotlinx.coroutines.flow.MutableSharedFlow<dev.riley.jarvis.data.hub.HubIn>(extraBufferCapacity = 8)
        val sent = mutableListOf<dev.riley.jarvis.data.hub.HubOut>()
        val repo = dev.riley.jarvis.data.hub.HubHealthRepository(
            frames = frames,
            send = { sent += it; true },
            sendQueued = {},
            scope = backgroundScope,
            todayProvider = { day },
        )
        val store = object : RecentMedsStore {
            override fun load() = listOf("vitamin d", "old phone-only med")
            override fun save(meds: List<String>) {}
        }
        val vm = HealthViewModel(repo = repo, recentStore = store)

        vm.onMedSheetOpened()
        assertTrue(sent.last() is dev.riley.jarvis.data.hub.HubOut.HealthMedsGet)

        frames.emit(
            dev.riley.jarvis.data.hub.HubIn.HealthMeds(
                listOf(
                    dev.riley.jarvis.data.hub.HubHealthMed("2 ibuprofen", "t1"),
                    dev.riley.jarvis.data.hub.HubHealthMed("Vitamin D", "t2"),
                ),
            ),
        )
        // The hub's history first (from every day, chat-logged ones included), then what only this
        // phone remembers, with no second "vitamin d".
        assertEquals(listOf("2 ibuprofen", "Vitamin D", "old phone-only med"), vm.recentMeds.value)
    }
}
