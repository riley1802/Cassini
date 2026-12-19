package dev.riley.jarvis.data.voice

/**
 * The speech-to-text models that run on the phone (Moonshine v2, streaming, English). Riley's picks
 * (Dec 18 2026): Moonshine only, downloaded when picked rather than bundled in the APK, and Small is
 * the default. [arch] is the library's `MOONSHINE_MODEL_ARCH_*` value; [sizeMb] is what the download
 * takes on disk (measured from the published files).
 */
enum class SpeechModel(
    val label: String,
    val parameters: String,
    val sizeMb: Int,
    val arch: Int,
) {
    Tiny("Moonshine v2 Tiny", "34M", 46, 2),
    Small("Moonshine v2 Small", "123M", 143, 4),
    Medium("Moonshine v2 Medium", "245M", 270, 5),
    ;

    companion object {
        val Default = Small

        fun fromName(name: String?): SpeechModel = entries.firstOrNull { it.name == name } ?: Default
    }
}

/** Where one model stands on this phone. */
sealed interface SpeechModelStatus {
    data object NotDownloaded : SpeechModelStatus
    /** Not on Wi-Fi: the download waits for Riley to say yes (see [SpeechModels.allowMeteredDownload]). */
    data class NeedsApproval(val sizeMb: Int) : SpeechModelStatus
    data class Downloading(val fraction: Float) : SpeechModelStatus
    data object Ready : SpeechModelStatus
    data class Failed(val reason: String) : SpeechModelStatus
}

/**
 * Turns 16 kHz mono speech into text on the phone, as it arrives. One turn: [begin], many [feed]s,
 * then [finish]. [finish] blocks until the final text is ready, so call it off the main thread.
 */
interface SpeechToText {
    fun begin(onPartial: (String) -> Unit)
    fun feed(samples: ShortArray)
    fun finish(): String
    /**
     * One fresh pass over a whole recording of 16 kHz mono speech, for when the streaming words are
     * not enough: the model sees complete sentences, so punctuation and capitals come out better.
     * Blocks, so call it off the main thread. Returns "" if it can't.
     */
    fun transcribeRecording(samples: ShortArray): String
    fun cancel()
    fun close()
}

/** Whether the phone is on a metered connection (mobile data), where a big download should ask first. */
fun interface DownloadNetwork {
    /** True only when connected and the connection is metered. With no connection, false: the download just fails. */
    fun isMetered(): Boolean
}

/** The model files on disk: whether they are there, and fetching them. */
interface SpeechModelFiles {
    fun isPresent(model: SpeechModel): Boolean
    /** Downloads what is missing, reporting 0..1 as it goes. Blocks; throws if it can't finish. */
    fun download(model: SpeechModel, onProgress: (Float) -> Unit)
    /** Loads the downloaded model into a recognizer. Blocks. */
    fun load(model: SpeechModel): SpeechToText
}

/** Remembers which model Riley picked, across runs. */
interface SelectedSpeechModelStore {
    fun load(): SpeechModel
    fun save(model: SpeechModel)
}
