package app.dictation

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Where the bubble is and how it moves, in dp inside an area of [width] by [height], with y downwards. While dragged
 * it is exactly on the finger. The sides have gravity: once let go, it falls to one and bounces like a ball on a floor.
 */
class BubbleMotion(width: Float, height: Float) {
    var width = width
        private set
    var height = height
        private set
    var x = width - PAD
    var y = height * 0.42f
    var vx = 0f
        private set
    var vy = 0f
        private set

    /** The side it belongs to: -1 is left, 1 is right. */
    var side = 1
    var held = false
        private set

    /** The finger is on the snooze target, which holds the bubble. */
    var overTarget = false
        private set

    /** It is dropping into the snooze target. */
    var snoozing = false
        private set

    private var dragged = false
    private var offX = 0f
    private var offY = 0f
    private var goalX = 0f
    private var goalY = 0f
    private var lagX = 0f
    private var lagY = 0f
    private var homeSide = 1
    private var homeY = y

    val targetX get() = width / 2
    val targetY get() = height - TARGET_UP
    private val wall get() = if (side < 0) PAD else width - PAD
    val resting get() = !held && !snoozing && x == wall && vx == 0f && vy == 0f

    /** A finger touches it at [fx], [fy], which also catches it in flight. True if it was moving. */
    fun grab(fx: Float, fy: Float): Boolean {
        val moving = hypot(vx, vy) > 100f
        if (!moving) { homeSide = side; homeY = y }
        held = true
        dragged = false
        overTarget = false
        vx = 0f; vy = 0f; lagX = 0f; lagY = 0f
        goalX = x; goalY = y
        offX = x - fx; offY = y - fy
        return moving
    }

    /** The finger moved to [fx], [fy]. True if it has just come onto the snooze target. */
    fun drag(fx: Float, fy: Float): Boolean {
        val over = hypot(fx - targetX, fy - targetY) < CATCH
        val jump = !dragged || over != overTarget
        goalX = if (over) targetX else fx + offX
        goalY = if (over) targetY else fy + offY
        if (jump) {
            lagX = x - goalX; lagY = y - goalY
            // A drag begins a little late, once it cannot be a tap. Only that much is smoothed: a fast finger is far ahead.
            val k = if (dragged) 1f else min(1f, 10f / max(1f, hypot(lagX, lagY)))
            lagX *= k; lagY *= k
        }
        val caught = over && !overTarget
        dragged = true
        overTarget = over
        return caught
    }

    /** The finger let go while moving at [fvx], [fvy]. True if that snoozes the bubble. */
    fun release(fvx: Float, fvy: Float): Boolean {
        held = false
        // The last frame can be older than the last touch.
        x = goalX + lagX; y = goalY + lagY
        vx = fvx; vy = fvy
        val to = aim(overTarget)
        overTarget = false
        if (to != 0) { side = to; return false }
        val k = min(1f, 2400f / max(1f, hypot(vx, vy)))
        vx *= k; vy *= k
        snoozing = true
        return true
    }

    /** The system took the touch away, or it was a tap. */
    fun cancel() {
        held = false
        overTarget = false
        vx = 0f; vy = 0f
        if (dragged) side = if (x < width / 2) -1 else 1
    }

    /** Puts it back where it was before it was dragged to the target. */
    fun goHome() {
        snoozing = false
        side = homeSide
        rest(homeY)
    }

    /** Puts it at height [atY] on its side. */
    fun rest(atY: Float) {
        vx = 0f; vy = 0f
        x = wall
        y = atY.coerceIn(PAD, max(PAD, height - PAD))
    }

    /** The screen was turned. */
    fun resize(w: Float, h: Float) {
        width = w
        height = h
        homeY = homeY.coerceIn(PAD, max(PAD, h - PAD))
        if (!held && !snoozing) rest(y)
    }

