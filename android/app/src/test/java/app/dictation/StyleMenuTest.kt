package app.dictation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StyleMenuTest {
    private val height = 700f

    /** A menu opened with the finger on the middle of the bubble, on the right side unless [side] says otherwise. */
    private fun menu(current: Style, y: Float = 300f, side: Int = 1) = StyleMenu().apply {
        open(x = if (side > 0) 366f else 34f, y = y, side = side, height = height, current = current, fx = X, fy = y)
    }

    private fun StyleMenu.slide(inward: Float = 0f, down: Float = 0f, y: Float = 300f, side: Int = 1) =
        drag(X - side * inward, y + down)

    private fun StyleMenu.settle() = repeat(120) { step(1 / 60f) }

    @Test
    fun opensWithTheCurrentStyleUnderTheFinger() {
        for (style in Style.entries) {
            val m = menu(style)
            assertTrue(m.isOpen)
            assertEquals(style, m.selected)
            assertEquals(300f, m.rowY(style), 0.01f)
        }
    }

    @Test
    fun lettingGoAtOnceKeepsTheStyle() {
        for (style in Style.entries) assertEquals(style, menu(style).close())
    }

    @Test
    fun slidesOneStylePer56Dp() {
        for ((down, style) in listOf(56f to Style.SHORT, 112f to Style.NORMAL, 400f to Style.NORMAL, -400f to Style.VERY_SHORT)) {
            val m = menu(Style.VERY_SHORT)
            m.slide(down = down)
            assertEquals("$down", style, m.close())
        }
        val up = menu(Style.NORMAL)
        up.slide(down = -112f)
        assertEquals(Style.VERY_SHORT, up.close())
    }

    @Test
    fun saysWhenTheChoiceChanges() {
        val m = menu(Style.VERY_SHORT)
        assertFalse(m.slide(down = 10f))
        assertTrue(m.slide(down = 56f))
        assertFalse(m.slide(down = 60f))
        assertTrue(m.slide(down = 60f, inward = 150f)) // Cancelled.
        assertTrue(m.slide(down = 60f))
    }

    @Test
    fun aSmallWobbleDoesNotFlicker() {
        val m = menu(Style.VERY_SHORT)
        m.slide(down = 32f)
        assertEquals(Style.VERY_SHORT, m.selected)
        m.slide(down = 36f)
        assertEquals(Style.SHORT, m.selected)
        m.slide(down = 26f)
        assertEquals(Style.SHORT, m.selected)
    }

    @Test
    fun farTowardsTheMiddleCancels() {
        for (side in listOf(1, -1)) {
            val m = menu(Style.SHORT, side = side)
            m.slide(inward = 150f, side = side)
            assertTrue(m.cancelled)
            m.slide(inward = 100f, side = side)
            assertFalse(m.cancelled)
            m.slide(inward = 150f, side = side)
            assertNull(m.close())
        }
    }

    @Test
    fun slidingOverTheEdgeDoesNotCancel() {
        val m = menu(Style.SHORT)
        m.slide(inward = -150f)
        assertEquals(Style.SHORT, m.close())
    }

    @Test
    fun fitsNearTheTopAndBottom() {
        for ((y, current) in listOf(34f to Style.NORMAL, 666f to Style.VERY_SHORT)) {
            val m = menu(current, y = y)
            for (style in Style.entries) assertTrue("$style at ${m.rowY(style)}", m.rowY(style) in 34f..666f)
            assertEquals(current, m.selected)
        }
        // The order and the distances stay the same, so the same slide picks the same style.
        val top = menu(Style.NORMAL, y = 34f)
        top.slide(down = -56f, y = 34f)
        assertEquals(Style.SHORT, top.close())
    }

    @Test
    fun growsAndGoesAwayAgain() {
        val m = menu(Style.SHORT)
        assertTrue(m.busy)
        m.settle()
        assertEquals(1f, m.grow, 0.01f)
        assertFalse(m.busy) // Nothing is drawn while the finger is still.
        m.close()
        assertTrue(m.busy)
        m.settle()
        assertEquals(0f, m.grow, 0f)
        assertFalse(m.busy)
    }

    @Test
    fun theBlobFollowsTheChoice() {
        val m = menu(Style.VERY_SHORT)
        assertEquals(300f, m.blobY, 0.01f)
        m.slide(down = 112f)
        m.settle()
        assertEquals(412f, m.blobY, 0.5f)
    }

    private companion object {
        const val X = 200f
    }
}
