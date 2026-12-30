package app.dictation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock

/**
 * Puts the bubble in a state without recording, to look at it. Extras: `phase` (IDLE, RECORDING, PROCESSING),
 * `level` (loudness, 0 to 0.25), `at` (seconds on the timer) and, with IDLE, `text` for a dictation that worked.
 */
class DebugBubbleReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        DictationState.level = intent.getFloatExtra("level", 0f)
        DictationState.startedAt = SystemClock.elapsedRealtime() - intent.getIntExtra("at", 0) * 1000L
        DictationState.update(Phase.valueOf(intent.getStringExtra("phase") ?: "IDLE"), "Debug", intent.getStringExtra("text"))
    }
}
