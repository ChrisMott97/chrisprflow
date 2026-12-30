package app.dictation

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecoveryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val recording by lazy { File(tmp.root, "recording").apply { mkdirs() } }
    private val pending by lazy { File(tmp.root, "pending") }
    private val twoSeconds = ByteArray(64_000) { (it % 100).toByte() }
    private val trimmed = ByteArray(32_000)

    private fun leftover(name: String, pcm: ByteArray = twoSeconds) = File(recording, name).apply { writeBytes(pcm) }
    private fun names(dir: File) = dir.list().orEmpty().sorted()
    private fun rescue(active: File? = null, trim: (ByteArray) -> ByteArray? = { trimmed }) =
        Recovery.rescue(recording, pending, { active }, trim)

    @Test
    fun aLeftoverRecordingBecomesASavedOne() {
        leftover("1700.pcm")
        rescue()
        assertEquals(listOf("1700.wav"), names(pending))
        assertArrayEquals(Wav.wrap(trimmed), File(pending, "1700.wav").readBytes())
        assertEquals(emptyList<String>(), names(recording))
    }

    @Test
    fun theRecordingInProgressIsLeftAlone() {
        val active = leftover("1701.pcm")
        rescue(active)
        assertEquals(listOf("1701.pcm"), names(recording))
        assertEquals(emptyList<String>(), names(pending))
    }

    @Test
    fun nothingWorthKeepingIsDeleted() {
        leftover("1.pcm", ByteArray(3_200)) // 0.1 s
        leftover("2.pcm")
        rescue { null } // No speech in it.
        assertEquals(emptyList<String>(), names(recording))
        assertEquals(emptyList<String>(), names(pending))
    }

    @Test
    fun aTrimmerThatFailsMeansUntrimmedAudio() {
        leftover("3.pcm")
        rescue { error("detector") }
        assertArrayEquals(Wav.wrap(twoSeconds), File(pending, "3.wav").readBytes())
    }

    @Test
    fun aRecordingThatCrashedTheAppIsNotTrimmedAgain() {
        // What is left when the app dies inside trim: the file under its second name.
        var during = emptyList<String>()
        leftover("4.pcm")
        rescue { during = names(recording); trimmed }
        assertEquals(listOf("4.again"), during)

        leftover("5.again")
        var trims = 0
        rescue { trims++; trimmed }
        assertEquals(0, trims)
        assertArrayEquals(Wav.wrap(twoSeconds), File(pending, "5.wav").readBytes())
        assertEquals(emptyList<String>(), names(recording))
    }

    @Test
    fun aHalfWrittenSampleAtTheEndIsDropped() {
        leftover("6.pcm", twoSeconds + 1)
        rescue { error("detector") }
        assertArrayEquals(Wav.wrap(twoSeconds), File(pending, "6.wav").readBytes())
    }

    @Test
    fun withNoFolderThereIsNothingToDo() = Recovery.rescue(File(tmp.root, "none"), pending, { null }) { it }
}
