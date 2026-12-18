package dev.riley.jarvis.data

import android.content.SharedPreferences

/** Where the app remembers the meds Riley logged lately, so the Med button can offer them again. */
interface RecentMedsStore {
    fun load(): List<String>
    fun save(meds: List<String>)
}

class PrefsRecentMedsStore(private val prefs: SharedPreferences) : RecentMedsStore {
    override fun load(): List<String> =
        prefs.getString(KEY, null)?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

    override fun save(meds: List<String>) {
        prefs.edit().putString(KEY, meds.joinToString("\n")).apply()
    }

    private companion object { const val KEY = "recent_meds" }
}

/** The list rules: newest first, no repeats (ignoring case), a short list. */
object RecentMeds {
    const val LIMIT = 8

    /** One line of text, or null when there is nothing to log. */
    fun clean(name: String): String? =
        name.replace('\n', ' ').trim().replace(Regex("\\s+"), " ").takeIf { it.isNotEmpty() }

    /** [med] goes to the front; an earlier copy of it (any case) is dropped. */
    fun remember(list: List<String>, med: String, limit: Int = LIMIT): List<String> {
        val clean = clean(med) ?: return list
        return (listOf(clean) + list.filterNot { it.equals(clean, ignoreCase = true) })
            .take(limit)
    }

    /**
     * What the Med sheet shows: meds in today's log (oldest first, as the log is) come first,
     * newest of them on top, then the ones remembered from earlier days.
     */
    fun merge(stored: List<String>, todays: List<String>, limit: Int = LIMIT): List<String> {
        val seen = HashSet<String>()
        return (todays.asReversed() + stored)
            .mapNotNull { clean(it) }
            .filter { seen.add(it.lowercase()) }
            .take(limit)
    }
}
