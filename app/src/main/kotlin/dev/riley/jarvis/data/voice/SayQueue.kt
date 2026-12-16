package dev.riley.jarvis.data.voice

import java.util.TreeMap

/** One spoken sentence, in the order the hub numbered them. */
data class SayClip(val seq: Int, val audio: ByteArray, val last: Boolean)

/**
 * Holds [SayClip]s until the next seq is here, so a sentence that arrives
 * early waits for the ones before it.
 */
class SayQueue {
    private val waiting = TreeMap<Int, SayClip>()
    private var next = 0

    fun add(seq: Int, audio: ByteArray, last: Boolean) {
        if (seq < next || waiting.containsKey(seq)) return
        waiting[seq] = SayClip(seq, audio, last)
    }

    /** The next clip in order, or null if it has not arrived. */
    fun poll(): SayClip? {
        val clip = waiting.remove(next) ?: return null
        next += 1
        return clip
    }

    fun isEmpty(): Boolean = waiting.isEmpty()

    fun clear() {
        waiting.clear()
        next = 0
    }
}
