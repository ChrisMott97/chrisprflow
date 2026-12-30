package app.dictation

import java.io.File

/** One recording in the form it is sent, and saved for a retry. */
class Upload(val bytes: ByteArray, val contentType: String, val extension: String) {
    companion object {
        private val TYPES = mapOf("ogg" to "audio/ogg", "wav" to "audio/wav")

        // Starting the encoder takes about 0.2 s, more than a short WAV takes to send on most connections.
        // Measured on an emulator: tune it from encode_ms and request_ms in timings.log.
        private const val MIN_COMPRESS_SECONDS = 10.0

        /** Compresses [pcm] with [encode]. A short recording, or one that fails to encode, goes out as a plain WAV. */
        fun build(pcm: ByteArray, encode: (ByteArray) -> ByteArray): Upload {
            if (Wav.durationSeconds(pcm) < MIN_COMPRESS_SECONDS) return wav(pcm)
            val ogg = try {
                encode(pcm)
            } catch (e: Throwable) {
                ByteArray(0)
            }
            return if (ogg.isNotEmpty()) of(ogg, "ogg") else wav(pcm)
        }

        fun wav(pcm: ByteArray) = of(Wav.wrap(pcm), "wav")

        /** A saved recording, or null when the file is not one. */
        fun fromFile(f: File): Upload? = if (f.extension in TYPES) of(f.readBytes(), f.extension) else null

        private fun of(bytes: ByteArray, extension: String) = Upload(bytes, TYPES.getValue(extension), extension)
    }
}
