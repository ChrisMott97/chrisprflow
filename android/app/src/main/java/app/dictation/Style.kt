package app.dictation

/**
 * How a dictation is written, in the order of the menu, shortest first. [api] is its name for the server, null for a
 * normal cleanup. [tag] is its sign on the bubble and in the menu.
 */
enum class Style(val api: String?, val tag: String, val title: String, val example: String) {
    VERY_SHORT("very_short", "aa", "Very short", "btw idk bc"),
    SHORT("short", "Aa", "Short", "Btw I don't know"),
    NORMAL(null, "Aa.", "Normal", "By the way, I don't know.");

    companion object {
        /** The style with the name [api], or [NORMAL]. */
        fun of(api: String?) = entries.firstOrNull { it.api == api } ?: NORMAL
    }
}
