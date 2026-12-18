package dev.riley.jarvis.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecentMedsTest {
    @Test
    fun cleanMakesOneTidyLineOrNothing() {
        assertEquals("2 ibuprofen", RecentMeds.clean("  2   ibuprofen \n"))
        assertEquals("a b", RecentMeds.clean("a\nb"))
        assertNull(RecentMeds.clean("   \n "))
    }

    @Test
    fun rememberPutsTheNewestFirstAndDropsEarlierCopiesIgnoringCase() {
        val list = listOf("ibuprofen", "vitamin d")
        assertEquals(listOf("Vitamin D", "ibuprofen"), RecentMeds.remember(list, " Vitamin D "))
        assertEquals(list, RecentMeds.remember(list, "   "))
    }

    @Test
    fun rememberKeepsAShortList() {
        var list = emptyList<String>()
        for (i in 1..12) list = RecentMeds.remember(list, "med $i")
        assertEquals(RecentMeds.LIMIT, list.size)
        assertEquals("med 12", list.first())
        assertEquals("med 5", list.last())
    }

    @Test
    fun mergeShowsTodaysMedsNewestFirstThenTheRememberedOnesWithNoRepeats() {
        val merged = RecentMeds.merge(
            stored = listOf("Ibuprofen", "vitamin d", "melatonin"),
            todays = listOf("allergy pill", "ibuprofen", "allergy pill 2"),
        )
        assertEquals(listOf("allergy pill 2", "ibuprofen", "allergy pill", "vitamin d", "melatonin"), merged)
    }

    @Test
    fun prefsStoreKeepsTheListBetweenRuns() {
        val store = object : RecentMedsStore {
            var saved: List<String> = emptyList()
            override fun load() = saved
            override fun save(meds: List<String>) { saved = meds }
        }
        store.save(RecentMeds.remember(store.load(), "ibuprofen"))
        store.save(RecentMeds.remember(store.load(), "melatonin"))
        assertEquals(listOf("melatonin", "ibuprofen"), store.load())
    }
}
