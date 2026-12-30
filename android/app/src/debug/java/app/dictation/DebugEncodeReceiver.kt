package app.dictation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import java.io.File

/**
 * Runs the real encoder on a known recording, so its transcript can be compared with the WAV's.
 * Push `sample.wav` to the app's external files folder, then
 * `adb shell am broadcast -n app.dictation/.DebugEncodeReceiver`. It writes `sample.ogg` beside it.
 */
class DebugEncodeReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                val dir = ctx.getExternalFilesDir(null)
                val pcm = pcmOf(File(dir, "sample.wav").readBytes())
                val start = SystemClock.elapsedRealtime()
                val ogg = OpusEncoder.encode(ctx.applicationContext, pcm)
                val ms = SystemClock.elapsedRealtime() - start
                File(dir, "sample.ogg").writeBytes(ogg)
                Log.i("Dictation", "encode pcm=${pcm.size} ogg=${ogg.size} ms=$ms")
            } catch (e: Exception) {
                Log.e("Dictation", "encode failed", e)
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
}
