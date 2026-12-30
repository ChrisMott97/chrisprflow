package app.dictation

import android.content.Context
import com.konovalov.vad.silero.VadSilero
import com.konovalov.vad.silero.config.FrameSize
import com.konovalov.vad.silero.config.Mode
import com.konovalov.vad.silero.config.SampleRate

/** The Silero speech detector. It remembers what it heard, so use one for each recording and give it frames in order. */
class SileroVad(ctx: Context) : SpeechDetector {
    // No smoothing: silenceDurationMs and speechDurationMs of 0 give the raw per-frame decision.
    private val vad = VadSilero(
        ctx,
        sampleRate = SampleRate.SAMPLE_RATE_16K,
        frameSize = FrameSize.FRAME_SIZE_512,
        mode = Mode.NORMAL,
        silenceDurationMs = 0,
        speechDurationMs = 0,
    )

    override fun isSpeech(frame: ByteArray): Boolean = vad.isSpeech(frame)

    override fun close() = vad.close()

    companion object {
        /** Trims a finished recording. Null when there is no speech in it. */
        fun trim(ctx: Context, pcm: ByteArray): ByteArray? {
            val size = SilenceTrimmer.FRAME * 2
            val flags = SileroVad(ctx).use { vad ->
                BooleanArray(pcm.size / size) { f -> vad.isSpeech(pcm.copyOfRange(f * size, (f + 1) * size)) }
            }
            return if (flags.any { it }) SilenceTrimmer.trim(pcm, flags) else null
        }
    }
}
