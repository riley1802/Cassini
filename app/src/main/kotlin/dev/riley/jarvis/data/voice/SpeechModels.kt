package dev.riley.jarvis.data.voice

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The phone's speech-to-text: which Moonshine model is picked, whether its files are here, and the
 * loaded recognizer for it. A model is downloaded when it is picked (and the default, Small, on the
 * first run), never bundled. Only the picked model is kept loaded.
 */
class SpeechModels(
    private val files: SpeechModelFiles,
    private val store: SelectedSpeechModelStore,
    private val scope: CoroutineScope,
    private val work: CoroutineDispatcher = Dispatchers.IO,
    private val network: DownloadNetwork = DownloadNetwork { false },
) {
    private val lock = Any()
    private val _selected = MutableStateFlow(store.load())
    val selected: StateFlow<SpeechModel> = _selected.asStateFlow()

    private val _status = MutableStateFlow<Map<SpeechModel, SpeechModelStatus>>(
        SpeechModel.entries.associateWith { SpeechModelStatus.NotDownloaded },
    )
    val status: StateFlow<Map<SpeechModel, SpeechModelStatus>> = _status.asStateFlow()

    private val _asking = MutableStateFlow<SpeechModel?>(null)
    /** The model whose mobile-data download is waiting on a yes or no, or null. */
    val asking: StateFlow<SpeechModel?> = _asking.asStateFlow()

    private var engine: SpeechToText? = null
    private var engineModel: SpeechModel? = null
    private var preparing: SpeechModel? = null
    private val allowed = HashSet<SpeechModel>()

    /** App start: see what is on disk, and fetch the picked model if it is missing. */
    fun start() {
        scope.launch(work) {
            for (model in SpeechModel.entries) {
                if (files.isPresent(model)) setStatus(model, SpeechModelStatus.Ready)
            }
            prepare(_selected.value)
        }
    }

    /** Riley picked [model]: remember it, free the old recognizer, and fetch this one if needed. */
    fun select(model: SpeechModel) {
        store.save(model)
        _selected.value = model
        scope.launch(work) {
            synchronized(lock) {
                if (engineModel != model) {
                    engine?.close()
                    engine = null
                    engineModel = null
                }
            }
            prepare(model)
        }
    }

    /** Riley said yes to downloading [model] over mobile data. */
    fun allowMeteredDownload(model: SpeechModel) {
        synchronized(lock) { allowed += model }
        _asking.value = null
        scope.launch(work) { prepare(model) }
    }

    /** Riley said not now. The model stays not downloaded; picking it again asks again. */
    fun declineMeteredDownload() {
        _asking.value = null
    }

    /** The recognizer for the picked model, or null while it is still being fetched or loaded. */
    fun engine(): SpeechToText? = synchronized(lock) {
        if (engineModel == _selected.value) engine else null
    }

    /** What to tell Riley when he taps to talk and the model is not ready; also tries again. */
    fun notReadyMessage(): String {
        val model = _selected.value
        val status = _status.value[model]
        if (status is SpeechModelStatus.NotDownloaded || status is SpeechModelStatus.Failed) {
            scope.launch(work) { prepare(model) }
        }
        return when (status) {
            is SpeechModelStatus.NeedsApproval ->
                "${model.label} needs a ${status.sizeMb} MB download and you're not on Wi-Fi. Open Settings to allow it."

            is SpeechModelStatus.Downloading ->
                "${model.label} is still downloading (${(status.fraction * 100).toInt()}%)."
            is SpeechModelStatus.Failed ->
                "Couldn't download ${model.label}: ${status.reason}. Trying again."
            else -> "${model.label} isn't on this phone yet. Downloading it now."
        }
    }

    private fun prepare(model: SpeechModel) {
        synchronized(lock) {
            if (preparing == model || (engineModel == model && engine != null)) return
            preparing = model
        }
        try {
            if (!files.isPresent(model)) {
                val approved = synchronized(lock) { model in allowed }
                if (!approved && network.isMetered()) {
                    setStatus(model, SpeechModelStatus.NeedsApproval(model.sizeMb))
                    _asking.value = model
                    return
                }
                setStatus(model, SpeechModelStatus.Downloading(0f))
                try {
                    files.download(model) { fraction ->
                        setStatus(model, SpeechModelStatus.Downloading(fraction.coerceIn(0f, 1f)))
                    }
                } catch (e: Exception) {
                    setStatus(model, SpeechModelStatus.Failed(e.message ?: "download stopped"))
                    return
                }
            }
            val loaded = try {
                files.load(model)
            } catch (e: Exception) {
                setStatus(model, SpeechModelStatus.Failed(e.message ?: "couldn't load"))
                return
            }
            setStatus(model, SpeechModelStatus.Ready)
            synchronized(lock) {
                if (_selected.value == model) {
                    engine?.close()
                    engine = loaded
                    engineModel = model
                } else {
                    loaded.close()
                }
            }
        } finally {
            synchronized(lock) { if (preparing == model) preparing = null }
        }
    }

    private fun setStatus(model: SpeechModel, status: SpeechModelStatus) {
        _status.update { it + (model to status) }
    }
}
