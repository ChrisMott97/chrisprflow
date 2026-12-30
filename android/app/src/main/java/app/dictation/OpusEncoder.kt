package app.dictation

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import java.io.File

/**
 * Encodes 16 kHz mono 16-bit PCM as Ogg Opus, at about a sixth of the size. Meant to run while recording: a phone
 * needs 2 to 5 s for two minutes of audio. Every method throws when the phone cannot encode.
 */
class OpusEncoder(cacheDir: File) : PcmEncoder {
    private val file = File.createTempFile("upload", ".ogg", cacheDir)
    private val codec: MediaCodec
    private val muxer: MediaMuxer
    private val info = MediaCodec.BufferInfo()
    private var track = -1
    private var fedBytes = 0L
    private var lastPacketUs = -1L
    private var ended = false

    init {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, Wav.SAMPLE_RATE, 1)
        format.setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
        format.setInteger(MediaFormat.KEY_COMPLEXITY, COMPLEXITY)
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG)
        } catch (e: Throwable) {
            codec.release()
            file.delete()
            throw e
        }
    }

    override fun write(pcm: ByteArray) {
        var at = 0
        while (at < pcm.size) at += feed(pcm, at, last = false)
    }

    override fun finish(): ByteArray {
        feed(ByteArray(0), 0, last = true)
        val start = SystemClock.elapsedRealtime()
        while (!ended) {
            drain(WAIT_US)
            check(SystemClock.elapsedRealtime() - start < STALL_MS) { "Opus encoder stalled" }
        }
        muxer.stop()
        check(isComplete(lastPacketUs, (fedBytes / 2).toInt())) { "Opus encoder left off the end of the recording" }
        return file.readBytes()
    }

    override fun close() {
        codec.release()
        runCatching { muxer.release() } // It complains when nothing was written.
        file.delete()
    }

    /** Gives the encoder one buffer of [pcm] from [at], and returns how many bytes that was. */
    private fun feed(pcm: ByteArray, at: Int, last: Boolean): Int {
        val start = SystemClock.elapsedRealtime()
        while (true) {
            val i = codec.dequeueInputBuffer(0)
            if (i >= 0) {
                val buf = codec.getInputBuffer(i)!!
                // Whole samples only: two bytes each.
                val n = minOf(buf.remaining(), pcm.size - at) and 1.inv()
                buf.put(pcm, at, n)
                val timeUs = fedBytes / 2 * 1_000_000L / Wav.SAMPLE_RATE
                codec.queueInputBuffer(i, 0, n, timeUs, if (last) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                fedBytes += n
                while (drain(0)) Unit
                return n
            }
            drain(WAIT_US)
            check(SystemClock.elapsedRealtime() - start < STALL_MS) { "Opus encoder stalled" }
        }
    }

    /** Writes one finished packet to the file. Returns false when there was none within [waitUs]. */
    private fun drain(waitUs: Long): Boolean {
        val o = codec.dequeueOutputBuffer(info, waitUs)
        if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            // The reported format carries the Opus header, which the muxer writes itself.
            track = muxer.addTrack(codec.outputFormat)
            muxer.start()
            return true
        }
        if (o < 0) return false
        val isHeader = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
        if (info.size > 0 && !isHeader) {
            muxer.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
            lastPacketUs = info.presentationTimeUs
        }
        codec.releaseOutputBuffer(o, false)
        ended = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
        return !ended
    }

    companion object {
        private const val BIT_RATE = 32_000

        // The encoder's lowest effort, from 0 to 10. It sounds almost the same as the default at this bit rate, and
        // Whisper hears the same words in both, and in a WAV.
        private const val COMPLEXITY = 0
        private const val WAIT_US = 10_000L

        // A codec that stops answering must not hold up the dictation: the caller sends a WAV instead.
        private const val STALL_MS = 5_000L

        // The last 20 ms packet starts a little before the end. More than this missing means a cut-off note.
        private const val MAX_MISSING_US = 200_000L

        /** Whether packets up to [lastPacketUs] cover a recording of [samples]. A file cut short is still a valid file. */
        fun isComplete(lastPacketUs: Long, samples: Int): Boolean =
            lastPacketUs >= samples * 1_000_000L / Wav.SAMPLE_RATE - MAX_MISSING_US
    }
}
