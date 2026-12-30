package app.dictation

import java.io.File
import org.junit.Assert.assertEquals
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
    private val noNetwork = DictateResult.Retryable("timeout", tryAnother = false)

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
        Sending.saved(files, send = { if (it.extension == "ogg") serverError else ok }, onText = { texts += it })
        assertEquals(listOf("hello"), texts)
        assertEquals(listOf("1.ogg", "3.tmp"), left())
    }

    @Test
    fun savedFilesWaitWhenThereIsNoNetwork() {
        Sending.saved(listOf(saved("1.ogg"), saved("2.wav")), send = { sent += it.contentType; noNetwork }, onText = {})
        assertEquals(1, sent.size)
        assertEquals(listOf("1.ogg", "2.wav"), left())
    }

    @Test
    fun aRejectedTokenKeepsEverySavedFile() {
        Sending.saved(listOf(saved("1.ogg"), saved("2.wav")), send = { DictationApi.failure(401, "no") }, onText = {})
        assertEquals(listOf("1.ogg", "2.wav"), left())
    }

    @Test
    fun aRejectedOrEmptySavedFileIsDropped() {
        val texts = mutableListOf<String>()
        val answers = ArrayDeque(listOf(DictateResult.Fatal("415"), ok.copy(text = "", empty = true)))
        Sending.saved(listOf(saved("1.ogg"), saved("2.ogg")), send = { answers.removeFirst() }, onText = { texts += it })
        assertTrue(left().isEmpty())
        assertTrue(texts.isEmpty())
    }
}
