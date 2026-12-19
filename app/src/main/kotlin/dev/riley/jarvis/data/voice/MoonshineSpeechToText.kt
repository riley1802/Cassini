package dev.riley.jarvis.data.voice

import ai.moonshine.voice.AssetDownloader
import ai.moonshine.voice.ModelCache
import ai.moonshine.voice.ModelSpec
import ai.moonshine.voice.Transcriber
import ai.moonshine.voice.TranscriptEvent
import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.util.concurrent.Executors
import java.util.function.Consumer

/**
 * One loaded Moonshine streaming model. Audio goes in as it is spoken; the library makes new words
 * every half second or so, and [finish] flushes what is left and returns the whole text.
 *
 * The library's own calls run on one worker thread, not the mic's. A pass that makes new words can take
 * longer than the 20 ms of audio it was handed (measured: up to 0.4 s for Medium on the emulator), and
 * the mic must never wait on it or it would drop audio.
 */
class MoonshineSpeechToText(private val transcriber: Transcriber) : SpeechToText {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "cassini-stt").also { t -> t.isDaemon = true } }
    private val lock = Any()
    private val done = ArrayList<String>()
    private var current = ""
    private var onPartial: (String) -> Unit = {}

    private val listener = Consumer<TranscriptEvent> { event ->
        val shown: String
        synchronized(lock) {
            when (event) {
                is TranscriptEvent.LineCompleted -> {
                    event.line.text?.trim()?.takeIf { it.isNotEmpty() }?.let { done += it }
                    current = ""
                }
                is TranscriptEvent.LineStarted -> current = event.line.text.orEmpty()
                is TranscriptEvent.LineTextChanged -> current = event.line.text.orEmpty()
                is TranscriptEvent.LineUpdated -> current = event.line.text.orEmpty()
                else -> return@Consumer
            }
            shown = (done + current.trim()).filter { it.isNotEmpty() }.joinToString(" ")
        }
        onPartial(shown)
    }

    override fun begin(onPartial: (String) -> Unit) {
        synchronized(lock) {
            done.clear()
            current = ""
        }
        this.onPartial = onPartial
        worker.submit {
            transcriber.removeAllListeners()
            transcriber.addListener(listener)
            transcriber.start()
        }
    }

    override fun feed(samples: ShortArray) {
        val floats = FloatArray(samples.size) { samples[it] / 32768f }
        worker.execute { transcriber.addAudio(floats, SAMPLE_RATE) }
    }

    override fun finish(): String {
        // Queued behind every frame already fed, so the forced last pass sees all the audio.
        worker.submit { transcriber.stop() }.get()
        return synchronized(lock) { (done + current.trim()).filter { it.isNotEmpty() }.joinToString(" ") }
    }

    override fun transcribeRecording(samples: ShortArray): String {
        if (samples.isEmpty()) return ""
        val floats = FloatArray(samples.size) { samples[it] / 32768f }
        return runCatching {
            // On the worker like every other call, so it can't overlap a pass already running.
            worker.submit<String> {
                val transcript = transcriber.transcribeWithoutStreaming(floats, SAMPLE_RATE)
                transcript?.lines.orEmpty()
                    .mapNotNull { it.text?.trim()?.takeIf { text -> text.isNotEmpty() } }
                    .joinToString(" ")
            }.get()
        }.getOrDefault("")
    }

    override fun cancel() {
        worker.execute { runCatching { transcriber.stop() } }
    }

    override fun close() {
        worker.submit {
            transcriber.removeAllListeners()
            transcriber.close()
        }.get()
        worker.shutdown()
    }
}

/** The Moonshine library's own downloader and cache, in the app's private storage. */
class MoonshineFiles(context: Context) : SpeechModelFiles {
    private val appContext = context.applicationContext
    private val downloader = AssetDownloader()

    private fun spec(model: SpeechModel) = ModelSpec.stt("en", model.arch, false)

    /** The folder this model's files live in (the library keeps one folder per model). */
    private fun directory(model: SpeechModel) = ModelCache.directoryFor(appContext, spec(model), null)

    override fun isPresent(model: SpeechModel): Boolean = downloader.isModelPresent(directory(model), spec(model))

    override fun download(model: SpeechModel, onProgress: (Float) -> Unit) {
        downloader.ensureModelPresent(directory(model), spec(model)) { _, fileIndex, totalFiles, bytes, total ->
            val within = if (total > 0) bytes.toFloat() / total else 0f
            onProgress(if (totalFiles > 0) ((fileIndex - 1) + within) / totalFiles else within)
        }
        onProgress(1f)
    }

    override fun load(model: SpeechModel): SpeechToText {
        val transcriber = Transcriber()
        transcriber.loadFromFiles(directory(model).absolutePath, model.arch)
        return MoonshineSpeechToText(transcriber)
    }
}

/** Mobile data counts as metered; Wi-Fi and ethernet do not. */
class AndroidDownloadNetwork(context: Context) : DownloadNetwork {
    private val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)

    override fun isMetered(): Boolean {
        val network = manager?.activeNetwork ?: return false
        val caps = manager.getNetworkCapabilities(network) ?: return false
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}

class PrefsSelectedSpeechModel(private val prefs: SharedPreferences) : SelectedSpeechModelStore {
    override fun load(): SpeechModel = SpeechModel.fromName(prefs.getString(KEY, null))
    override fun save(model: SpeechModel) = prefs.edit().putString(KEY, model.name).apply()

    private companion object { const val KEY = "speech_model" }
}
