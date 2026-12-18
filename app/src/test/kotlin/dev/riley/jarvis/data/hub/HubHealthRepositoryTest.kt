package dev.riley.jarvis.data.hub

import dev.riley.jarvis.data.HealthEntryKind
import dev.riley.jarvis.data.HealthPlanStatus
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HubHealthRepositoryTest {
    private val frames = MutableSharedFlow<HubIn>(extraBufferCapacity = 32)
    private val direct = mutableListOf<HubOut>()
    private val queued = mutableListOf<HubOut.Acked>()
    private val today = LocalDate.of(2026, 12, 17)

    @Test
    fun authOkRequestsHealthDayAndPopulatesPlanAndLogs() = runTest(UnconfinedTestDispatcher()) {
        val repo = HubHealthRepository(
            frames = frames,
            send = { direct += it; true },
            sendQueued = { queued += it },
            scope = backgroundScope,
            todayProvider = { today },
            nowTimeProvider = { LocalTime.of(10, 15) },
            newId = { "cid-1" },
        )

        frames.emit(HubIn.AuthOk("pin", false, "tok"))
        val req = direct.single() as HubOut.HealthGet
        assertEquals("2026-12-17", req.date)

        frames.emit(
            HubIn.HealthDay(
                date = "2026-12-17",
                plan = listOf(
                    HubHealthPlanItem("p1", "meal", "Lunch", "Light carbs", "2026-12-17", "12:30", "planned", "dreaming", "s1"),
                ),
                logs = listOf(
                    HubHealthLogItem("l1", "water", "Water", null, 16.0, "oz", "2026-12-17", "09:00", "button"),
                ),
                checkins = emptyList(),
            ),
        )
        assertTrue(repo.synced.value)
        assertEquals(1, repo.plan.value.size)
        assertEquals(HealthPlanStatus.Planned, repo.plan.value.single().status)
        assertEquals(1, repo.logs.value.size)
        assertEquals("Water", repo.logs.value.single().title)
    }

    @Test
    fun quickLogShowsOptimisticallyAndReplacesOnAckAndRefreshesOnSynced() = runTest(UnconfinedTestDispatcher()) {
        val repo = HubHealthRepository(
            frames = frames,
            send = { direct += it; true },
            sendQueued = { queued += it },
            scope = backgroundScope,
            todayProvider = { today },
            nowTimeProvider = { LocalTime.of(13, 0) },
            newId = { "cid-meal" },
        )
        repo.quickLog(HealthEntryKind.Meal, "Meal")

        val out = queued.single() as HubOut.HealthLogAdd
        assertEquals("cid-meal", out.clientId)
        assertEquals("meal", out.kind)
        assertEquals("13:00", out.time)
        assertTrue(repo.logs.value.single().pending)

        frames.emit(
            HubIn.HealthLogAck(
                clientId = "cid-meal",
                entry = HubHealthLogItem("server-1", "meal", "Meal", null, null, null, "2026-12-17", "13:00", "button"),
            ),
        )
        val saved = repo.logs.value.single()
        assertEquals("server-1", saved.id)
        assertFalse(saved.pending)

        frames.emit(HubIn.HealthSynced(count = 2))
        assertTrue(direct.last() is HubOut.HealthGet)
    }

    @Test
    fun medHistoryIsAskedForOnRequestAndKeptFromTheHubsAnswer() = runTest(UnconfinedTestDispatcher()) {
        val repo = HubHealthRepository(
            frames = frames,
            send = { direct += it; true },
            sendQueued = { queued += it },
            scope = backgroundScope,
            todayProvider = { today },
        )
        assertTrue(repo.recentMeds.value.isEmpty())

        repo.refreshRecentMeds()
        assertTrue(direct.single() is HubOut.HealthMedsGet)

        frames.emit(HubIn.HealthMeds(listOf(HubHealthMed("2 ibuprofen", "t1"), HubHealthMed("vitamin d", "t2"))))
        assertEquals(listOf("2 ibuprofen", "vitamin d"), repo.recentMeds.value)

        // A newer answer replaces the list.
        frames.emit(HubIn.HealthMeds(listOf(HubHealthMed("melatonin", "t3"))))
        assertEquals(listOf("melatonin"), repo.recentMeds.value)
    }
}
