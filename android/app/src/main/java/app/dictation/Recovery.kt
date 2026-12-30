package app.dictation

import android.content.Context
import java.io.File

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
        Thread { run(app) }.start()
    }

    /** Sends everything that is waiting, oldest first, and shows each text in a notification. */
    @Synchronized // Two at once would send the same recording twice.
    fun run(ctx: Context) {
        rescue(recordingDir(ctx), pendingDir(ctx), { RecordingService.active }) { SileroVad.trim(ctx, it) }
        val files = pendingDir(ctx).listFiles()?.sortedBy { it.name } ?: return
        // Not the clipboard: that can hold a newer dictation.
        Sending.saved(files, { DictationApi.dictate(ctx, it) }) { Notices.result(ctx, "Recovered: $it", Notices.nextId()) }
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
            if (audio != null) save(pending, f.nameWithoutExtension, Upload.wav(audio))
            again.delete()
        }
    }

    /** Saves [upload] under its last name only once it is all there. */
    fun save(pending: File, name: String, upload: Upload) {
        pending.mkdirs()
        val tmp = File(pending, "$name.tmp")
        tmp.writeBytes(upload.bytes)
        check(tmp.renameTo(File(pending, "$name.${upload.extension}"))) { "cannot save the recording" }
    }
}
