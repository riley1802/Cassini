package dev.riley.jarvis.data.voice

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

/**
 * The microphone. [onPcm] sees each 20 ms frame of 16 kHz mono speech, on the mic's own thread.
 * It returning is not a request to stop; the owner calls [stop].
 */
interface MicCapture {
    fun start(onPcm: (ShortArray) -> Unit)
    fun stop()
}

/** Plays one Ogg Opus clip, then calls [onDone]. [stop] drops whatever is playing. */
interface SayPlayer {
    fun play(audio: ByteArray, onDone: () -> Unit)
    fun stop()
}

/** 16 kHz mono 16-bit from the voice-recognition mic source, in 20 ms frames. */
class AndroidMic(private val onFailed: (String) -> Unit = {}) : MicCapture {
    @Volatile private var running = false
    private var thread: Thread? = null

    override fun start(onPcm: (ShortArray) -> Unit) {
        if (running) return
        running = true
        thread = Thread({
            runCatching { record(onPcm) }
                .onFailure { onFailed("The microphone couldn't start.") }
        }, "cassini-mic").also { it.start() }
    }

    override fun stop() {
        running = false
        val worker = thread
        if (worker != null && Thread.currentThread() !== worker) worker.join(1_500)
        thread = null
    }

    private fun record(onPcm: (ShortArray) -> Unit) {
        val min = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(min, FRAME_SAMPLES * 8),
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            onFailed("The microphone couldn't start.")
            running = false
            return
        }
        recorder.startRecording()
        val frame = ShortArray(FRAME_SAMPLES)
        var filled = 0
        try {
            while (running) {
                val n = recorder.read(frame, filled, FRAME_SAMPLES - filled)
                if (n < 0) break
                filled += n
                if (filled < FRAME_SAMPLES) continue
                filled = 0
                onPcm(frame.copyOf())
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
            running = false
        }
    }
}
