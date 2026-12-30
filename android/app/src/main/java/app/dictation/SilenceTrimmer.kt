package app.dictation

import java.io.ByteArrayOutputStream

/**
 * Cuts every silence longer than [MAX_SILENCE_SAMPLES] down to [KEEP_SILENCE_SAMPLES], and passes the rest to [emit].
 * Same rule as the Mac client: over 1 s becomes 0.3 s.
 * Silence at the very start and end is cut harder, to [EDGE_SILENCE_SAMPLES] whatever its length:
 * Whisper tends to invent a closing "Thank you" when a recording ends in silence.
 */
class SilenceTrimmer(private val emit: (ByteArray) -> Unit) {
    // How much of a silence to keep depends on what comes after it, so it waits here.
    private val silence = ByteArrayOutputStream()
    private var heardSpeech = false
    private var last = false

    /** The next piece of audio, and whether it is speech. */
    fun add(audio: ByteArray, speech: Boolean) {
        if (speech) {
            val held = silence.toByteArray()
            silence.reset()
            when {
                !heardSpeech && held.size > EDGE_BYTES -> emit(held.copyOfRange(held.size - EDGE_BYTES, held.size))
                heardSpeech && held.size > MAX_SILENCE_SAMPLES * 2 -> {
                    val half = KEEP_SILENCE_SAMPLES / 2 * 2
                    emit(held.copyOf(half) + held.copyOfRange(held.size - half, held.size))
                }
                held.isNotEmpty() -> emit(held)
            }
            emit(audio)
            heardSpeech = true
        } else {
            silence.write(audio)
        }
        last = speech
    }

    /** Ends the recording. [rest] is what was left over after the last full frame, and counts as more of the same. */
    fun end(rest: ByteArray) {
        val whole = rest.copyOf(rest.size and 1.inv())
        if (whole.isNotEmpty()) add(whole, last)
        val held = silence.toByteArray()
        if (held.isNotEmpty()) emit(held.copyOf(minOf(held.size, EDGE_BYTES)))
    }

    companion object {
        const val FRAME = 512
        const val MAX_SILENCE_SAMPLES = Wav.SAMPLE_RATE // 1 s
        const val KEEP_SILENCE_SAMPLES = Wav.SAMPLE_RATE * 3 / 10 // 0.3 s
        const val EDGE_SILENCE_SAMPLES = Wav.SAMPLE_RATE / 5 // 0.2 s
        private const val EDGE_BYTES = EDGE_SILENCE_SAMPLES * 2

        /** Trims a finished recording. [speech] has one flag per [FRAME] samples. */
        fun trim(pcm: ByteArray, speech: BooleanArray): ByteArray {
            val out = ByteArrayOutputStream(pcm.size)
            val trimmer = SilenceTrimmer { out.write(it) }
            val size = FRAME * 2
            for (f in speech.indices) trimmer.add(pcm.copyOfRange(f * size, (f + 1) * size), speech[f])
            trimmer.end(pcm.copyOfRange(speech.size * size, pcm.size))
            return out.toByteArray()
        }
    }
}
