package dev.riley.jarvis.alerts

import dev.riley.jarvis.MainActivity
import dev.riley.jarvis.data.ScheduleKind
import dev.riley.jarvis.data.ScheduledItem
import dev.riley.jarvis.data.hub.HubIn
import dev.riley.jarvis.ui.shell.Tab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class HealthCheckinAlertTest {
    @Test
    fun parsesHealthCheckinFrameAndMapsOpenTabExtras() {
        val checkin = HubIn.parse(
            """{"type":"health.checkin","id":"ci-1","kind":"water","title":"Water check-in",
               "body":"Had any water recently?","date":"2026-12-25","sent_at":"2026-12-25T17:50:00Z"}""",
        ) as HubIn.HealthCheckin
        assertEquals("ci-1", checkin.id)
        assertEquals("water", checkin.kind)
        assertEquals("Water check-in", checkin.title)
        assertEquals("Had any water recently?", checkin.body)
        assertEquals("2026-12-25", checkin.date)

        assertEquals(Tab.Health, MainActivity.tabForOpenExtra(MainActivity.TAB_HEALTH))
        assertEquals(Tab.Schedule, MainActivity.tabForOpenExtra(MainActivity.TAB_SCHEDULE))
        assertEquals(Tab.Cards, MainActivity.tabForOpenExtra(MainActivity.TAB_CARDS))
        assertNull(MainActivity.tabForOpenExtra("unknown"))
        assertNull(MainActivity.tabForOpenExtra(null))
        assertEquals("health", HealthCheckinAlerts.CHANNEL_ID)
        assertTrue(alertsFor(ScheduledItem("h1", "Lunch", ScheduleKind.Health, LocalDate.of(2026, 12, 25), LocalTime.of(12, 0))).isEmpty())
    }
}
