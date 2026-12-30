package app.dictation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpusEncoderTest {
    private val tenSeconds = 160_000

    @Test
    fun aNoteEncodedToTheEndIsComplete() {
        assertTrue(OpusEncoder.isComplete(lastPacketUs = 9_980_000, samples = tenSeconds))
    }

    @Test
    fun aNoteMissingItsEndIsNot() {
        assertFalse(OpusEncoder.isComplete(lastPacketUs = 9_700_000, samples = tenSeconds))
        assertFalse(OpusEncoder.isComplete(lastPacketUs = -1, samples = tenSeconds))
    }
}
