package io.github.xmarzl.openguitartuner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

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
