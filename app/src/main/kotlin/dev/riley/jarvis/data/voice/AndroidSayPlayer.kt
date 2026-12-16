package dev.riley.jarvis.data.voice

import android.media.MediaPlayer
import java.io.File

/** Plays one Ogg Opus clip from a file. The app has no ExoPlayer. */
class AndroidSayPlayer(private val dir: File) : SayPlayer {
    private var player: MediaPlayer? = null

    override fun play(audio: ByteArray, onDone: () -> Unit) {
        stop()
        val file = File.createTempFile("say-", ".ogg", dir)
        file.writeBytes(audio)
        val mp = MediaPlayer()
        player = mp
        mp.setOnCompletionListener {
            file.delete()
            if (player === mp) player = null
            onDone()
        }
        mp.setOnErrorListener { _, _, _ ->
            file.delete()
            if (player === mp) player = null
            onDone()
            true
        }
        try {
            mp.setDataSource(file.absolutePath)
            mp.setOnPreparedListener { it.start() }
            mp.prepareAsync()
        } catch (_: Exception) {
            file.delete()
            if (player === mp) player = null
            runCatching { mp.release() }
            onDone()
        }
    }

    override fun stop() {
        val mp = player ?: return
        player = null
        runCatching {
            mp.setOnCompletionListener(null)
            mp.setOnErrorListener(null)
            mp.reset()
            mp.release()
        }
    }
}
