package app.dictation

import java.io.File
import java.time.Instant
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TimingsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val timing = Timing("ok", 1900, 40, 60, 1700, 480, 900, 81234, 20.5, "ogg")

    @Test
    fun oneLineOfNumbers() {
        val expected =
            "2026-12-30T10:00:00Z result=ok stop_to_text_ms=1900 trim_ms=40 encode_ms=60 request_ms=1700 " +
                "asr_ms=480 cleanup_ms=900 upload_bytes=81234 audio_s=20.5 format=ogg"
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY) // Would write 20,5.
            assertEquals(expected, timing.line(Instant.parse("2026-12-30T10:00:00Z")))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun appendsOneLineEach() {
        Timings.append(tmp.root, "a")
        Timings.append(tmp.root, "b")
        assertEquals(listOf("a", "b"), File(tmp.root, "timings.log").readLines())
    }

    @Test
    fun missingFolderIsIgnored() {
        Timings.append(null, "a")
        Timings.append(File(tmp.root, "not/there"), "a")
    }
}