    /** Moves it for [dt] seconds. Returns how fast it hit its side, or 0. */
    fun step(dt: Float): Float {
        val n = max(1, ceil(dt * 480).toInt())
        var hit = 0f
        repeat(n) {
            when {
                held -> follow(dt / n)
                snoozing -> sink(dt / n)
                else -> hit = max(hit, fall(dt / n))
            }
        }
        return hit
    }

    /** Where a throw goes: 0 is snooze, -1 the left side, 1 the right. A harder flick down only makes snooze more likely. */
    private fun aim(over: Boolean): Int {
        val ax = abs(vx)
        // Rushing sideways across the target does not count as letting go on it.
        if (over && !(ax > 1200 && ax > abs(vy))) return 0
        val down = vy > 350 && vy > ax * 0.8f && y + vy * 0.3f > height - 120
        if (down) {
            val across = x + vx / vy * (targetY - y)
            if (vy > ax * 1.75f || abs(across - targetX) < 110) return 0
        }
        if (ax > 400 && ax > abs(vy) * 0.5f) return if (vx < 0) -1 else 1
        return if (x < width / 2) -1 else 1
    }

    private fun follow(dt: Float) {
        // Only a jump, such as onto the target, is smoothed.
        val e = exp(-24 * dt)
        val px = x
        val py = y
        lagX *= e; lagY *= e
        x = goalX + lagX; y = goalY + lagY
        val m = 1 - exp(-45 * dt)
        vx += ((x - px) / dt - vx) * m
        vy += ((y - py) / dt - vy) * m
    }

    private fun sink(dt: Float) {
        vx += (420 * (targetX - x) - 38 * vx) * dt
        vy += (420 * (targetY - y) - 38 * vy) * dt
        x += vx * dt; y += vy * dt
    }

    private fun fall(dt: Float): Float {
        val landed = x == wall && vx == 0f
        if (!landed) vx += side * PULL * dt
        vy *= exp(-(if (landed) 9f else 1.6f) * dt)
        if (landed && abs(vy) < 6) vy = 0f
        x += vx * dt; y += vy * dt
        var hit = 0f
        if (!landed && (x - wall) * side >= 0) {
            hit = abs(vx)
            val back = min(MOST_REBOUND, hit * REBOUND)
            x = wall
            vx = if (back > 70) -side * back else 0f
            vy *= 0.8f
        }
        if (y < PAD) { y = PAD; vy = min(MOST_REBOUND, abs(vy) * REBOUND) }
        if (y > height - PAD) { y = height - PAD; vy = -min(MOST_REBOUND, abs(vy) * REBOUND) }
        return hit
    }

    companion object {
        /** Distance from the edge of the area to the middle of a resting bubble. */
        const val PAD = 34f

        /** Distance from the bottom of the area to the middle of the snooze target. */
        const val TARGET_UP = 80f
        private const val CATCH = 84f
        private const val PULL = 4200f
        private const val REBOUND = 0.36f
        private const val MOST_REBOUND = 560f
    }
}

/** Measures how fast the finger was going when it let go. */
class Flick {
    private class Point(val ms: Long, val x: Float, val y: Float)

    private val trail = ArrayDeque<Point>()

    fun clear() = trail.clear()

    fun add(ms: Long, x: Float, y: Float) {
        trail.addLast(Point(ms, x, y))
        while (ms - trail.first().ms > WINDOW_MS) trail.removeFirst()
    }

    /** Speed over the last [WINDOW_MS] in dp/s, let go at [ms]. A finger that stopped first throws nothing. */
    fun speed(ms: Long): Pair<Float, Float> {
        val end = trail.lastOrNull() ?: return 0f to 0f
        val from = trail.first()
        val took = end.ms - from.ms
        if (took < 4 || ms - end.ms > 50) return 0f to 0f
        val vx = (end.x - from.x) / took * 1000
        val vy = (end.y - from.y) / took * 1000
        val k = min(1f, 5000f / max(1f, hypot(vx, vy)))
        return vx * k to vy * k
    }

    private companion object {
        const val WINDOW_MS = 70L
    }
}
