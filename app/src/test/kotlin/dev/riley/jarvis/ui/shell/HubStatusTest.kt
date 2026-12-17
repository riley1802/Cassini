package dev.riley.jarvis.ui.shell

import dev.riley.jarvis.data.hub.HubLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HubStatusTest {
    @Test fun `blue for the first second, rose until three, then red`() {
        assertEquals(HubStage.Blue, hubStage(0))
        assertEquals(HubStage.Blue, hubStage(999))
        assertEquals(HubStage.Rose, hubStage(1_000))
        assertEquals(HubStage.Rose, hubStage(2_999))
        assertEquals(HubStage.Red, hubStage(3_000))
        assertEquals(HubStage.Red, hubStage(60_000))
    }

    @Test fun `only red says the hub cannot be reached`() {
        assertEquals("Reconnecting to the hub…", hubText(HubStage.Blue))
        assertEquals("Reconnecting to the hub…", hubText(HubStage.Rose))
        assertTrue(hubText(HubStage.Red).startsWith("Can't reach the hub"))
    }

    @Test fun `a link that is up, or stopped on purpose, shows nothing`() {
        assertFalse(hubIsDown(HubLink.Online("ready")))
        assertFalse(hubIsDown(HubLink.Offline(0, null)))
    }

    @Test fun `connecting and failed attempts count as down`() {
        assertTrue(hubIsDown(HubLink.Connecting))
        assertTrue(hubIsDown(HubLink.Offline(1, "timeout")))
        assertTrue(hubIsDown(HubLink.Offline(5, null)))
    }
}
