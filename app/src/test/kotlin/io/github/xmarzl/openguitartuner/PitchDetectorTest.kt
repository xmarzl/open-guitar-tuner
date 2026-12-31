package io.github.xmarzl.openguitartuner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class PitchDetectorTest {
    private val sampleRate = 44100
    private val size = 4096
    private val detector = PitchDetector(sampleRate, size)

    /** A plucked-string-like tone: fundamental plus strong overtones. */
    private fun tone(hz: Float) = FloatArray(size) { i ->
        val t = 2 * PI * hz * i / sampleRate
        (0.3 * sin(t) + 0.25 * sin(2 * t + 0.5) + 0.15 * sin(3 * t + 1.1)).toFloat()
    }

    @Test
    fun detectsAllStandardStrings() {
        val standard = Tuning.ALL.first()
        for (note in standard.notes) {
            val expected = Tuning.frequency(note, 440f)
            val detected = detector.detect(tone(expected))
            assertNotNull(detected)
            assertEquals(expected, detected!!, expected * 0.002f)
        }
    }

    /** Thin strings arrive very quietly and buried in hiss, especially from an unprocessed mic. */
    @Test
    fun detectsQuietNoisyHighStrings() {
        val rnd = Random(1)
        for (note in listOf(59, 64)) { // B3, E4
            val expected = Tuning.frequency(note, 440f)
            val clean = tone(expected)
            val quiet = FloatArray(size) { clean[it] * 0.01f + (rnd.nextFloat() * 2 - 1) * 0.0025f }
            val detected = detector.detect(quiet)
            assertNotNull("note $note", detected)
            // Hiss this strong costs some accuracy; the point is the right note, not a subharmonic.
            assertEquals(expected, detected!!, expected * 0.01f)
        }
    }

    @Test
    fun noiseHasNoPitch() {
        val rnd = Random(2)
        repeat(20) {
            assertNull(detector.detect(FloatArray(size) { (rnd.nextFloat() * 2 - 1) * 0.05f }))
        }
    }

    @Test
    fun silenceHasNoPitch() {
        assertNull(detector.detect(FloatArray(size)))
    }

    @Test
    fun matchesNearestStringWithCents() {
        val standard = Tuning.ALL.first()
        val match = standard.nearest(112f, 440f) // slightly sharp A2 (110 Hz)
        assertEquals(1, match.stringIndex)
        assertEquals(31.2f, match.cents, 0.5f)
        assertEquals("A2", standard.labels()[1])
    }
}
