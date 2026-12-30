package app.dictation

import android.content.Context

/** Keeps the bubble away for an hour. In preferences, so that it outlives the process. */
object Snooze {
    const val LENGTH_MS = 60 * 60 * 1000L
    private const val PREFS = "bubble"
    private const val K_UNTIL = "snoozedUntil"

    /** Milliseconds left at [now]. More than [LENGTH_MS] can only mean that the clock was set back, so that is 0. */
    fun left(until: Long, now: Long): Long = (until - now).takeIf { it in 1..LENGTH_MS } ?: 0

    fun until(ctx: Context): Long = prefs(ctx).getLong(K_UNTIL, 0)
    fun left(ctx: Context): Long = left(until(ctx), System.currentTimeMillis())
    fun start(ctx: Context) = prefs(ctx).edit().putLong(K_UNTIL, System.currentTimeMillis() + LENGTH_MS).apply()
    fun clear(ctx: Context) = prefs(ctx).edit().remove(K_UNTIL).apply()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
