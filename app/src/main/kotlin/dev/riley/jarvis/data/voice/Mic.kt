package dev.riley.jarvis.data.voice

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaRecorder
import java.nio.ByteOrder

/**
 * The microphone. [onPcm] sees each 20 ms frame (for silence and the orb).
 * [onPacket] sees each Opus packet from the encoder. [onPcm] returning is not
 * a request to stop; the owner calls [stop].
 */
interface MicCapture {
    fun start(onPcm: (ShortArray) -> Unit, onPacket: (ByteArray) -> Unit)
    fun stop()
}

/** Plays one Ogg Opus clip, then calls [onDone]. [stop] drops whatever is playing. */
interface SayPlayer {
    fun play(audio: ByteArray, onDone: () -> Unit)
    fun stop()
}

/**
 * 16 kHz mono into Android's Opus encoder at 24 kbit/s, 20 ms frames.
 * The encoder's audio/opus output is one raw packet per frame (no Ogg).
 * A buffer marked as codec config is the header, not audio, so it is dropped.
 */
class AndroidMic(private val onFailed: (String) -> Unit = {}) : MicCapture {
    @Volatile private var running = false
    private var thread: Thread? = null

    override fun start(onPcm: (ShortArray) -> Unit, onPacket: (ByteArray) -> Unit) {
        if (running) return
        running = true
        thread = Thread({
            runCatching { record(onPcm, onPacket) }
                .onFailure { onFailed("The microphone couldn't start.") }
        }, "cassini-mic").also { it.start() }
    }

    override fun stop() {
        running = false
        val worker = thread
        if (worker != null && Thread.currentThread() !== worker) worker.join(1_500)
        thread = null
    }

    private fun record(onPcm: (ShortArray) -> Unit, onPacket: (ByteArray) -> Unit) {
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
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, SAMPLE_RATE, 1)
        format.setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        recorder.startRecording()
        val frame = ShortArray(FRAME_SAMPLES)
        val info = MediaCodec.BufferInfo()
        var filled = 0
        var ptsUs = 0L
        try {
            while (running) {
                val n = recorder.read(frame, filled, FRAME_SAMPLES - filled)
                if (n < 0) break
                filled += n
                if (filled < FRAME_SAMPLES) continue
                val copy = frame.copyOf()
                filled = 0
                onPcm(copy)
                val inIndex = codec.dequeueInputBuffer(10_000)
                if (inIndex >= 0) {
                    val buf = codec.getInputBuffer(inIndex)
                    if (buf != null) {
                        buf.clear()
                        buf.order(ByteOrder.LITTLE_ENDIAN)
                        for (sample in copy) buf.putShort(sample)
                        codec.queueInputBuffer(inIndex, 0, FRAME_SAMPLES * 2, ptsUs, 0)
                        ptsUs += FRAME_MS * 1_000L
                    }
                }
                while (true) {
                    val out = codec.dequeueOutputBuffer(info, 0)
                    if (out == MediaCodec.INFO_TRY_AGAIN_LATER || out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) break
                    if (out < 0) break
                    try {
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (!config && info.size > 0) {
                            val ob = codec.getOutputBuffer(out)
                            if (ob != null) {
                                val packet = ByteArray(info.size)
                                ob.position(info.offset)
                                ob.get(packet)
                                onPacket(packet)
                            }
                        }
                    } finally {
                        codec.releaseOutputBuffer(out, false)
                    }
                }
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
            runCatching { codec.stop() }
            codec.release()
            running = false
        }
    }
}
