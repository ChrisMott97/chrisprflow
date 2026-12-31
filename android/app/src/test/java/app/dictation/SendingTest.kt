package app.dictation

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SendingTest {
    @get:Rule val tmp = TemporaryFolder()

    private val pcm = ByteArray(320_000)
    private val ogg = Upload.build(pcm, byteArrayOf(1, 2, 3))
    private val sent = mutableListOf<String>()

    private val ok = DictateResult.Ok("hello", empty = false, cleaned = true, asrMs = 1, cleanupMs = 1)
    private val serverError = DictateResult.Retryable("502", tryAnother = true)
    private val noNetwork = DictateResult.Retryable("timeout", tryAnother = false, noSignal = true)

    private fun saved(name: String): File = tmp.newFile(name).apply { writeBytes(byteArrayOf(7)) }
    private fun left() = tmp.root.list()!!.sorted()

    @Test
    fun compressedAudioTheServerCannotUseGoesAgainAsWav() {
        val (upload, outcome) = Sending.fresh(ogg, pcm) {
            sent += it.contentType
            if (it.extension == "ogg") serverError else ok
        }
        assertEquals(listOf("audio/ogg", "audio/wav"), sent)
        assertEquals(ok, outcome)
        assertEquals(320_044, upload.bytes.size)
    }

    @Test
    fun whenBothFailTheWavIsTheOneToKeep() {
        val (upload, outcome) = Sending.fresh(ogg, pcm) { serverError }
        assertEquals(serverError, outcome)
        assertEquals("wav", upload.extension)
    }

    @Test
    fun withoutNetworkItIsTriedOnceAndStaysCompressed() {
        val (upload, _) = Sending.fresh(ogg, pcm) { sent += it.contentType; noNetwork }
        assertEquals(listOf("audio/ogg"), sent)
        assertEquals("ogg", upload.extension)
    }

    @Test
    fun aSavedFileTheServerCannotUseDoesNotBlockTheOthers() {
        val texts = mutableListOf<String>()
        val files = listOf(saved("1.ogg"), saved("2.wav"), saved("3.tmp"))
        Sending.saved(files, send = { if (it.extension == "ogg") serverError else ok }, onText = { _, text -> texts += text })
        assertEquals(listOf("hello"), texts)
        assertEquals(listOf("1.ogg", "3.tmp"), left())
    }

    @Test
    fun savedFilesWaitWhenThereIsNoNetwork() {
        Sending.saved(listOf(saved("1.ogg"), saved("2.wav")), send = { sent += it.contentType; noNetwork }, onText = { _, _ -> })
        assertEquals(1, sent.size)
        assertEquals(listOf("1.ogg", "2.wav"), left())
    }

    @Test
    fun aRejectedTokenKeepsEverySavedFile() {
        Sending.saved(listOf(saved("1.ogg"), saved("2.wav")), send = { DictationApi.failure(401, "no") }, onText = { _, _ -> })
        assertEquals(listOf("1.ogg", "2.wav"), left())
    }

    @Test
    fun aSavedFileTheServerRefusesIsKept() {
        Sending.saved(listOf(saved("1.ogg")), send = { DictationApi.failure(415, "no") }, onText = { _, _ -> })
        assertEquals(listOf("1.ogg"), left())
    }

    @Test
    fun aSavedFileWithoutWordsIsDropped() {
        val texts = mutableListOf<String>()
        Sending.saved(listOf(saved("1.ogg")), send = { ok.copy(text = "", empty = true) }, onText = { _, text -> texts += text })
        assertTrue(left().isEmpty())
        assertTrue(texts.isEmpty())
    }

    @Test
    fun theTextIsHandedOverBeforeTheRecordingIsDeleted() {
        val f = saved("1.ogg")
        var there = false
        Sending.saved(listOf(f), send = { ok }, onText = { file, _ -> there = file.exists() })
        assertTrue(there)
        assertTrue(left().isEmpty())
    }

    @Test
    fun aTextThatCannotBeStoredKeepsItsRecording() {
        try {
            Sending.saved(listOf(saved("1.ogg")), send = { ok }, onText = { _, _ -> throw IOException("full") })
        } catch (e: IOException) {
            // How it is reported does not matter here.
        }
        assertEquals(listOf("1.ogg"), left())
    }

    @Test
    fun itReportsThatItIsWaitingForSignal() {
        assertTrue(Sending.saved(listOf(saved("1.ogg")), send = { noNetwork }, onText = { _, _ -> }))
        assertFalse(Sending.saved(listOf(saved("2.ogg")), send = { serverError }, onText = { _, _ -> }))
        assertFalse(Sending.saved(listOf(saved("4.ogg")), send = { DictationApi.failure(401, "no") }, onText = { _, _ -> }))
        assertFalse(Sending.saved(listOf(saved("3.ogg")), send = { ok }, onText = { _, _ -> }))
    }

    @Test
    fun theMessageSaysWhatHappensToTheRecording() {
        assertEquals("No signal. Saved, will send later.", Sending.notice(noNetwork, saved = true))
        assertEquals("Error: 502. Saved, will try again with the next dictation.", Sending.notice(serverError, saved = true))
        assertEquals("No signal, and no space on the phone to save it.", Sending.notice(noNetwork, saved = false))
        assertEquals("Error: 502, and no space on the phone to save it.", Sending.notice(serverError, saved = false))
    }

    @Test
    fun theWavSentInsteadKeepsTheStyle() {
        val styled = Upload.build(pcm, byteArrayOf(1, 2, 3), Style.VERY_SHORT)
        val styles = mutableListOf<Style>()
        val (kept, _) = Sending.fresh(styled, pcm) { styles += it.style; serverError }
        assertEquals(listOf(Style.VERY_SHORT, Style.VERY_SHORT), styles)
        assertEquals("very_short.wav", kept.fileEnd)
    }
}
