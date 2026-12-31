package app.dictation

import android.content.Context

/** Which [Style] a dictation gets. The last one picked is remembered for each app, on this phone only. */
object Styles {
    private const val PREFS = "styles"
    private const val SHADE = "com.android.systemui"

    /** [picked] is for this recording only. [remembered] is the last one picked in the app that is open. */
    fun choose(picked: Style?, remembered: Style?): Style = picked ?: remembered ?: Style.NORMAL

    /** The style a dictation would get now. */
    fun current(ctx: Context) = choose(DictationState.picked, remembered(ctx, InsertionService.app))

    /**
     * The app that a dictation is for. [field] is the app whose text field has focus, [front] the app in front, and
     * [before] the last answer. Closing the keyboard, or pulling down the notification shade to reach the tile, does
     * not count as leaving an app.
     */
    fun appAfter(front: String?, field: String?, before: String?): String? =
        field ?: before?.takeIf { front == it || front == SHADE }

    fun remembered(ctx: Context, app: String?): Style? {
        val name = prefs(ctx).getString(app ?: return null, null) ?: return null
        return Style.entries.firstOrNull { it.name == name }
    }

    fun remember(ctx: Context, app: String?, style: Style) {
        prefs(ctx).edit().putString(app ?: return, style.name).apply()
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
