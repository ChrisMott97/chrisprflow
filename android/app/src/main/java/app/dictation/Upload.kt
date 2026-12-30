package app.dictation

import java.io.File

/** One recording in the form it is sent, and saved for a retry. */
class Upload(val bytes: ByteArray, val contentType: String, val extension: String) {
    companion object {
        private val TYPES = mapOf("ogg" to "audio/ogg", "wav" to "audio/wav")

        // A shorter WAV is small enough to send as it is.
        private const val MIN_COMPRESS_SECONDS = 10.0

        /** Sends [ogg], the compressed form of [pcm]. A short recording, or one without it, goes out as a plain WAV. */
        fun build(pcm: ByteArray, ogg: ByteArray?): Upload {
            val short = Wav.durationSeconds(pcm) < MIN_COMPRESS_SECONDS
            return if (short || ogg == null || ogg.isEmpty()) wav(pcm) else of(ogg, "ogg")
        }

        fun wav(pcm: ByteArray) = of(Wav.wrap(pcm), "wav")

        fun isOne(f: File) = f.extension in TYPES

        /** A saved recording, or null when the file is not one. */
        fun fromFile(f: File): Upload? = if (isOne(f)) of(f.readBytes(), f.extension) else null

        private fun of(bytes: ByteArray, extension: String) = Upload(bytes, TYPES.getValue(extension), extension)
    }
}
