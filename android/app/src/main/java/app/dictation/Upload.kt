package app.dictation

import java.io.File

/** One recording in the form it is sent, and saved for a retry. */
class Upload(val bytes: ByteArray, val contentType: String, val extension: String, val style: Style = Style.NORMAL) {
    /** What the name of its file ends with. This is how a saved recording keeps its style: "very_short.ogg". */
    val fileEnd get() = if (style.api == null) extension else "${style.api}.$extension"

    companion object {
        private val TYPES = mapOf("ogg" to "audio/ogg", "wav" to "audio/wav")

        // A shorter WAV is small enough to send as it is.
        private const val MIN_COMPRESS_SECONDS = 10.0

        /** Sends [ogg], the compressed form of [pcm]. A short recording, or one without it, goes out as a plain WAV. */
        fun build(pcm: ByteArray, ogg: ByteArray?, style: Style = Style.NORMAL): Upload {
            val short = Wav.durationSeconds(pcm) < MIN_COMPRESS_SECONDS
            return if (short || ogg == null || ogg.isEmpty()) wav(pcm, style) else of(ogg, "ogg", style)
        }

        fun wav(pcm: ByteArray, style: Style = Style.NORMAL) = of(Wav.wrap(pcm), "wav", style)

        fun isOne(f: File) = f.extension in TYPES

        /** A saved recording, or null when the file is not one. */
        fun fromFile(f: File): Upload? =
            if (isOne(f)) of(f.readBytes(), f.extension, Style.of(f.nameWithoutExtension.substringAfter('.', ""))) else null

        /** The name of a saved recording without its style and type: the time it started. */
        fun nameOf(f: File) = f.name.substringBefore('.')

        private fun of(bytes: ByteArray, extension: String, style: Style) =
            Upload(bytes, TYPES.getValue(extension), extension, style)
    }
}
