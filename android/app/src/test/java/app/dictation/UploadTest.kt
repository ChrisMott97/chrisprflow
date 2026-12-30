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

    private val pcm = ByteArray(3200)

    @Test
    fun usesOggWhenEncodingWorks() {
        val u = Upload.build(pcm) { byteArrayOf(1, 2, 3) }
        assertEquals("audio/ogg", u.contentType)
        assertEquals("ogg", u.extension)
        assertArrayEquals(byteArrayOf(1, 2, 3), u.bytes)
    }

    @Test
    fun fallsBackToWav() {
        val encoders = listOf<(ByteArray) -> ByteArray>({ throw IllegalStateException() }, { ByteArray(0) })
        for (encode in encoders) {
            val u = Upload.build(pcm, encode)
            assertEquals("audio/wav", u.contentType)
            assertEquals("wav", u.extension)
            assertEquals(3244, u.bytes.size)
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
}
