package dev.riley.jarvis.data

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class ReplyStepsTest {
    @Test fun live() {
        val s = listOf(ReplyStep("Starting", 0, 20), ReplyStep("Loading model", 20))
        assertEquals("Loading model 4 s", ReplySteps.live(s, 4_100))
        assertEquals("Loading model 1 s", ReplySteps.live(s, 30))
        assertNull(ReplySteps.live(emptyList(), 5))
    }
    @Test fun summaryDropsQuickStages() {
        val s = listOf(
            ReplyStep("Starting", 0, 2), ReplyStep("Server up", 2, 4), ReplyStep("Loading model", 4, 15_191),
            ReplyStep("Ready", 15_191, 15_674), ReplyStep("Thinking", 15_674, 18_459),
        )
        assertEquals("Loading model 15 s · Thinking 3 s", ReplySteps.summary(s))
    }
    @Test fun fastAnswerHasNoLine() {
        assertNull(ReplySteps.summary(listOf(ReplyStep("Thinking", 0, 300))))
        assertNull(ReplySteps.summary(listOf(ReplyStep("Thinking", 0))))
    }
}
