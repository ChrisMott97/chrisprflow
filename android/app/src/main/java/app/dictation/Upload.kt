package app.dictation

import java.io.File

/** One recording in the form it is sent, and saved for a retry. */
class Upload(val bytes: ByteArray, val contentType: String, val extension: String) {
    companion object {
        private val TYPES = mapOf("ogg" to "audio/ogg", "wav" to "audio/wav")

        /** Compresses [pcm] with [encode]. If that fails, the recording goes out as a plain WAV. */
        fun build(pcm: ByteArray, encode: (ByteArray) -> ByteArray): Upload {
            val ogg = try {
                encode(pcm)
            } catch (e: Throwable) {
                ByteArray(0)
            }
            return if (ogg.isNotEmpty()) of(ogg, "ogg") else of(Wav.wrap(pcm), "wav")
        }

        /** A saved recording, or null when the file is not one. */
        fun fromFile(f: File): Upload? = if (f.extension in TYPES) of(f.readBytes(), f.extension) else null

        private fun of(bytes: ByteArray, extension: String) = Upload(bytes, TYPES.getValue(extension), extension)
    }
}
