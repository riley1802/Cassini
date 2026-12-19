package dev.riley.jarvis.data.voice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechModelsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val files = RecordingFiles()
    private val store = MemoryStore()

    @After fun tearDown() = scope.cancel()

    private fun models() = SpeechModels(files, store, scope, Dispatchers.Unconfined)

    @Test fun smallIsTheDefaultAndTheOnlyKindOfModelIsMoonshine() {
        assertEquals(SpeechModel.Small, SpeechModel.Default)
        assertEquals(SpeechModel.Small, models().selected.value)
        assertEquals(listOf("Moonshine v2 Tiny", "Moonshine v2 Small", "Moonshine v2 Medium"), SpeechModel.entries.map { it.label })
        assertEquals(listOf(2, 4, 5), SpeechModel.entries.map { it.arch })
    }

    @Test fun anUnknownSavedNameFallsBackToTheDefault() {
        assertEquals(SpeechModel.Default, SpeechModel.fromName(null))
        assertEquals(SpeechModel.Default, SpeechModel.fromName("Nemotron"))
        assertEquals(SpeechModel.Medium, SpeechModel.fromName("Medium"))
    }

    @Test fun theFirstRunFetchesTheDefaultAndLoadsIt() {
        val m = models()
        assertNull(m.engine())
        m.start()
        assertEquals(listOf(SpeechModel.Small), files.downloaded)
        assertEquals(SpeechModelStatus.Ready, m.status.value[SpeechModel.Small])
        assertEquals(SpeechModelStatus.NotDownloaded, m.status.value[SpeechModel.Tiny])
        assertNotNull(m.engine())
    }

    @Test fun aModelAlreadyOnTheDiskIsNotFetchedAgain() {
        files.onDisk += SpeechModel.Small
        val m = models()
        m.start()
        assertTrue(files.downloaded.isEmpty())
        assertEquals(SpeechModelStatus.Ready, m.status.value[SpeechModel.Small])
        assertNotNull(m.engine())
    }

    @Test fun pickingAModelRemembersItDownloadsItAndFreesTheOldRecognizer() {
        files.onDisk += SpeechModel.Small
        val m = models()
        m.start()
        val small = files.loaded.single()
        m.select(SpeechModel.Medium)
        assertEquals(SpeechModel.Medium, store.model)
        assertEquals(SpeechModel.Medium, m.selected.value)
        assertEquals(listOf(SpeechModel.Medium), files.downloaded)
        assertTrue(small.closed)
        assertEquals(SpeechModel.Medium, files.loaded.last().model)
        assertEquals(files.loaded.last().recognizer, m.engine())
        // Small stays on the disk; picking it again needs no download.
        m.select(SpeechModel.Small)
        assertEquals(listOf(SpeechModel.Medium), files.downloaded)
    }

    @Test fun aFailedDownloadShowsWhyAndTheNextTapTriesAgain() {
        files.failDownloads = "no connection"
        val m = models()
        m.start()
        assertEquals(SpeechModelStatus.Failed("no connection"), m.status.value[SpeechModel.Small])
        assertNull(m.engine())
        files.failDownloads = null
        val message = m.notReadyMessage()
        assertTrue(message, message.contains("no connection"))
        assertEquals(SpeechModelStatus.Ready, m.status.value[SpeechModel.Small])
        assertNotNull(m.engine())
    }

    @Test fun progressIsReportedWhileDownloading() {
        files.progress = listOf(0.25f, 0.5f)
        val seen = mutableListOf<SpeechModelStatus?>()
        val m = models()
        scope.let { _ ->
            files.onProgress = { seen += m.status.value[SpeechModel.Small] }
            m.start()
        }
        assertTrue(seen.contains(SpeechModelStatus.Downloading(0.25f)))
        assertTrue(seen.contains(SpeechModelStatus.Downloading(0.5f)))
    }

    private class Loaded(val model: SpeechModel, val recognizer: Recognizer) {
        val closed get() = recognizer.closed
    }

    private class Recognizer : SpeechToText {
        var closed = false
        override fun begin(onPartial: (String) -> Unit) {}
        override fun feed(samples: ShortArray) {}
        override fun finish() = ""
        override fun cancel() {}
        override fun close() { closed = true }
    }

    private class RecordingFiles : SpeechModelFiles {
        val onDisk = mutableSetOf<SpeechModel>()
        val downloaded = mutableListOf<SpeechModel>()
        val loaded = mutableListOf<Loaded>()
        var failDownloads: String? = null
        var progress: List<Float> = emptyList()
        var onProgress: () -> Unit = {}
        override fun isPresent(model: SpeechModel) = model in onDisk
        override fun download(model: SpeechModel, onProgress: (Float) -> Unit) {
            failDownloads?.let { throw java.io.IOException(it) }
            for (p in progress) {
                onProgress(p)
                this.onProgress()
            }
            downloaded += model
            onDisk += model
        }
        override fun load(model: SpeechModel): SpeechToText {
            val r = Recognizer()
            loaded += Loaded(model, r)
            return r
        }
    }

    private class MemoryStore : SelectedSpeechModelStore {
        var model = SpeechModel.Default
        override fun load() = model
        override fun save(model: SpeechModel) { this.model = model }
    }
}
