package app.dictation

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.view.Choreographer
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The bubble on the screen: its windows, its gestures and its frames. [BubbleMotion] moves it and [BubbleLook]
 * animates it. Nothing is drawn while it rests, so it costs no battery then.
 */
class Bubble(
    service: Context,
    private val onTap: () -> Unit,
    private val onSnooze: () -> Unit,
) {
    // A window context knows the real size of the screen. A service does not.
    private val ctx = service.createDisplayContext(
        service.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY),
    ).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val prefs = service.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val dp = ctx.resources.displayMetrics.density

    /** The screen without its bars and cutout, in pixels. */
    private val area = Rect()
    private var below = 0
    private val look = BubbleLook()
    private val motion: BubbleMotion

    private val view: BubbleView
    private val params = window("bubble", px(SMALL), px(SMALL), touchable = true)
    private val timer = TextView(ctx)
    private val timerParams = window("timer", px(58), px(28), touchable = false)
    private var target: SnoozeTargetView

    private val flick = Flick()
    private var dragging = false
    private var caught = false
    private var downX = 0f
    private var downY = 0f

    private var wanted = false
    private var sinking = -1f
    private var saved = true
    private var timerSide = -1f
    private var scheduled = false
    private var last = 0L
    private val frames = Choreographer.FrameCallback(::onFrame)

    // Of the window context: a service hears about a turned screen before the new size is known.
    private val screen = object : ComponentCallbacks {
        override fun onConfigurationChanged(config: Configuration) = onScreenChanged()
        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = Unit
    }

    init {
        measure()
        motion = BubbleMotion(area.width() / dp, area.height() / dp)
        restore()
        view = BubbleView(ctx, look, motion).apply {
            contentDescription = "Start dictating"
            visibility = View.GONE
            setOnClickListener { onTap() }
            setOnTouchListener { _, e -> onTouch(e) }
        }
        timer.apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 14f
            fontFeatureSettings = "tnum"
            background = GradientDrawable().apply { cornerRadius = px(14).toFloat(); setColor(TIMER) }
            visibility = View.GONE
        }
        // Android drops touches on what is under another app's window that is less than 20 % see-through.
        timerParams.alpha = 0.8f
        target = addTarget()
        place()
        wm.addView(timer, timerParams)
        wm.addView(view, params)
        ctx.registerComponentCallbacks(screen)
    }

    fun remove() {
        ctx.unregisterComponentCallbacks(screen)
        Choreographer.getInstance().removeFrameCallback(frames)
        for (v in listOf(view, timer, target)) runCatching { wm.removeViewImmediate(v) }
    }

    /** [on]: it should be on the screen. It stays a moment longer to show that the text has arrived. */
    fun show(on: Boolean) {
        wanted = on
        refresh()
    }

    fun phase(p: Phase, delivered: Boolean) {
        look.show(p, delivered && view.visibility == View.VISIBLE)
        view.contentDescription = if (p == Phase.RECORDING) "Stop dictating" else "Start dictating"
        wake()
    }

    /** The screen was turned, or its size changed. */
    private fun onScreenChanged() {
        measure()
        runCatching { wm.removeViewImmediate(target) }
        target = addTarget()
        // The target went under the bubble. Back on top with the bubble.
        runCatching { wm.removeViewImmediate(view) }
        motion.resize(area.width() / dp, area.height() / dp)
        place()
        wm.addView(view, params)
        wake()
    }

    private fun refresh() {
        val visible = view.visibility == View.VISIBLE
        val now = wanted || sinking >= 0 || (visible && look.finishing)
        if (now == visible) return
        if (now) {
            look.appear(true)
            view.visibility = View.VISIBLE
            wake()
        } else {
            if (motion.held) motion.cancel()
            if (!motion.resting) { motion.rest(motion.y); save() }
            view.visibility = View.GONE
            timer.visibility = View.GONE
            hideTarget()
        }
    }

    private fun wake() {
        if (scheduled || view.visibility != View.VISIBLE) return
        scheduled = true
        last = 0
        Choreographer.getInstance().postFrameCallback(frames)
    }

    /** On the finger but not dragged counts as still, so that a tap does not change the window. */
    private val moving get() = !motion.resting && !(motion.held && !dragging)

    private fun onFrame(now: Long) {
        scheduled = false
        if (view.visibility != View.VISIBLE) return
        val passed = if (last == 0L) 1 / 120f else (now - last) / 1e9f
        // Movement gets every frame of the screen. For the animation alone, 60 a second are plenty.
        if (moving || passed > 0.012f || last == 0L) {
            last = now
            frame(min(0.05f, passed))
        }
        if (view.visibility == View.VISIBLE && (look.busy || moving)) {
            scheduled = true
            Choreographer.getInstance().postFrameCallback(frames)
        }
    }

    private fun frame(dt: Float) {
        val recorded = (SystemClock.elapsedRealtime() - DictationState.startedAt) / 1000f
        look.hit(motion.step(dt))
        look.step(dt, (DictationState.level * 4).coerceIn(0f, 1f), recorded)
        if (sinking >= 0) sink(dt)
        if (motion.resting && !saved) save()
        place()
        placeTimer(dt, recorded)
        view.invalidate()
        refresh()
    }

    private fun sink(dt: Float) {
        sinking += dt
        if (sinking > 0.15f) look.appear(false)
        if (sinking < 0.45f) return
        sinking = -1f
        look.vanish()
        motion.goHome()
        hideTarget()
    }

    /** The window takes touches from the app under it, so it is only as large as it needs to be. */
    private fun place() {
        val size = px(if (look.busy || moving) LARGE else SMALL)
        // The drops need more room than the ball, so it moves in from the edge a little.
        val room = motion.side * (11 * look.proc + 4 * look.rec)
        val left = area.left + ((motion.x - room) * dp).roundToInt() - size / 2
        val top = area.top + (motion.y * dp).roundToInt() - size / 2
        if (params.width == size && params.x == left && params.y == top) return
        params.width = size
        params.height = size
        params.x = left
        params.y = top
        if (view.isAttachedToWindow) wm.updateViewLayout(view, params)
    }

    private fun placeTimer(dt: Float, recorded: Float) {
        val inward = if (if (dragging) motion.x < motion.width / 2 else motion.side < 0) 1f else -1f
        timerSide += (inward - timerSide) * (1 - exp(-10 * dt))
        if (look.rec < 0.02f) {
            timer.visibility = View.GONE
            return
        }
        if (DictationState.phase == Phase.RECORDING) {
            val text = timerText(recorded)
            if (timer.text != text) timer.text = text
            (timer.background as GradientDrawable).setColor(if (recorded >= BubbleLook.WARN_SECONDS) TIMER_WARN else TIMER)
        }
        timer.alpha = look.rec * look.scale.coerceIn(0f, 1f)
        val left = area.left + ((motion.x + timerSide * 72) * dp).roundToInt() - timerParams.width / 2
        val top = area.top + (motion.y * dp).roundToInt() - timerParams.height / 2
        if (timer.visibility != View.VISIBLE) timer.visibility = View.VISIBLE
        if (timerParams.x == left && timerParams.y == top) return
        timerParams.x = left
        timerParams.y = top
        wm.updateViewLayout(timer, timerParams)
    }

    private fun onTouch(e: MotionEvent): Boolean {
        val fx = (e.rawX - area.left) / dp
        val fy = (e.rawY - area.top) / dp
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (sinking >= 0 || hypot(fx - motion.x, fy - motion.y) > REACH) return false
                view.requestUnbufferedDispatch(e)
                flick.clear()
                flick.add(e.eventTime, fx, fy)
                dragging = false
                caught = motion.grab(fx, fy)
                downX = fx
                downY = fy
            }
            MotionEvent.ACTION_MOVE -> {
                if (!motion.held) return true
                flick.add(e.eventTime, fx, fy)
                if (!dragging && hypot(fx - downX, fy - downY) > SLOP) {
                    dragging = true
                    showTarget()
                }
                if (dragging && motion.drag(fx, fy)) buzz(HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE)
                target.hot = motion.overTarget
            }
            MotionEvent.ACTION_UP -> {
                if (!motion.held) return true
                if (dragging) letGo(e.eventTime) else motion.cancel()
                if (!dragging && !caught) view.performClick()
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> {
                motion.cancel()
                saved = false
                dragging = false
                hideTarget()
            }
        }
        wake()
        return true
    }

    private fun letGo(ms: Long) {
        val (vx, vy) = flick.speed(ms)
        if (motion.release(vx, vy)) {
            // The target stays until the bubble has dropped into it.
            target.hot = true
            sinking = 0f
            buzz(HapticFeedbackConstants.CONFIRM)
            onSnooze()
        } else {
            saved = false
            hideTarget()
        }
    }

    private fun buzz(kind: Int) {
        view.performHapticFeedback(kind)
    }

    private fun addTarget(): SnoozeTargetView {
        val v = SnoozeTargetView(ctx, below)
        v.visibility = View.GONE
        v.alpha = 0f
        val height = px(SnoozeTargetView.HEIGHT_DP) + below
        val p = window("snooze target", area.width(), height, touchable = false)
        p.x = area.left
        p.y = area.bottom + below - height
        wm.addView(v, p)
        return v
    }

    private fun showTarget() {
        target.hot = false
        target.visibility = View.VISIBLE
        target.animate().alpha(1f).setDuration(200).withEndAction(null)
    }

    private fun hideTarget() {
        val v = target
        v.animate().alpha(0f).setDuration(200).withEndAction { v.visibility = View.GONE }
    }

    private fun measure() {
        val m = wm.maximumWindowMetrics
        val bars = m.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        area.set(m.bounds)
        area.inset(bars)
        below = bars.bottom
    }

    private fun restore() {
        motion.side = prefs.getInt(K_SIDE, 1)
        motion.rest(prefs.getFloat(K_HEIGHT, 0.42f) * motion.height)
    }

    private fun save() {
        saved = true
        prefs.edit().putInt(K_SIDE, motion.side).putFloat(K_HEIGHT, motion.y / motion.height).apply()
    }

    private fun window(name: String, w: Int, h: Int, touchable: Boolean) = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
            (if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        // Positions count from the corner of the screen, not from under the status bar.
        fitInsetsTypes = 0
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        windowAnimations = 0
        // Otherwise Android slides the window to each new place, and the bubble jumps when its window changes size.
        setCanPlayMoveAnimation(false)
        title = "Dictation $name"
    }

    private fun px(dps: Int) = (dps * dp).roundToInt()

    private companion object {
        const val PREFS = "bubble"
        const val K_SIDE = "side"
        const val K_HEIGHT = "height"

        /** Window sizes in dp: at rest, and with room for the glow, the two drops and the stretch. */
        const val SMALL = 72
        const val LARGE = 120
        const val REACH = 34f
        const val SLOP = 8f
        val TIMER = Color.rgb(21, 23, 28)
        val TIMER_WARN = Color.rgb(200, 30, 40)
    }
}
