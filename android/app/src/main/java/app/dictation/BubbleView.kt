package app.dictation

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RuntimeShader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.hypot
import kotlin.math.min

/** Draws the bubble in the middle of its window, from the numbers in [look] and [motion]. [Bubble] says when. */
class BubbleView(ctx: Context, private val look: BubbleLook, private val motion: BubbleMotion) : View(ctx) {
    private val dp = resources.displayMetrics.density
    private val shader = RuntimeShader(EMBER)
    private val paint = Paint().also { it.shader = shader }
    private val mic = ctx.getDrawable(R.drawable.ic_mic)!!.mutate()
    private val tick = ctx.getDrawable(R.drawable.ic_tick)!!.mutate()
    private val tagBack = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tagText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 13 * dp
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    /** Smaller while a finger presses it, and nothing while it is the menu. */
    var shrink = 1f

    /** The style of the next dictation. A small tag shows it, on the side [tagSide]. A normal one has no tag. */
    var style = Style.NORMAL
    var tagSide = -1f

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        // It rests at the edge, where a drag would otherwise be the Back gesture.
        systemGestureExclusionRects = listOf(Rect(0, 0, r - l, b - t))
    }

    override fun onDraw(c: Canvas) {
        val speed = hypot(motion.vx, motion.vy)
        val stretch = if (speed > 1) min(0.34f, speed / 3600) / speed else 0f
        shader.setFloatUniform("uSize", width.toFloat(), height.toFloat())
        shader.setFloatUniform("uVel", motion.vx * stretch, -motion.vy * stretch)
        shader.setFloatUniform("uDp", dp)
        shader.setFloatUniform("uDrift", look.drift)
        shader.setFloatUniform("uFlow", look.flow)
        shader.setFloatUniform("uLevel", look.level)
        shader.setFloatUniform("uRec", look.rec)
        shader.setFloatUniform("uProc", look.proc)
        shader.setFloatUniform("uDone", look.done)
        shader.setFloatUniform("uSquash", look.squash)
        shader.setFloatUniform("uScale", look.scale * shrink)
        shader.setFloatUniform("uWarn", look.warn)
        shader.setFloatUniform("uDrop", look.drop(0) + look.drop(1))
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        icon(c, mic, 1 - look.rec - look.proc - look.done)
        icon(c, tick, look.done)
        if (style != Style.NORMAL) tag(c, (1 - look.proc - look.done).coerceIn(0f, 1f) * min(1f, look.scale) * shrink)
    }

    private fun tag(c: Canvas, opacity: Float) {
        val alpha = (opacity * 255).toInt()
        if (alpha == 0) return
        val x = width / 2 + tagSide * 20 * dp
        val y = height / 2 + 21 * dp
        tagBack.color = Color.argb(alpha, 255, 255, 255)
        c.drawRoundRect(x - 15 * dp, y - 11 * dp, x + 15 * dp, y + 11 * dp, 11 * dp, 11 * dp, tagBack)
        tagText.color = Color.argb(alpha, 122, 29, 12)
        c.drawText(style.tag, x, y - (tagText.ascent() + tagText.descent()) / 2, tagText)
    }

    private fun icon(c: Canvas, d: Drawable, opacity: Float) {
        val alpha = (opacity * 255).toInt().coerceIn(0, 255)
        if (alpha == 0) return
        val half = (ICON_DP / 2 * dp * look.scale * shrink).toInt()
        d.setBounds(width / 2 - half, height / 2 - half, width / 2 + half, height / 2 + half)
        d.alpha = alpha
        d.draw(c)
    }

    private companion object {
        const val ICON_DP = 26f
    }
}
