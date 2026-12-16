package dev.riley.jarvis.data.voice

import kotlin.math.sqrt

/** 16 kHz mono. One Opus frame is 20 ms, which is 320 samples. */
const val SAMPLE_RATE = 16_000
const val FRAME_MS = 20
const val FRAME_SAMPLES = SAMPLE_RATE * FRAME_MS / 1000
const val BIT_RATE = 24_000

/**
 * How long the mic must stay under [SILENCE_RMS] before the turn ends by itself.
 * Riley's pick: about 3 seconds.
 */
const val SILENCE_END_MS = 3_000L

/**
 * RMS of 16-bit samples. A quiet room sits under this; speech is a few thousand.
 * Named so the line between silence and speech is one place.
 */
const val SILENCE_RMS = 400.0

/** RMS that fills the orb. Louder than this stays full. */
const val SPEECH_RMS = 4_000.0

/** Root-mean-square of the first [length] samples. */
fun rms(samples: ShortArray, length: Int = samples.size): Double {
    val n = minOf(length, samples.size)
    if (n <= 0) return 0.0
    var sum = 0.0
    for (i in 0 until n) {
        val s = samples[i].toDouble()
        sum += s * s
    }
    return sqrt(sum / n)
}

/** 0 to 1, for the orb while he is talking. */
fun micLevel(level: Double): Float = (level / SPEECH_RMS).toFloat().coerceIn(0f, 1f)

/** Watches the mic and says when [SILENCE_END_MS] of quiet has passed. */
class SilenceWatch(
    private val silenceMs: Long = SILENCE_END_MS,
    private val threshold: Double = SILENCE_RMS,
) {
    private var quietSince: Long? = null

    /** True once [level] has stayed under the threshold for [silenceMs]. */
    fun heard(level: Double, nowMs: Long): Boolean {
        if (level >= threshold) {
            quietSince = null
            return false
        }
        val start = quietSince ?: nowMs.also { quietSince = it }
        return nowMs - start >= silenceMs
    }

    fun reset() {
        quietSince = null
    }
}
