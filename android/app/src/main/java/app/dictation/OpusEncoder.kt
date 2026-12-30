package app.dictation

import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import java.io.File
import java.nio.ByteBuffer

/** Encodes 16 kHz mono 16-bit PCM as Ogg Opus, at about a sixth of the size. */
object OpusEncoder {
    private const val BIT_RATE = 32_000

    // The encoder's lowest effort, from 0 to 10. The default takes four times as long on the
    // emulator and sounds almost the same at this bit rate. A real phone is about ten times slower than the emulator.
    private const val COMPLEXITY = 0
    private const val WAIT_US = 10_000L

    // A codec that stops answering must not hold up the dictation: the caller sends a WAV instead.
    private const val STALL_MS = 5_000L

    // The last 20 ms packet starts a little before the end. More than this missing means a cut-off note.
    private const val MAX_MISSING_US = 200_000L

    /** Throws when the phone cannot encode. */
    fun encode(ctx: Context, pcm: ByteArray): ByteArray {
        val file = File.createTempFile("upload", ".ogg", ctx.cacheDir)
        try {
            encodeTo(file, pcm)
            return file.readBytes()
        } finally {
            file.delete()
        }
    }

    private fun encodeTo(file: File, pcm: ByteArray) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, Wav.SAMPLE_RATE, 1)
        format.setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
        format.setInteger(MediaFormat.KEY_COMPLEXITY, COMPLEXITY)
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        var muxer: MediaMuxer? = null
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG)
            val lastPacketUs = run(codec, muxer, pcm)
            muxer.stop()
            check(isComplete(lastPacketUs, pcm.size / 2)) { "Opus encoder left off the end of the recording" }
        } finally {
            codec.release()
            muxer?.release()
        }
    }

    /** Whether packets up to [lastPacketUs] cover a recording of [samples]. A file cut short is still a valid file. */
    fun isComplete(lastPacketUs: Long, samples: Int): Boolean =
        lastPacketUs >= samples * 1_000_000L / Wav.SAMPLE_RATE - MAX_MISSING_US

    /** Returns the start time of the last packet written, or -1 when there was none. */
    private fun run(codec: MediaCodec, muxer: MediaMuxer, pcm: ByteArray): Long {
        val info = MediaCodec.BufferInfo()
        var fed = 0
        var allFed = false
        var track = -1
        var lastPacketUs = -1L
        var lastProgress = SystemClock.elapsedRealtime()
        while (true) {
            var fedNow = false
            if (!allFed) {
                val i = codec.dequeueInputBuffer(0)
                if (i >= 0) {
                    fedNow = true
                    val buf: ByteBuffer = codec.getInputBuffer(i)!!
                    // Whole samples only: two bytes each.
                    val n = minOf(buf.remaining(), pcm.size - fed) and 1.inv()
                    buf.put(pcm, fed, n)
                    val timeUs = fed / 2 * 1_000_000L / Wav.SAMPLE_RATE
                    fed += n
                    allFed = pcm.size - fed < 2
                    codec.queueInputBuffer(i, 0, n, timeUs, if (allFed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    lastProgress = SystemClock.elapsedRealtime()
                }
            }
            // Wait only when there was nothing to feed. Waiting on every 20 ms frame would make encoding
            // take half as long as the recording.
            val o = codec.dequeueOutputBuffer(info, if (fedNow) 0 else WAIT_US)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                // The reported format carries the Opus header, which the muxer writes itself.
                track = muxer.addTrack(codec.outputFormat)
                muxer.start()
            } else if (o >= 0) {
                val isHeader = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                if (info.size > 0 && !isHeader) {
                    muxer.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                    lastPacketUs = info.presentationTimeUs
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return lastPacketUs
                lastProgress = SystemClock.elapsedRealtime()
            }
            check(SystemClock.elapsedRealtime() - lastProgress < STALL_MS) { "Opus encoder stalled" }
        }
    }
}
