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

    private fun metered(isMetered: Boolean = true) = SpeechModels(files, store, scope, Dispatchers.Unconfined, DownloadNetwork { isMetered })

    @Test fun onMobileDataADownloadAsksFirstAndNothingIsFetchedUntilHeSaysYes() {
        val m = metered()
        m.start()
        assertEquals(SpeechModelStatus.NeedsApproval(SpeechModel.Small.sizeMb), m.status.value[SpeechModel.Small])
        assertEquals(SpeechModel.Small, m.asking.value)
        assertTrue(files.downloaded.isEmpty())
        assertNull(m.engine())
        assertTrue(m.notReadyMessage().contains("not on Wi-Fi"))
        assertTrue(files.downloaded.isEmpty())

        m.allowMeteredDownload(SpeechModel.Small)
        assertNull(m.asking.value)
        assertEquals(listOf(SpeechModel.Small), files.downloaded)
        assertNotNull(m.engine())
    }

    @Test fun sayingNotNowLeavesItUndownloadedAndPickingItAgainAsksAgain() {
        val m = metered()
        m.start()
        m.declineMeteredDownload()
        assertNull(m.asking.value)
        assertEquals(SpeechModelStatus.NeedsApproval(SpeechModel.Small.sizeMb), m.status.value[SpeechModel.Small])
        assertTrue(files.downloaded.isEmpty())
        m.select(SpeechModel.Small)
        assertEquals(SpeechModel.Small, m.asking.value)
    }

    @Test fun onWifiItNeverAsks() {
        val wifi = metered(isMetered = false)
        wifi.start()
        assertNull(wifi.asking.value)
        assertEquals(listOf(SpeechModel.Small), files.downloaded)
    }

    @Test fun aModelAlreadyOnThePhoneNeverAsksEvenOnMobileData() {
        files.onDisk += SpeechModel.Small
        val m = metered()
        m.start()
        assertNull(m.asking.value)
        assertNotNull(m.engine())
    }

    @Test fun pickingAnotherModelOnMobileDataAsksForThatOne() {
        files.onDisk += SpeechModel.Small
        val m = metered()
        m.start()
        assertNull(m.asking.value)
        m.select(SpeechModel.Medium)
        assertEquals(SpeechModel.Medium, m.asking.value)
        assertEquals(SpeechModelStatus.NeedsApproval(SpeechModel.Medium.sizeMb), m.status.value[SpeechModel.Medium])
        assertTrue(files.downloaded.isEmpty())
    }

    private class Loaded(val model: SpeechModel, val recognizer: Recognizer) {
        val closed get() = recognizer.closed
    }

    private class Recognizer : SpeechToText {
        var closed = false
        override fun begin(onPartial: (String) -> Unit) {}
        override fun feed(samples: ShortArray) {}
        override fun finish() = ""
        override fun transcribeRecording(samples: ShortArray) = ""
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
