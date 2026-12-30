package app.dictation

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.TypedValue
import android.view.View

/** The circle at the bottom of the screen that a dragged bubble is dropped on. [below]: pixels under the usable area. */
class SnoozeTargetView(ctx: Context, private val below: Int) : View(ctx) {
    private val dp = resources.displayMetrics.density
    private val shade = Paint()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 255, 255, 255) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2 * dp
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)
        textAlign = Paint.Align.CENTER
    }
    private val moon = ctx.getDrawable(R.drawable.ic_moon)!!

    /** The bubble is on it. */
    var hot = false
        set(value) {
            if (field != value) { field = value; invalidate() }
        }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        shade.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(), Color.TRANSPARENT, Color.argb(187, 0, 0, 0), Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(c: Canvas) {
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shade)
        val x = width / 2f
        val y = height - below - BubbleMotion.TARGET_UP * dp
        val r = (if (hot) 42 else 34) * dp
        c.drawCircle(x, y, r, fill)
        c.drawCircle(x, y, r, ring)
        val half = (15 * dp).toInt()
        moon.setBounds(x.toInt() - half, y.toInt() - half, x.toInt() + half, y.toInt() + half)
        moon.draw(c)
        c.drawText("Snooze for 1 hour", x, y + 64 * dp, label)
    }

    companion object {
        const val HEIGHT_DP = 230
    }
}
