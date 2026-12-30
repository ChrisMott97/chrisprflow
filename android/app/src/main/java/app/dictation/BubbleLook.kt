package app.dictation

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The numbers behind the bubble's picture, eased from one state to the next. [Ember] draws them. */
class BubbleLook {
    private enum class State { IDLE, RECORDING, PROCESSING, DONE }

    private var state = State.IDLE
    private var clock = 0f

    /** How much of each state shows, 0 to 1. */
    var rec = 0f; private set
    var proc = 0f; private set
    var done = 0f; private set
    var warn = 0f; private set
    var level = 0f; private set

    // Speeds change gently and add up, so a change of state never makes the animation race.
    var drift = 0f; private set
    var flow = 0f; private set
    private var split = 0f

    var squash = 0f; private set
    private var squashV = 0f
    var scale = 1f; private set
    private var scaleV = 0f
    private var shown = true

    /** The tick is showing, because the text has just arrived. */
    val finishing get() = state == State.DONE

    /** Something still changes from frame to frame. */
    val busy
        get() = state != State.IDLE || max(rec, max(proc, done)) > 0.004f ||
            abs(squash) + abs(squashV) > 0.02f || abs(scale - goal) + abs(scaleV) > 0.01f
    private val goal get() = if (shown) 1f else 0f

    /** [delivered]: the dictation that ended gave a text. */
    fun show(phase: Phase, delivered: Boolean) {
        val next = when (phase) {
            Phase.RECORDING -> State.RECORDING
            Phase.PROCESSING -> State.PROCESSING
            Phase.IDLE -> when {
                state == State.PROCESSING && delivered -> State.DONE
                state == State.DONE -> return
                else -> State.IDLE
            }
        }
        if (next == state) return
        if (next == State.PROCESSING) split = 0f
        if (next == State.DONE) scaleV += 4f
        state = next
        clock = 0f
    }

    /** It hit the side at [speed] dp/s. */
    fun hit(speed: Float) {
        if (speed > 160) squashV += min(15f, speed / 110)
    }

    /** Shrinks to nothing, or grows back. */
    fun appear(on: Boolean) { shown = on }

    /** Gone at once, so that it can grow back. */
    fun vanish() { scale = 0f; scaleV = 0f; shown = false }

    /** [loudness]: 0 to 1. [recorded]: seconds recorded so far. */
    fun step(dt: Float, loudness: Float, recorded: Float) {
        clock += dt
        if (state == State.DONE && clock > DONE_SECONDS) { state = State.IDLE; clock = 0f }
        val loud = if (state == State.RECORDING) loudness else 0f
        level = ease(level, loud, if (loud > level) 26f else 9f, dt)
        val live = min(1f, 8 * max(rec, max(proc, done)))
        drift += dt * live * (0.7f + 0.3f * rec)
        flow += dt * live * (0.28f + (0.55f + 0.9f * level) * rec + 0.12f * proc)
        split += dt
        rec = ease(rec, on(State.RECORDING), 5.5f, dt)
        proc = ease(proc, on(State.PROCESSING), 5.5f, dt)
        done = ease(done, on(State.DONE), if (state == State.DONE) 7.5f else 4f, dt)
        warn = ease(warn, if (state == State.RECORDING && recorded >= WARN_SECONDS) 1f else 0f, 5f, dt)
        // Springs need small steps.
        repeat(4) {
            val h = dt / 4
            squashV += (-420 * squash - 19 * squashV) * h
            squash = (squash + squashV * h).coerceIn(-0.6f, 1f)
            scaleV += (if (shown) 320 * (1 - scale) - 18 * scaleV else -260 * scale - 32 * scaleV) * h
            scale = max(0f, scale + scaleV * h)
        }
    }

    /** Drop [i] of the two it splits into while processing: x, y (upwards) and radius, in bubble radii. */
    fun drop(i: Int): FloatArray {
        val angle = i * PI.toFloat() - split * 2.7f
        val far = 0.74f + 0.2f * cos(split * 3.1f)
        return floatArrayOf(cos(angle) * far, sin(angle) * far, 0.612f * (1 + 0.12f * sin(split * 2 + i * 2)))
    }

    private fun on(s: State) = if (state == s) 1f else 0f
    private fun ease(a: Float, b: Float, rate: Float, dt: Float) = a + (b - a) * (1 - exp(-rate * dt))

    companion object {
        private const val DONE_SECONDS = 1.1f

        /** The last minute before the limit of [RecordingService.MAX_RECORDING_MS]. */
        const val WARN_SECONDS = (RecordingService.MAX_RECORDING_MS / 1000 - 60).toFloat()
    }
}

fun timerText(seconds: Float): String {
    val s = seconds.toInt()
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}
