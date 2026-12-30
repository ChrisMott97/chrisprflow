package app.dictation

import android.content.Context
import java.io.File
import java.io.IOException

/** Finds recordings that never became text, because the app died or sending failed, and sends them. */
object Recovery {
    private const val LIVE = "pcm" // Written by [LiveRecording].
    private const val AGAIN = "again" // Was being trimmed here when the app died.
    private const val MIN_SECONDS = 0.5

    fun recordingDir(ctx: Context) = File(ctx.filesDir, "recording")
    fun pendingDir(ctx: Context) = File(ctx.filesDir, "pending")

    /** Does [run] on a thread of its own. For when the app starts. */
    fun start(ctx: Context) {
        val app = ctx.applicationContext
        Thread { if (run(app)) RetryJob.schedule(app) }.start()
    }

    fun waiting(ctx: Context) = pendingDir(ctx).listFiles().orEmpty().filter(Upload::isOne).sortedBy { it.name }

    /**
     * Sends everything that is waiting, oldest first, and shows each text in the app and in a notification. Returns
     * true when something is left because there is no signal.
     */
    @Synchronized // Two at once would send the same recording twice.
    fun run(ctx: Context): Boolean {
        rescue(recordingDir(ctx), pendingDir(ctx), { RecordingService.active }) { SileroVad.trim(ctx, it) }
        var sent = false
        val noSignal = try {
            // Not the clipboard: that can hold a newer dictation.
            Sending.saved(waiting(ctx), { DictationApi.dictate(ctx, it) }) { recording, text ->
                Recovered.add(Recovered.dir(ctx), recording.nameWithoutExtension, text)
                Notices.result(ctx, "Recovered: $text", Notices.nextId())
                sent = true
            }
        } catch (e: IOException) {
            false // No space for the text. Its recording is still there.
        }
        val done = waiting(ctx).isEmpty()
        if (done) Notices.clearWaiting(ctx)
        // The app shows what came back, and no longer says that something is waiting.
        DictationState.update(status = "Saved recordings sent".takeIf { done && sent && DictationState.phase == Phase.IDLE })
        return noSignal
    }

    /**
     * Turns recordings left in [recording] into WAV files in [pending]. [active] is the one in use now. [trim] returns
     * null when there is no speech. It is native code that could crash the app, so a file it did not finish with
     * last time is saved untrimmed.
     */
    fun rescue(recording: File, pending: File, active: () -> File?, trim: (ByteArray) -> ByteArray?) {
        val files = recording.listFiles()?.filter { it.extension == LIVE || it.extension == AGAIN } ?: return
        // Read after the list was made: a recording is made active before its file is created.
        val inUse = active()
        for (f in files.filter { it != inUse }.sortedBy { it.name }) {
            val again = File(recording, "${f.nameWithoutExtension}.$AGAIN")
            if (f.extension == LIVE && !f.renameTo(again)) continue
            val pcm = again.readBytes().let { it.copyOf(it.size and 1.inv()) }
            val audio = when {
                Wav.durationSeconds(pcm) < MIN_SECONDS -> null
                f.extension == AGAIN -> pcm
                else -> try {
                    trim(pcm)
                } catch (e: Throwable) {
                    pcm
                }
            }
            try {
                if (audio != null) save(pending, f.nameWithoutExtension, Upload.wav(audio))
                again.delete()
            } catch (e: IOException) {
                // Most likely the storage is full. It stays for next time.
            }
        }
    }

    /**
     * Swaps [copy], made while recording, for [upload], the one that is ready to send. If that fails the copy stays, and
     * is sent instead. Returns false when that is not all of it, so less than [size] bytes: the storage was full.
     */
    fun keep(pending: File, copy: File, upload: Upload, size: Int): Boolean = try {
        save(pending, copy.nameWithoutExtension, upload)
        copy.delete()
        true
    } catch (e: IOException) {
        copy.length() >= size
    }

    /** Saves [upload] under its last name only once it is all there. */
    fun save(pending: File, name: String, upload: Upload) {
        pending.mkdirs()
        val tmp = File(pending, "$name.tmp")
        try {
            tmp.writeBytes(upload.bytes)
            if (!tmp.renameTo(File(pending, "$name.${upload.extension}"))) throw IOException("cannot save the recording")
        } catch (e: IOException) {
            tmp.delete()
            throw e
        }
    }
}
