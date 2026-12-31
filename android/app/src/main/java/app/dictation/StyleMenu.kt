package app.dictation

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The menu that the bubble turns into while it is held: one row for each [Style], in dp inside the same area as
 * [BubbleMotion]. The finger slides up and down to choose, and lets go. [StyleMenuView] draws it.
 */
class StyleMenu {
    var isOpen = false
        private set
    var selected = Style.NORMAL
        private set

    /** The finger is far towards the middle of the screen. Letting go there changes nothing. */
    var cancelled = false
        private set

    /** 0 is the bubble, 1 the whole menu. */
    var grow = 0f
        private set

    /** The middle of the bubble it came from, and the side that is on. */
    var x = 0f
        private set
    var y = 0f
        private set
    var side = 1
        private set

    /** The middle of the glowing ball that marks the choice. It leans towards the finger. */
    var blobY = 0f
        private set

    private var start = Style.NORMAL
    private var top = 0f
    private var fromX = 0f
    private var fromY = 0f
    private var lean = 0f

    private val blobGoal get() = rowY(selected) + lean

    /** Something still changes from frame to frame. */
    val busy get() = if (isOpen) grow < 1f || abs(blobY - blobGoal) > 0.1f else grow > 0f

    /** Opens at the bubble at [x], [y], with the finger at [fx], [fy] and [current] under it. */
    fun open(x: Float, y: Float, side: Int, height: Float, current: Style, fx: Float, fy: Float) {
        this.x = x
        this.y = y
        this.side = side
        fromX = fx
        fromY = fy
        start = current
        selected = current
        cancelled = false
        lean = 0f
        val rows = Style.entries.size - 1
        val lowest = max(BubbleMotion.PAD, height - BubbleMotion.PAD - rows * STEP)
        top = (y - current.ordinal * STEP).coerceIn(BubbleMotion.PAD, lowest)
        blobY = rowY(current)
        isOpen = true
    }

    /** The middle of the row of [style]. */
    fun rowY(style: Style) = top + style.ordinal * STEP

    /** The finger moved to [fx], [fy]. True if that changed the choice. */
    fun drag(fx: Float, fy: Float): Boolean {
        val before = selected
        val wasCancelled = cancelled
        val last = Style.entries.size - 1f
        val at = (start.ordinal + (fy - fromY) / STEP).coerceIn(0f, last)
        // A little more than halfway, so that it does not flicker between two.
        if (abs(at - selected.ordinal) > 0.6f) selected = Style.entries[at.roundToInt()]
        lean = (at - selected.ordinal).coerceIn(-0.5f, 0.5f) * STEP * LEAN
        cancelled = (fromX - fx) * side > CANCEL
        return selected != before || cancelled != wasCancelled
    }

    /** The finger let go. Returns the choice, or null when it was cancelled. */
    fun close(): Style? {
        isOpen = false
        return selected.takeIf { !cancelled }
    }

    /** Gone at once. */
    fun hide() {
        isOpen = false
        grow = 0f
    }

    fun step(dt: Float) {
        if (isOpen) {
            grow = 1 - (1 - grow) * exp(-22 * dt)
            if (grow > 0.995f) grow = 1f
        } else {
            grow *= exp(-26 * dt)
            if (grow < 0.01f) grow = 0f
        }
        blobY += (blobGoal - blobY) * (1 - exp(-30 * dt))
    }

    companion object {
        /** From one row to the next. */
        const val STEP = 56f
        private const val CANCEL = 140f
        private const val LEAN = 0.45f
    }
}
