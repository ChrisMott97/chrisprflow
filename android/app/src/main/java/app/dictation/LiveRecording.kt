package app.dictation

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Says whether a frame of [SilenceTrimmer.FRAME] samples holds speech. */
interface SpeechDetector : Closeable {
    fun isSpeech(frame: ByteArray): Boolean
}

/** Compresses audio piece by piece. */
interface PcmEncoder : Closeable {
    fun write(pcm: ByteArray)

    /** Everything written so far, compressed. Throws when any of it is missing. */
    fun finish(): ByteArray
}

/**
 * Gets a recording ready to send while it is still running: keeps a copy in the file [copy], trims silence and
 * compresses. All of it happens on one thread of its own, so the microphone never waits.
 * A step that fails is left out, and never costs the recording.
 */
class LiveRecording(
    private val copy: File,
    private val openDetector: () -> SpeechDetector,
    private val openEncoder: () -> PcmEncoder,
) {
    /** [ogg] is null when compressing failed. Without a working detector [trimmed] is the whole recording. */
    class Result(val trimmed: ByteArray, val ogg: ByteArray?, val hasSpeech: Boolean)

    private val worker = Executors.newSingleThreadExecutor()

    // Only the worker thread uses what follows.
    private var file: FileOutputStream? = null
    private var unsynced = 0
    private var detector: SpeechDetector? = null
    private var encoder: PcmEncoder? = null
    private var encoderFailed = false
    private val frame = ByteArray(SilenceTrimmer.FRAME * 2)
    private var filled = 0
    private var hasSpeech = false
    private val trimmed = ByteArrayOutputStream()
    private val trimmer = SilenceTrimmer { audio ->
        trimmed.write(audio)
        compress(audio)
    }

    init {
        worker.execute {
            file = orNull {
                copy.parentFile?.mkdirs()
                FileOutputStream(copy)
            }
            detector = orNull(openDetector)
        }
    }

    /** Takes the next piece of the recording. The caller must not change [chunk] afterwards. */
    fun add(chunk: ByteArray) = worker.execute {
        save(chunk)
        detect(chunk)
    }

    /** Waits for the last pieces. [pcm] is the whole recording, for when it could not be trimmed. */
    fun finish(pcm: ByteArray): Result {
        val result = worker.submit(
            Callable {
                if (detector == null) {
                    Result(pcm, null, hasSpeech = true)
                } else {
                    trimmer.end(frame.copyOf(filled))
                    val ogg = if (encoderFailed) null else orNull { encoder?.finish() }
                    Result(trimmed.toByteArray(), ogg, hasSpeech)
                }.also { closeAll() }
            },
        ).get()
        worker.shutdown()
        return result
    }

    /** Stops without a result. The copy stays on disk, for [Recovery], unless [deleteCopy]. */
    fun abandon(deleteCopy: Boolean) {
        worker.execute {
            closeAll()
            if (deleteCopy) copy.delete()
        }
        worker.shutdown()
    }

    private fun save(chunk: ByteArray) {
        val out = file ?: return
        val saved = orNull {
            out.write(chunk)
            unsynced += chunk.size
            // What is written survives the app being killed. Syncing makes it survive the phone switching off.
            if (unsynced >= SYNC_BYTES) {
                out.fd.sync()
                unsynced = 0
            }
        }
        if (saved == null) file = null // Storage is full. The recording is still in memory.
    }

    private fun detect(chunk: ByteArray) {
        var at = 0
        while (at < chunk.size) {
            val n = minOf(frame.size - filled, chunk.size - at)
            System.arraycopy(chunk, at, frame, filled, n)
            filled += n
            at += n
            if (filled < frame.size) return
            filled = 0
            val vad = detector ?: return
            val speech = orNull { vad.isSpeech(frame) }
            if (speech == null) {
                orNull { vad.close() }
                detector = null
                return
            }
            hasSpeech = hasSpeech || speech
            trimmer.add(frame.copyOf(), speech)
        }
    }

    private fun compress(audio: ByteArray) {
        if (encoderFailed) return
        val done = orNull { (encoder ?: openEncoder().also { encoder = it }).write(audio) }
        encoderFailed = done == null
    }

    private fun closeAll() {
        for (c in listOf(file, detector, encoder)) orNull { c?.close() }
    }

    /** The detector and the encoder are native code, so a failure can also be an Error. */
    private fun <T> orNull(step: () -> T): T? = try {
        step()
    } catch (e: Throwable) {
        null
    }

    private companion object {
        const val SYNC_BYTES = 2 * Wav.SAMPLE_RATE * 2 // 2 s
    }
}
