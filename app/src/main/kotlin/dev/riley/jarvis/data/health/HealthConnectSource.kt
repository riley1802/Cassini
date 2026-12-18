package dev.riley.jarvis.data.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import dev.riley.jarvis.data.hub.HubOut
import kotlinx.coroutines.CancellationException
import java.text.NumberFormat
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class HealthConnectAvailability {
    Available,
    NeedsUpdate,
    Unavailable,
}

data class HealthSyncRecord(
    val kind: String,
    val externalId: String,
    val title: String,
    val detail: String?,
    val value: Double?,
    val unit: String?,
    val date: String,
    val time: String?,
    val loggedAt: String,
)

interface HealthConnectReader {
    fun availability(): HealthConnectAvailability
    val requiredPermissions: Set<String>
    suspend fun hasReadPermissions(): Boolean
    suspend fun readRecords(daysBack: Int = 3): List<HealthSyncRecord>
}

private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

fun formatStepCountTitle(steps: Long): String =
    "${NumberFormat.getIntegerInstance(Locale.US).format(steps)} steps"

fun buildStepSyncRecord(day: LocalDate, steps: Long, recordedAt: Instant): HealthSyncRecord =
    HealthSyncRecord(
        kind = "steps",
        externalId = "steps:$day",
        title = formatStepCountTitle(steps),
        detail = null,
        value = steps.toDouble(),
        unit = "steps",
        date = day.toString(),
        time = null,
        loggedAt = recordedAt.toString(),
    )

fun buildHeartRateSyncRecord(
    day: LocalDate,
    avgBpm: Long,
    minBpm: Long?,
    maxBpm: Long?,
    recordedAt: Instant,
): HealthSyncRecord {
    val detail = if (minBpm != null && maxBpm != null) "$minBpm–$maxBpm bpm" else null
    return HealthSyncRecord(
        kind = "heart_rate",
        externalId = "hr:$day",
        title = "Avg heart rate $avgBpm bpm",
        detail = detail,
        value = avgBpm.toDouble(),
        unit = "bpm",
        date = day.toString(),
        time = null,
        loggedAt = recordedAt.toString(),
    )
}

fun buildSleepSyncRecord(
    id: String,
    startTime: Instant,
    endTime: Instant,
    zone: ZoneId = ZoneId.of("America/Chicago"),
): HealthSyncRecord {
    val totalMins = Duration.between(startTime, endTime).toMinutes().coerceAtLeast(0L)
    val hours = totalMins / 60L
    val mins = totalMins % 60L
    val endLocal = endTime.atZone(zone)
    val startLocal = startTime.atZone(zone)
    val cleanId = id.ifBlank { startTime.toString() }
    val title = if (hours > 0L) "Sleep (${hours}h ${mins}m)" else "Sleep (${mins}m)"
    return HealthSyncRecord(
        kind = "sleep",
        externalId = "sleep:$cleanId",
        title = title,
        detail = "${startLocal.format(TIME_FMT)}–${endLocal.format(TIME_FMT)}",
        value = totalMins.toDouble(),
        unit = "min",
        date = endLocal.toLocalDate().toString(),
        time = endLocal.format(TIME_FMT),
        loggedAt = endTime.toString(),
    )
}

class AndroidHealthConnectReader(
    private val context: Context,
    private val zone: ZoneId = ZoneId.of("America/Chicago"),
    private val clock: Clock = Clock.systemDefaultZone(),
) : HealthConnectReader {

    override val requiredPermissions: Set<String> = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class),
    )

    override fun availability(): HealthConnectAvailability =
        when (runCatching { HealthConnectClient.getSdkStatus(context) }.getOrNull()) {
            HealthConnectClient.SDK_AVAILABLE -> HealthConnectAvailability.Available
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthConnectAvailability.NeedsUpdate
            else -> HealthConnectAvailability.Unavailable
        }

    private fun clientOrNull(): HealthConnectClient? {
        if (availability() != HealthConnectAvailability.Available) return null
        return runCatching { HealthConnectClient.getOrCreate(context) }.getOrNull()
    }

    override suspend fun hasReadPermissions(): Boolean {
        val client = clientOrNull() ?: return false
        return try {
            client.permissionController.getGrantedPermissions().containsAll(requiredPermissions)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
    }

    override suspend fun readRecords(daysBack: Int): List<HealthSyncRecord> {
        val client = clientOrNull() ?: return emptyList()
        val now = clock.instant()
        val today = now.atZone(zone).toLocalDate()
        val startDay = today.minusDays((daysBack - 1).coerceAtLeast(0).toLong())
        val out = mutableListOf<HealthSyncRecord>()

        var d = startDay
        while (!d.isAfter(today)) {
            val dayStart = d.atStartOfDay(zone).toInstant()
            val nextStart = d.plusDays(1).atStartOfDay(zone).toInstant()
            val dayEnd = if (nextStart.isAfter(now)) now else nextStart
            if (dayEnd.isAfter(dayStart)) {
                val range = TimeRangeFilter.between(dayStart, dayEnd)
                try {
                    val stepAgg = client.aggregate(
                        AggregateRequest(
                            metrics = setOf(StepsRecord.COUNT_TOTAL),
                            timeRangeFilter = range,
                        ),
                    )
                    val steps = stepAgg[StepsRecord.COUNT_TOTAL]
                    if (steps != null && steps > 0L) {
                        out += buildStepSyncRecord(d, steps, dayEnd)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }

                try {
                    val hrAgg = client.aggregate(
                        AggregateRequest(
                            metrics = setOf(
                                HeartRateRecord.BPM_AVG,
                                HeartRateRecord.BPM_MIN,
                                HeartRateRecord.BPM_MAX,
                            ),
                            timeRangeFilter = range,
                        ),
                    )
                    val avg = hrAgg[HeartRateRecord.BPM_AVG]
                    if (avg != null && avg > 0L) {
                        out += buildHeartRateSyncRecord(
                            day = d,
                            avgBpm = avg,
                            minBpm = hrAgg[HeartRateRecord.BPM_MIN],
                            maxBpm = hrAgg[HeartRateRecord.BPM_MAX],
                            recordedAt = dayEnd,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }
            }
            d = d.plusDays(1)
        }

        val sleepStart = startDay.minusDays(1).atStartOfDay(zone).toInstant()
        if (now.isAfter(sleepStart)) {
            try {
                val resp = client.readRecords(
                    ReadRecordsRequest(
                        recordType = SleepSessionRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(sleepStart, now),
                    ),
                )
                for (session in resp.records) {
                    if (!session.endTime.isAfter(session.startTime)) continue
                    out += buildSleepSyncRecord(
                        id = session.metadata.id,
                        startTime = session.startTime,
                        endTime = session.endTime,
                        zone = zone,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
        return out
    }
}

class HealthConnectSyncer(
    private val reader: HealthConnectReader,
    private val send: (HubOut) -> Boolean,
) {
    suspend fun syncIfPermitted(daysBack: Int = 3): Int {
        if (reader.availability() != HealthConnectAvailability.Available) return 0
        if (!reader.hasReadPermissions()) return 0
        val records = reader.readRecords(daysBack)
        if (records.isEmpty()) return 0
        var sent = 0
        for (chunk in records.chunked(100)) {
            if (send(HubOut.HealthSync(chunk))) {
                sent += chunk.size
            } else {
                break
            }
        }
        return sent
    }
}
