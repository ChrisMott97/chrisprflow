package app.dictation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import java.io.File

/**
 * Plays a known recording through [LiveRecording], four times as fast as speech, and logs how long is left to do after
 * stop. Push a 16 kHz mono `sample.wav` to the app's external files folder, then
 * `adb shell am broadcast -n app.dictation/.DebugEncodeReceiver`. It writes the compressed `sample.ogg` beside it.
 */
class DebugEncodeReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                val dir = ctx.getExternalFilesDir(null)
                val pcm = pcmOf(File(dir, "sample.wav").readBytes())
                val copy = File(ctx.cacheDir, "debug.pcm")
                val live = LiveRecording(copy, { SileroVad(ctx) }, { OpusEncoder(ctx.cacheDir) })
                for (at in pcm.indices step CHUNK) {
                    live.add(pcm.copyOfRange(at, minOf(at + CHUNK, pcm.size)))
                    Thread.sleep(CHUNK_MS / 4)
                }
                val start = SystemClock.elapsedRealtime()
                val r = live.finish(pcm)
                val ms = SystemClock.elapsedRealtime() - start
                copy.delete()
                File(dir, "sample.ogg").writeBytes(r.ogg ?: ByteArray(0))
                Log.i("Dictation", "live pcm=${pcm.size} trimmed=${r.trimmed.size} ogg=${r.ogg?.size} left_ms=$ms")
            } catch (e: Exception) {
                Log.e("Dictation", "live failed", e)
            } finally {
                pending.finish()
            }
        }.start()
    }

    /** The bytes of the `data` chunk. Other chunks can come before it. */
    private fun pcmOf(wav: ByteArray): ByteArray {
        fun int(at: Int) = (0..3).sumOf { (wav[at + it].toInt() and 0xFF) shl (8 * it) }
        var at = 12
        while (String(wav, at, 4, Charsets.US_ASCII) != "data") at += 8 + int(at + 4)
        return wav.copyOfRange(at + 8, at + 8 + int(at + 4))
    }

    private companion object {
        const val CHUNK = 3200
        const val CHUNK_MS = 100L
    }
}
