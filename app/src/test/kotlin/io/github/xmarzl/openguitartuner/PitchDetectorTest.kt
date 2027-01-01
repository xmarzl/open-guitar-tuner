package io.github.xmarzl.openguitartuner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        val standard = Tuning.GUITAR.first()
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
        val standard = Tuning.GUITAR.first()
        val match = standard.nearest(112f, 440f) // slightly sharp A2 (110 Hz)
        assertEquals(1, match.stringIndex)
        assertEquals(31.2f, match.cents, 0.5f)
        assertEquals("A2", standard.labels()[1])
    }

    @Test
    fun chromaticMatchesAnyNote() {
        val chromatic = Tuning.GUITAR.first { it.isChromatic }
        val match = chromatic.nearest(Tuning.frequency(61, 440f) * 1.01f, 440f) // sharp C♯4
        assertEquals(61, match.note)
        assertEquals(17.2f, match.cents, 0.5f)
    }

    @Test
    fun openTuningsCoverAllKeys() {
        fun notes(name: String) = Tuning.GUITAR.first { it.name == name }.labels().joinToString(" ")
        assertEquals("D2 A2 D3 F♯3 A3 D4", notes("Open D-Dur"))
        assertEquals("D2 A2 D3 F3 A3 D4", notes("Open D-Moll"))
        assertEquals("D2 G2 D3 G3 B3 D4", notes("Open G-Dur"))
        assertEquals("E2 A2 E3 A3 C4 E4", notes("Open A-Moll"))
        assertEquals("E2 B2 E3 G♯3 B3 E4", notes("Open E-Dur"))
        assertEquals("E♭2 B♭2 E♭3 G3 B♭3 E♭4", notes("Open E♭-Dur"))
        assertEquals("C♯2 G♯2 C♯3 E3 G♯3 C♯4", notes("Open C♯-Moll"))
        assertEquals(24, Tuning.GUITAR.count { it.name.startsWith("Open ") })
        assertEquals(Tuning.GUITAR.size, Tuning.GUITAR.map { it.name }.distinct().size)
        // Nothing tighter than standard tuning's top string or absurdly slack.
        for (t in Tuning.GUITAR) for (n in t.notes) assertTrue(t.name, n in 34..64)
    }

    @Test
    fun detectsBassStringsWithLongWindow() {
        val bassSize = 8192
        val bass = PitchDetector(sampleRate, bassSize, 27f)
        for (note in Instrument.ALL.first { it.id == "bass5" }.standard.notes) {
            val expected = Tuning.frequency(note, 440f)
            val samples = FloatArray(bassSize) { i ->
                val t = 2 * PI * expected * i / sampleRate
                // A phone mic barely hears a bass fundamental: mostly overtones.
                (0.05 * sin(t) + 0.3 * sin(2 * t + 0.5) + 0.2 * sin(3 * t + 1.1)).toFloat()
            }
            val detected = bass.detect(samples)
            assertNotNull("note $note", detected)
            assertEquals(expected, detected!!, expected * 0.003f)
        }
    }

    @Test
    fun lockedStringIsMeasuredHoweverFarOff() {
        val standard = Tuning.GUITAR.first()
        val match = standard.against(5, 262f, 440f) // high E string tuned down to about C4
        assertEquals(5, match.stringIndex)
        assertEquals(-398f, match.cents, 2f)
    }

    @Test
    fun warnsOnlyAboutClearlyRaisedStrings() {
        val guitar = Instrument.ALL.first()
        fun raised(name: String) = guitar.tunings.first { it.name == name }.raisedAbove(guitar.standard)
        assertEquals(0, raised("Drop D"))
        assertEquals(0, raised("Open D-Dur"))
        assertEquals(2, raised("Open E-Dur"))
        assertEquals(2, raised("Open A-Moll"))
        assertEquals(0, raised(Tuning.CHROMATIC_NAME))
        for (instrument in Instrument.ALL) {
            assertEquals(instrument.tunings.size, instrument.tunings.map { it.name }.distinct().size)
            assertEquals(0, instrument.standard.raisedAbove(instrument.standard))
        }
    }

    @Test
    fun twelveStringHasOctaveAndUnisonPartners() {
        val twelve = Instrument.ALL.first { it.id == "guitar12" }
        assertEquals("E2  A2  D3  G3  B3  E4\nE3  A3  D4  G4  B3  E4", twelve.standard.description())
        assertEquals(9, twelve.standard.nearest(392f, 440f).stringIndex) // G4, octave of the G course
        assertTrue(twelve.tunings.all { it.isChromatic || it.notes.size == 12 })
    }

    /** A phone mic hardly hears the lowest fundamentals: the octave overtone dominates. */
    @Test
    fun weakFundamentalIsNotReadAnOctaveHigh() {
        val rnd = Random(4)
        for (hz in listOf(69.3f, 73.4f, 82.4f, 110f)) for (odd in listOf(0.03, 0.06, 0.12)) {
            val samples = FloatArray(size) { i ->
                val t = 2 * PI * hz * i / sampleRate
                (0.1 * (odd * sin(t) + 0.5 * sin(2 * t + 0.5) + odd * sin(3 * t + 1.1) + 0.2 * sin(4 * t + 2)) +
                    rnd.nextDouble(-0.001, 0.001)).toFloat()
            }
            val detected = detector.detect(samples)
            assertNotNull("$hz/$odd", detected)
            assertEquals("odd overtones $odd", hz, detected!!, hz * 0.005f)
        }
    }

    /** The octave check must not pull clean high notes down. */
    @Test
    fun highNotesStayWhereTheyAre() {
        for (note in 55..81) {
            val expected = Tuning.frequency(note, 440f)
            assertEquals("note $note", expected, detector.detect(tone(expected))!!, expected * 0.004f)
        }
    }
}
