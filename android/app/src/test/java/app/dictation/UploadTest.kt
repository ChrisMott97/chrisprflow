package app.dictation

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UploadTest {
    @get:Rule val tmp = TemporaryFolder()

    // 10 s, the shortest recording that is compressed.
    private val pcm = ByteArray(320_000)

    @Test
    fun usesOggWhenEncodingWorks() {
        val u = Upload.build(pcm, byteArrayOf(1, 2, 3))
        assertEquals("audio/ogg", u.contentType)
        assertEquals("ogg", u.extension)
        assertArrayEquals(byteArrayOf(1, 2, 3), u.bytes)
    }

    @Test
    fun shortRecordingsAreNotCompressed() {
        val u = Upload.build(ByteArray(319_998), byteArrayOf(1, 2, 3))
        assertEquals("audio/wav", u.contentType)
        assertEquals(320_042, u.bytes.size)
    }

    @Test
    fun fallsBackToWav() {
        for (ogg in listOf(null, ByteArray(0))) {
            val u = Upload.build(pcm, ogg)
            assertEquals("audio/wav", u.contentType)
            assertEquals("wav", u.extension)
            assertEquals(320_044, u.bytes.size)
        }
    }

    @Test
    fun savedFilesKeepTheirType() {
        fun file(name: String): File = tmp.newFile(name).apply { writeBytes(byteArrayOf(7)) }
        val wav = Upload.fromFile(file("1.wav"))!!
        val ogg = Upload.fromFile(file("2.ogg"))!!
        assertEquals("audio/wav", wav.contentType)
        assertEquals("audio/ogg", ogg.contentType)
        assertArrayEquals(byteArrayOf(7), ogg.bytes)
        assertNull(Upload.fromFile(file("3.tmp")))
    }

    @Test
    fun aSavedRecordingKeepsItsStyle() {
        for ((style, name) in listOf(Style.VERY_SHORT to "1700.very_short.ogg", Style.SHORT to "1700.short.ogg")) {
            Recovery.save(tmp.root, "1700", Upload.build(pcm, byteArrayOf(1, 2, 3), style))
            val file = File(tmp.root, name)
            val back = Upload.fromFile(file)!!
            assertEquals(style, back.style)
            assertEquals("audio/ogg", back.contentType)
            // Its text is stored under the time it was recorded, which the app shows.
            val texts = tmp.newFolder()
            Recovered.add(texts, Upload.nameOf(file), "hi")
            assertEquals(listOf(1700L), Recovered.list(texts).map { it.at })
        }
    }

    @Test
    fun aNormalRecordingIsNamedAsBefore() {
        Recovery.save(tmp.root, "1700", Upload.build(pcm, byteArrayOf(1, 2, 3)))
        assertEquals(listOf("1700.ogg"), tmp.root.list()!!.toList())
        assertEquals(Style.NORMAL, Upload.fromFile(File(tmp.root, "1700.ogg"))!!.style)
        assertEquals("1700", Upload.nameOf(File(tmp.root, "1700.ogg")))
    }
}
