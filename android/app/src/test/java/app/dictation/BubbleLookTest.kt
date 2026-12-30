package app.dictation

import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleLookTest {
    private val dt = 1 / 60f
    private fun BubbleLook.run(seconds: Float, level: Float = 0f, recorded: Float = 0f) =
        repeat((seconds / dt).toInt()) { step(dt, level, recorded) }

    @Test fun theAnimationNeverRacesWhenTheStateChanges() {
        val look = BubbleLook()
        var a = look.drift
        var b = look.flow
        fun check(frames: Int, level: Float) = repeat(frames) {
            look.step(dt, level, 0f)
            assertTrue("drift ${(look.drift - a) / dt}", (look.drift - a) / dt in 0f..1.2f)
            assertTrue("flow ${(look.flow - b) / dt}", (look.flow - b) / dt in 0f..2f)
            a = look.drift; b = look.flow
        }
        look.show(Phase.RECORDING, false); check(6000, 1f) // A long recording made the old one race.
        look.show(Phase.PROCESSING, false); check(200, 0f)
        look.show(Phase.IDLE, true); check(200, 0f)
        look.show(Phase.RECORDING, false); check(200, 1f)
    }

    @Test fun itStopsDrawingOnceIdle() {
        val look = BubbleLook()
        assertFalse(look.busy)
        look.show(Phase.RECORDING, false)
        look.run(1f, 0.6f)
        assertTrue(look.busy)
        look.show(Phase.PROCESSING, false); look.run(2f)
        assertTrue(look.busy)
        look.show(Phase.IDLE, true)
        look.run(4f)
        assertFalse(look.busy)
        assertEquals(1f, look.scale, 0.01f)
    }

    @Test fun theTickShowsOnlyWhenTextArrived() {
        for (delivered in listOf(true, false)) {
            val look = BubbleLook()
            look.show(Phase.PROCESSING, false); look.run(1f)
            look.show(Phase.IDLE, delivered); look.run(0.5f)
            assertEquals(delivered, look.finishing)
            assertEquals(if (delivered) 1f else 0f, look.done, 0.1f)
        }
    }

    @Test fun itSplitsIntoTwoEqualDropsOnOppositeSides() {
        val look = BubbleLook()
        look.show(Phase.PROCESSING, false)
        var nearest = 9f
        var farthest = 0f
        repeat(240) {
            look.step(dt, 0f, 0f)
            val (x0, y0, r0) = look.drop(0)
            val (x1, y1, r1) = look.drop(1)
            assertEquals(0f, x0 + x1, 0.001f)
            assertEquals(0f, y0 + y1, 0.001f)
            assertEquals(r0, r1, 0.16f)
            val apart = hypot(x0 - x1, y0 - y1) - r0 - r1
            nearest = minOf(nearest, apart); farthest = maxOf(farthest, apart)
        }
        assertTrue("they touch: $nearest", nearest < 0f)
        assertTrue("they part: $farthest", farthest > 0.4f)
    }

    @Test fun eachWaitStartsFromTheSamePlace() {
        val look = BubbleLook()
        look.show(Phase.PROCESSING, false); look.step(dt, 0f, 0f)
        val first = look.drop(0).toList()
        look.run(2f)
        look.show(Phase.IDLE, true); look.run(3f)
        look.show(Phase.PROCESSING, false); look.step(dt, 0f, 0f)
        first.zip(look.drop(0).toList()).forEach { (a, b) -> assertEquals(a, b, 0.01f) }
    }

    @Test fun itTurnsRedInTheLastMinute() {
        val look = BubbleLook()
        look.show(Phase.RECORDING, false)
        look.run(2f, recorded = 539f)
        assertEquals(0f, look.warn, 0.01f)
        look.run(2f, recorded = 540f)
        assertEquals(1f, look.warn, 0.01f)
    }

    @Test fun theTimerReadsMinutesAndSeconds() {
        assertEquals("0:00", timerText(0.9f))
        assertEquals("0:07", timerText(7.2f))
        assertEquals("9:59", timerText(599.9f))
        assertEquals("10:00", timerText(600f))
    }

    @Test fun aHitSquashesItAndTheSquashFades() {
        val look = BubbleLook()
        look.hit(1500f)
        look.run(0.05f)
        assertTrue(look.squash > 0.1f)
        look.run(2f)
        assertTrue(abs(look.squash) < 0.01f)
        assertFalse(look.busy)
    }
}
