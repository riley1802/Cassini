package dev.riley.jarvis.data.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SayQueueTest {
    @Test fun playsInOrderEvenWhenALaterSentenceArrivesFirst() {
        val queue = SayQueue()
        queue.add(1, byteArrayOf(2), last = true)
        assertNull(queue.poll())
        queue.add(0, byteArrayOf(1), last = false)
        val first = queue.poll()
        assertEquals(0, first!!.seq)
        assertEquals(1, first.audio.single().toInt())
        val second = queue.poll()
        assertEquals(1, second!!.seq)
        assertTrue(second.last)
        assertNull(queue.poll())
    }

    @Test fun clearDropsWhatIsWaiting() {
        val queue = SayQueue()
        queue.add(0, byteArrayOf(1), last = false)
        queue.clear()
        queue.add(0, byteArrayOf(9), last = true)
        assertEquals(9, queue.poll()!!.audio.single().toInt())
    }
}
