package app.dictation

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleMotionTest {
    private val w = 400f
    private val h = 780f
    private val edges = listOf(BubbleMotion.PAD, w - BubbleMotion.PAD)

    private fun at(x: Float, y: Float) = BubbleMotion(w, h).also { it.x = x; it.y = y; it.side = if (x < w / 2) -1 else 1 }

    /** Lets go of a bubble at [x], [y] with [speed], [angle] degrees away from straight down, to the right. */
    private fun thrown(x: Float, y: Float, speed: Int, angle: Int): Pair<BubbleMotion, Boolean> {
        val m = at(x, y)
        m.grab(x, y)
        m.drag(x, y)
        val rad = Math.toRadians(angle.toDouble())
        return m to m.release((sin(rad) * speed).toFloat(), (cos(rad) * speed).toFloat())
    }

    private fun settle(m: BubbleMotion): Float {
        var t = 0f
        while (!m.resting && t < 5f) { m.step(1 / 120f); t += 1 / 120f }
        return t
    }

    @Test fun aFlickDownSnoozesAndAHarderOneDoesToo() {
        for (x in edges) for (y in listOf(200f, 330f, 500f, 700f)) for (angle in listOf(-25, 0, 25))
            for (speed in listOf(2200, 3000, 5000))
                assertTrue("from $x,$y at $speed, $angle°", thrown(x, y, speed, angle).second)
    }

    @Test fun aGentleFlickDownMovesItDownItsSide() {
        val (m, snoozed) = thrown(366f, 200f, 700, 0)
        assertFalse(snoozed)
        settle(m)
        assertEquals(366f, m.x)
        assertTrue("at ${m.y}", m.y > 260f)
    }

    @Test fun aSidewaysThrowGoesThatWayAndNeverSnoozes() {
        for (x in edges) for (y in listOf(100f, 400f, 740f)) for (angle in listOf(-110, -90, -75, 75, 90, 110))
            for (speed in listOf(800, 2000, 5000)) {
                val (m, snoozed) = thrown(x, y, speed, angle)
                assertFalse("from $x,$y at $speed, $angle°", snoozed)
                assertEquals(if (angle < 0) -1 else 1, m.side)
            }
    }

    @Test fun rushingSidewaysAcrossTheTargetIsAThrow() {
        val m = at(200f, 500f)
        m.grab(200f, 500f)
        assertTrue(m.drag(m.targetX, m.targetY))
        assertFalse(m.release(-2500f, 100f))
        assertEquals(-1, m.side)
    }

    @Test fun lettingGoOnTheTargetSnoozesUnlessTheTouchWasCancelled() {
        for (cancelled in listOf(false, true)) {
            val m = at(366f, 300f)
            m.grab(366f, 300f)
            m.drag(m.targetX + 10, m.targetY - 10)
            assertTrue(m.overTarget)
            assertEquals(!cancelled, if (cancelled) { m.cancel(); m.snoozing } else m.release(0f, 0f))
        }
    }

    @Test fun afterSnoozingItComesBackWhereItWas() {
        val m = at(34f, 300f)
        m.grab(34f, 300f)
        m.drag(m.targetX, m.targetY)
        m.release(0f, 0f)
        repeat(60) { m.step(1 / 120f) }
        assertEquals(m.targetX, m.x, 3f)
        assertEquals(m.targetY, m.y, 3f)
        m.goHome()
        assertTrue(m.resting)
        assertEquals(34f, m.x)
        assertEquals(300f, m.y)
    }

    @Test fun itFallsToTheSideAndBouncesLessEachTime() {
        val m = at(200f, 300f)
        m.grab(200f, 300f)
        m.drag(190f, 300f)
        m.release(-900f, 0f)
        val hits = mutableListOf<Float>()
        var t = 0f
        while (!m.resting && t < 5f) { m.step(1 / 120f).let { if (it > 0) hits += it }; t += 1 / 120f }
        assertTrue("$hits", hits.size in 2..5)
        assertEquals(hits.sortedDescending(), hits)
        assertEquals(BubbleMotion.PAD, m.x)
        assertTrue("took $t s", t < 1.2f)
    }

    @Test fun itStaysExactlyOnTheFinger() {
        val m = at(366f, 300f)
        m.grab(370f, 290f)
        for (i in 1..40) { m.drag(370f - 5 * i, 290f + 2 * i); m.step(1 / 120f) }
        // The bubble keeps the place under the finger where it was touched.
        assertEquals(166f, m.x, 0.5f)
        assertEquals(380f, m.y, 0.5f)
    }

    @Test fun aFlickFasterThanTheScreenIsJudgedFromTheFinger() {
        val m = at(34f, 300f)
        m.grab(34f, 300f)
        m.drag(34f, 400f)
        m.drag(34f, 500f) // No frame was drawn since the touch.
        assertTrue(m.release(0f, 1000f))
        assertEquals(500f, m.y, 12f)
    }

    @Test fun itNeverJumpsWhenTheDragBeginsOrTheTargetCatchesIt() {
        val m = at(366f, 600f)
        m.grab(366f, 600f)
        var last = m.x to m.y
        var worst = 0f
        val path = (0..60).map { (354f - it * 2.8f) to (600f + it * 1.6f) }
        for ((fx, fy) in path) {
            m.drag(fx, fy)
            m.step(1 / 120f)
            worst = maxOf(worst, abs(m.x - last.first), abs(m.y - last.second))
            last = m.x to m.y
        }
        assertTrue(m.overTarget)
        assertTrue("moved $worst dp in one frame", worst < 20f)
    }

    @Test fun touchingItInFlightStopsIt() {
        val (m, _) = thrown(366f, 300f, 2000, -90)
        repeat(6) { m.step(1 / 120f) }
        val x = m.x
        assertTrue(m.grab(x, m.y)) // True: it was moving, so letting go is not a tap.
        repeat(20) { m.step(1 / 120f) }
        assertEquals(x, m.x)
    }

    @Test fun turningThePhoneKeepsItOnItsSideAndOnTheScreen() {
        val m = at(366f, 700f)
        m.resize(780f, 380f)
        assertTrue(m.resting)
        assertEquals(780f - BubbleMotion.PAD, m.x)
        assertEquals(380f - BubbleMotion.PAD, m.y)
    }

    @Test fun aThrowUsesTheLastMomentsOfTheFinger() {
        val f = Flick()
        for (i in 0..20) f.add(i * 8L, 100f, 100f)           // Slow start
        for (i in 1..10) f.add(160 + i * 8L, 100f, 100f + 16 * i) // Then 2,000 dp/s down
        val (vx, vy) = f.speed(242)
        assertEquals(0f, vx, 1f)
        assertEquals(2000f, vy, 60f)
    }

    @Test fun aFingerThatStoppedThrowsNothing() {
        val f = Flick()
        for (i in 0..10) f.add(i * 8L, 100f + 20 * i, 100f)
        assertEquals(0f to 0f, f.speed(80 + 60))
    }
}
