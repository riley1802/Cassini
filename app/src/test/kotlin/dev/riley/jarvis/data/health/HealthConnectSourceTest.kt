package dev.riley.jarvis.data.health

import dev.riley.jarvis.data.hub.HubOut
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class HealthConnectSourceTest {
    @Test
    fun buildsStepHeartRateAndSleepRecords() {
        val zone = ZoneId.of("America/Chicago")
        val day = LocalDate.of(2026, 12, 17)
        val steps = buildStepSyncRecord(day, 8432L, Instant.parse("2026-12-17T21:00:00Z"))
        assertEquals("steps", steps.kind)
        assertEquals("steps:2026-12-17", steps.externalId)
        assertEquals("8,432 steps", steps.title)
        assertEquals(8432.0, steps.value!!, 0.0)
        assertNull(steps.time)

        val hr = buildHeartRateSyncRecord(day, 68L, 54L, 112L, Instant.parse("2026-12-17T21:00:00Z"))
        assertEquals("heart_rate", hr.kind)
        assertEquals("hr:2026-12-17", hr.externalId)
        assertEquals("Avg heart rate 68 bpm", hr.title)
        assertEquals("54–112 bpm", hr.detail)

        val sleep = buildSleepSyncRecord(
            id = "sess-42",
            startTime = Instant.parse("2026-12-17T06:00:00Z"), // 00:00 CST
            endTime = Instant.parse("2026-12-17T13:35:00Z"),   // 07:35 CST
            zone = zone,
        )
        assertEquals("sleep", sleep.kind)
        assertEquals("sleep:sess-42", sleep.externalId)
        assertEquals("Sleep (7h 35m)", sleep.title)
        assertEquals("00:00–07:35", sleep.detail)
        assertEquals(455.0, sleep.value!!, 0.0)
        assertEquals("2026-12-17", sleep.date)
        assertEquals("07:35", sleep.time)
    }

    @Test
    fun syncerSkipsWhenUnavailableOrUnpermittedAndChunksWhenPermitted() = runTest {
        val sent = mutableListOf<HubOut>()
        val unavailable = HealthConnectSyncer(
            reader = FakeHealthConnectReader(
                availability = HealthConnectAvailability.Unavailable,
                granted = true,
                records = listOf(sampleStepRecord()),
            ),
            send = { sent += it; true },
        )
        assertEquals(0, unavailable.syncIfPermitted())
        assertEquals(0, sent.size)

        val unpermitted = HealthConnectSyncer(
            reader = FakeHealthConnectReader(
                availability = HealthConnectAvailability.Available,
                granted = false,
                records = listOf(sampleStepRecord()),
            ),
            send = { sent += it; true },
        )
        assertEquals(0, unpermitted.syncIfPermitted())
        assertEquals(0, sent.size)

        val permitted = HealthConnectSyncer(
            reader = FakeHealthConnectReader(
                availability = HealthConnectAvailability.Available,
                granted = true,
                records = listOf(sampleStepRecord()),
            ),
            send = { sent += it; true },
        )
        assertEquals(1, permitted.syncIfPermitted())
        val frame = sent.single() as HubOut.HealthSync
        assertEquals("steps:2026-12-17", frame.records.single().externalId)
    }

    private fun sampleStepRecord() = buildStepSyncRecord(
        LocalDate.of(2026, 12, 17),
        5000L,
        Instant.parse("2026-12-17T20:00:00Z"),
    )
}

private class FakeHealthConnectReader(
    private val availability: HealthConnectAvailability,
    private val granted: Boolean,
    private val records: List<HealthSyncRecord>,
) : HealthConnectReader {
    override fun availability() = availability
    override val requiredPermissions = setOf("perm.STEPS")
    override suspend fun hasReadPermissions() = granted
    override suspend fun readRecords(daysBack: Int) = records
}
