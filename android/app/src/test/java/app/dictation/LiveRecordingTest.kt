package app.dictation

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LiveRecordingTest {
    @get:Rule val tmp = TemporaryFolder()

    private val copy by lazy { File(tmp.root, "recording/1.pcm") }

    /** Audio whose frames are loud where [speech] is true, so [LoudIsSpeech] can tell them apart. */
    private fun audio(speech: BooleanArray, extraSamples: Int = 0): ByteArray {
        val random = Random(1)
        return ByteArray((speech.size * SilenceTrimmer.FRAME + extraSamples) * 2) { i ->
            val loud = speech[minOf(i / 2 / SilenceTrimmer.FRAME, speech.size - 1)]
            if (i % 2 == 0) random.nextInt().toByte() else if (loud) 64 else 0
        }
    }

    private object LoudIsSpeech : SpeechDetector {
        override fun isSpeech(frame: ByteArray) = frame[1] >= 64
        override fun close() = Unit
    }

    /** "Compresses" by keeping the audio as it is. */
    private class Plain : PcmEncoder {
        private val out = ByteArrayOutputStream()
        override fun write(pcm: ByteArray) = out.write(pcm)
        override fun finish(): ByteArray = out.toByteArray()
        override fun close() = Unit
    }

    private fun run(
        pcm: ByteArray,
        chunk: Int = 1280,
        detector: () -> SpeechDetector = { LoudIsSpeech },
        encoder: () -> PcmEncoder = { Plain() },
    ): LiveRecording.Result {
        val live = LiveRecording(copy, detector, encoder)
        for (at in pcm.indices step chunk) live.add(pcm.copyOfRange(at, minOf(at + chunk, pcm.size)))
        return live.finish(pcm)
    }

    private fun flags(vararg runs: Pair<Boolean, Int>) = runs.flatMap { (s, n) -> List(n) { s } }.toBooleanArray()

    @Test
    fun trimsExactlyLikeTheTrimmerDoesAfterwards() {
        val random = Random(42)
        repeat(60) {
            val runs = Array(random.nextInt(1, 8)) { random.nextBoolean() to random.nextInt(1, 90) }
            val speech = flags(*runs)
            val pcm = audio(speech, extraSamples = random.nextInt(0, SilenceTrimmer.FRAME))
            val result = run(pcm, chunk = random.nextInt(1, 2000) * 2)
            assertArrayEquals(runs.toList().toString(), SilenceTrimmer.trim(pcm, speech), result.trimmed)
            assertArrayEquals(result.trimmed, result.ogg)
            assertEquals(speech.any { it }, result.hasSpeech)
        }
    }

    @Test
    fun acceptsPiecesThatSplitASample() {
        val speech = flags(true to 20, false to 60, true to 20)
        val pcm = audio(speech)
        assertArrayEquals(SilenceTrimmer.trim(pcm, speech), run(pcm, chunk = 777).trimmed)
    }

    @Test
    fun theCopyOnDiskHoldsTheAudioBeforeStop() {
        val pcm = audio(flags(true to 40))
        val live = LiveRecording(copy, { LoudIsSpeech }, { Plain() })
        live.add(pcm)
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (copy.length() < pcm.size && System.nanoTime() < deadline) Thread.sleep(5)
        assertArrayEquals(pcm, copy.readBytes())
        live.finish(pcm)
        assertArrayEquals(pcm, copy.readBytes())
    }

    @Test
    fun aBrokenDetectorMeansUntrimmedAudio() {
        val pcm = audio(flags(true to 20, false to 90, true to 20))
        var seen = 0
        val breaksLater = object : SpeechDetector {
            override fun isSpeech(frame: ByteArray): Boolean = if (++seen > 50) error("detector") else true
            override fun close() = Unit
        }
        for (detector in listOf<() -> SpeechDetector>({ error("no model") }, { breaksLater })) {
            val result = run(pcm, detector = detector)
            assertArrayEquals(pcm, result.trimmed)
            assertNull(result.ogg)
            assertTrue(result.hasSpeech)
            assertArrayEquals(pcm, copy.readBytes())
        }
    }

    @Test
    fun aBrokenEncoderMeansNoCompressedAudio() {
        val speech = flags(true to 20, false to 90, true to 20)
        val pcm = audio(speech)
        val breaksAtTheEnd = object : PcmEncoder {
            override fun write(pcm: ByteArray) = Unit
            override fun finish(): ByteArray = error("cut off")
            override fun close() = Unit
        }
        for (encoder in listOf<() -> PcmEncoder>({ error("no codec") }, { breaksAtTheEnd })) {
            val result = run(pcm, encoder = encoder)
            assertArrayEquals(SilenceTrimmer.trim(pcm, speech), result.trimmed)
            assertNull(result.ogg)
        }
    }

    @Test
    fun aFullDiskDoesNotStopTheDictation() {
        tmp.newFile("recording") // A file where the folder should be, so nothing can be written there.
        val speech = flags(true to 20, false to 90, true to 20)
        val pcm = audio(speech)
        assertArrayEquals(SilenceTrimmer.trim(pcm, speech), run(pcm).trimmed)
    }

    @Test
    fun theMicrophoneNeverWaitsForTheWork() {
        val hold = CountDownLatch(1)
        val slow = object : SpeechDetector {
            override fun isSpeech(frame: ByteArray): Boolean = true.also { hold.await(5, TimeUnit.SECONDS) }
            override fun close() = Unit
        }
        val pcm = audio(flags(true to 40))
        val live = LiveRecording(copy, { slow }, { Plain() })
        val start = System.nanoTime()
        live.add(pcm)
        assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(1))
        hold.countDown()
        assertArrayEquals(pcm, live.finish(pcm).trimmed)
    }

    @Test
    fun closesWhatItOpened() {
        var open = 0
        run(
            audio(flags(true to 20)),
            detector = { open++; object : SpeechDetector by LoudIsSpeech { override fun close() { open-- } } },
            encoder = { open++; object : PcmEncoder by Plain() { override fun close() { open-- } } },
        )
        assertEquals(0, open)
        assertFalse(copy.length() == 0L)
    }
}
