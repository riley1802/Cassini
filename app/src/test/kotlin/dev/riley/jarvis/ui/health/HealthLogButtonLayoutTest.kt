package dev.riley.jarvis.ui.health

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HealthLogButtonLayoutTest {
    @Test
    fun fullSizeWhenThereIsRoomForTheWholeColumn() {
        // 4 x 44 + 3 x 10 + 8 margin = 214 dp
        assertEquals(44.dp, LogButtonLayout.sizeFor(214.dp))
        assertEquals(44.dp, LogButtonLayout.sizeFor(400.dp))
    }

    @Test
    fun smallerWhenTheRoomIsShortButStillFitsFourButtons() {
        // 4 x 36 + 3 x 6 + 8 margin = 170 dp
        assertEquals(36.dp, LogButtonLayout.sizeFor(213.dp))
        assertEquals(36.dp, LogButtonLayout.sizeFor(170.dp))
    }

    @Test
    fun leftOutRatherThanClippedWhenNothingFits() {
        assertNull(LogButtonLayout.sizeFor(169.dp))
        assertNull(LogButtonLayout.sizeFor(0.dp))
    }

    @Test
    fun theColumnNeverNeedsMoreThanTheRoomItWasGiven() {
        for (room in 150..420) {
            val size = LogButtonLayout.sizeFor(room.dp) ?: continue
            val height = size * 4 + LogButtonLayout.gapFor(size) * 3 + LogButtonLayout.Margin
            assert(height <= room.dp) { "$size needs $height in $room" }
        }
    }
}
