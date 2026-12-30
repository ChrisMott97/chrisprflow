package app.dictation

import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Where the time went in one dictation. [prepareMs] is what was left of trimming and compressing after stop. [requestMs] covers the upload, the server's [asrMs] and
 * [cleanupMs], and the answer coming back. Numbers and fixed words only, never the dictated text.
 */
data class Timing(
    val result: String,
    val stopToTextMs: Long,
    val prepareMs: Long,
    val requestMs: Long,
    val asrMs: Int,
    val cleanupMs: Int,
    val uploadBytes: Int,
    val audioSeconds: Double,
    val format: String,
) {
    fun line(at: Instant): String =
        "${at.truncatedTo(ChronoUnit.SECONDS)} result=$result stop_to_text_ms=$stopToTextMs prepare_ms=$prepareMs " +
            "request_ms=$requestMs asr_ms=$asrMs cleanup_ms=$cleanupMs " +
            "upload_bytes=$uploadBytes audio_s=${"%.1f".format(Locale.ROOT, audioSeconds)} format=$format"
}

object Timings {
    /** Adds [line] to `timings.log` in [dir]. A dictation never fails because of this. */
    fun append(dir: File?, line: String) {
        if (dir == null) return
        try {
            File(dir, "timings.log").appendText("$line\n")
        } catch (e: IOException) {
            // Storage is full or not available: this line is lost, the dictation is not.
        }
    }
}
