package dev.riley.jarvis.data.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SilenceTest {
    @Test fun quietForThreeSecondsEndsTheTurn() {
        val watch = SilenceWatch()
        assertFalse(watch.heard(0.0, 0))
        assertFalse(watch.heard(SILENCE_RMS - 1, 2_999))
        assertTrue(watch.heard(10.0, 3_000))
    }

    @Test fun speechResetsTheQuietStretch() {
        val watch = SilenceWatch()
        assertFalse(watch.heard(0.0, 0))
        watch.heard(SILENCE_RMS, 2_000)
        assertFalse(watch.heard(0.0, 4_000))
        assertTrue(watch.heard(0.0, 7_000))
    }

    @Test fun silenceIsThreeSecondsAndTheThresholdIsNamed() {
        assertEquals(3_000L, SILENCE_END_MS)
        assertEquals(400.0, SILENCE_RMS, 0.0)
        assertEquals(0.0, rms(ShortArray(320)), 0.0)
        assertTrue(rms(ShortArray(320) { 8000 }) > SILENCE_RMS)
        assertEquals(1f, micLevel(SPEECH_RMS * 2))
    }
}
