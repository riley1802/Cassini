package dev.riley.jarvis.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class CallTimeTest {
    @Test fun `minutes and seconds`() {
        assertEquals("0:00", formatCallTime(0))
        assertEquals("0:05", formatCallTime(5))
        assertEquals("4:12", formatCallTime(252))
        assertEquals("59:59", formatCallTime(3_599))
    }

    @Test fun `hours appear from one hour on`() {
        assertEquals("1:00:00", formatCallTime(3_600))
        assertEquals("1:02:03", formatCallTime(3_723))
    }

    @Test fun `a clock that reads before the start shows zero`() {
        assertEquals("0:00", formatCallTime(-3))
    }
}
