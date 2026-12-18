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
        assertNull(ReplySteps.caption(listOf(ReplyStep("Thinking", 0, 300)), emptyList()))
    }
    @Test fun sourceTagFormatsSingleOrOldestDate() {
        assertEquals("from Dec 3", ReplySteps.sourceTag(listOf("2026-12-03")))
        assertEquals("from Dec 3", ReplySteps.sourceTag(listOf("2026-12-10", "2026-12-03", "2026-12-07")))
        assertNull(ReplySteps.sourceTag(emptyList()))
        assertNull(ReplySteps.sourceTag(listOf("not-a-date")))
    }
    @Test fun captionPutsSourceTagAtFront() {
        val slow = listOf(ReplyStep("Searching old messages", 0, 1_100), ReplyStep("Thinking", 1_100, 3_900))
        assertEquals(
            "from Dec 3 · Searching old messages 1 s · Thinking 3 s",
            ReplySteps.caption(slow, listOf("2026-12-08", "2026-12-03")),
        )
        assertEquals(
            "from Dec 3",
            ReplySteps.caption(listOf(ReplyStep("Searching old messages", 0, 120)), listOf("2026-12-03")),
        )
        assertEquals("Searching old messages 1 s · Thinking 3 s", ReplySteps.caption(slow, emptyList()))
    }
}
