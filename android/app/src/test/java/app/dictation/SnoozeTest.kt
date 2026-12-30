package app.dictation

import org.junit.Assert.assertEquals
import org.junit.Test

class SnoozeTest {
    @Test fun itLastsAnHour() {
        val start = 1_800_000_000_000L
        val until = start + Snooze.LENGTH_MS
        assertEquals(3_600_000L, Snooze.left(until, start))
        assertEquals(1L, Snooze.left(until, until - 1))
        assertEquals(0L, Snooze.left(until, until))
        assertEquals(0L, Snooze.left(until, until + 5_000))
        assertEquals(0L, Snooze.left(0, start))
    }

    @Test fun settingTheClockBackDoesNotSnoozeItForLonger() {
        val until = 1_800_000_000_000L
        assertEquals(0L, Snooze.left(until, until - Snooze.LENGTH_MS - 1))
    }
}
