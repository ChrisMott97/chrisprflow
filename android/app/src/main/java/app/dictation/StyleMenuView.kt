package app.dictation

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import kotlin.math.max
import kotlin.math.min

/** Draws [menu] over the whole screen. [left] and [top]: where the area of the bubble starts, in pixels. */
class StyleMenuView(ctx: Context, private val menu: StyleMenu, private val left: Int, private val top: Int) : View(ctx) {
    private val dp = resources.displayMetrics.density
    private val shade = Paint()
    private val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { setShadowLayer(16 * dp, 0f, 5 * dp, Color.argb(110, 0, 0, 0)) }
    private val chip = Paint(Paint.ANTI_ALIAS_FLAG).apply { setShadowLayer(9 * dp, 0f, 3 * dp, Color.argb(80, 0, 0, 0)) }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = radial(GLOW, Color.argb(150, 255, 92, 31), Color.TRANSPARENT) }
    private val blob = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            -0.3f * BLOB * dp, -0.44f * BLOB * dp, 1.55f * BLOB * dp,
            intArrayOf(Color.rgb(255, 194, 122), Color.rgb(238, 74, 28), Color.rgb(140, 26, 16)),
            floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP,
        )
    }
    private val tag = text(17f, Typeface.BOLD).apply { textAlign = Paint.Align.CENTER }
    private val title = text(16f, Typeface.BOLD)
    private val example = text(14f, Typeface.NORMAL)

    override fun onDraw(c: Canvas) {
        val g = menu.grow
        if (g == 0f) return
        shade.color = Color.argb((DIM * g).toInt(), 11, 18, 16)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shade)
        c.save()
        c.translate(left.toFloat(), top.toFloat())
        val solid = min(1f, g * 4)
        drawPill(c, g, solid)
        if (!menu.cancelled) drawBlob(c, solid)
        for (style in Style.entries) {
            tag.color = fade(Color.WHITE, g)
            c.drawText(style.tag, menu.x * dp, middle(tag, menu.rowY(style) * dp), tag)
            drawChip(c, style, g)
        }
        c.restore()
    }

    /** It grows out of the bubble. */
    private fun drawPill(c: Canvas, g: Float, solid: Float) {
        val first = menu.rowY(Style.entries.first()) - HALF
        val last = menu.rowY(Style.entries.last()) + HALF
        val above = menu.y - HALF
        val below = menu.y + HALF
        pill.color = fade(DARK, solid)
        c.drawRoundRect(
            (menu.x - HALF) * dp, (above + (first - above) * g) * dp, (menu.x + HALF) * dp, (below + (last - below) * g) * dp,
            HALF * dp, HALF * dp, pill,
        )
    }

    private fun drawBlob(c: Canvas, solid: Float) {
        c.save()
        c.translate(menu.x * dp, menu.blobY * dp)
        glow.alpha = (255 * solid).toInt()
        blob.alpha = (255 * solid).toInt()
        c.drawCircle(0f, 0f, GLOW * dp, glow)
        c.drawCircle(0f, 0f, BLOB * dp, blob)
        c.restore()
    }

    /** The name of [style] and an example, beside the pill, where the finger does not cover them. */
    private fun drawChip(c: Canvas, style: Style, g: Float) {
        val on = style == menu.selected && !menu.cancelled
        val see = g * if (menu.cancelled) 0.45f else 1f
        val wide = max(title.measureText(style.title), example.measureText(style.example)) + 28 * dp
        val near = (menu.x - menu.side * (GAP - 18 * (1 - g))) * dp
        val from = if (menu.side > 0) near - wide else near
        val y = menu.rowY(style) * dp
        val lineOne = title.fontSpacing
        val tall = lineOne + example.fontSpacing
        val half = tall / 2 + 3 * dp
        chip.color = fade(if (on) Color.WHITE else DARK, see)
        c.drawRoundRect(from, y - half, from + wide, y + half, 16 * dp, 16 * dp, chip)
        title.color = fade(if (on) DARK else Color.WHITE, see)
        example.color = fade(if (on) Color.rgb(106, 74, 67) else Color.rgb(217, 200, 196), see)
        c.drawText(style.title, from + 14 * dp, middle(title, y - tall / 2 + lineOne / 2), title)
        c.drawText(style.example, from + 14 * dp, middle(example, y + tall / 2 - example.fontSpacing / 2), example)
    }

    /** Where to write so that the middle of a line is at [y]. */
    private fun middle(p: Paint, y: Float) = y - (p.ascent() + p.descent()) / 2

    private fun fade(color: Int, by: Float) = Color.argb(
        (Color.alpha(color) * by.coerceIn(0f, 1f)).toInt(), Color.red(color), Color.green(color), Color.blue(color),
    )

    private fun radial(radius: Float, from: Int, to: Int) =
        RadialGradient(0f, 0f, radius * dp, intArrayOf(from, from, to), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)

    /** Follows the text size of the phone, as far as the rows have room for it. */
    private fun text(size: Float, weight: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = min(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, resources.displayMetrics), size * 1.1f * dp)
        typeface = Typeface.create("sans-serif", weight)
    }

    private companion object {
        val DARK = Color.rgb(36, 26, 27)
        const val DIM = 87

        /** In dp: half the width of the pill, the sizes of the ball and its glow, and from the pill's middle to the names. */
        const val HALF = 30f
        const val BLOB = 26f
        const val GLOW = 40f
        const val GAP = 44f
    }
}
