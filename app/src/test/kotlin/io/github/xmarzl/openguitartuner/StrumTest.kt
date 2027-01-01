package io.github.xmarzl.openguitartuner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class StrumTest {
    private val rate = 44100

    /** A strummed chord with decaying, slightly inharmonic overtones, a weak bass and hiss. */
    private fun chord(hz: List<Float>, rnd: Random, volume: Double = 0.1): FloatArray {
        val out = DoubleArray(StrumAnalyzer.LENGTH)
        for (f in hz) {
            val loud = rnd.nextDouble(0.5, 1.0)
            for (k in 1..8) {
                val fk = k * f * sqrt(1 + 6e-5 * k * k)
                val amp = volume * loud * rnd.nextDouble(0.3, 1.0) / k * if (fk < 100) 0.35 else 1.0
                val phase = rnd.nextDouble(2 * PI)
                val decay = 0.8 + 0.3 * k
                // A rotating, shrinking pointer: much faster than a sine per sample.
                val shrink = exp(-decay / rate)
                val turnRe = shrink * cos(2 * PI * fk / rate)
                val turnIm = shrink * sin(2 * PI * fk / rate)
                var re = amp * cos(phase)
                var im = amp * sin(phase)
                for (i in out.indices) {
                    out[i] += im
                    val next = re * turnRe - im * turnIm
                    im = re * turnIm + im * turnRe
                    re = next
                }
            }
        }
        return FloatArray(out.size) { (out[it] + rnd.nextDouble(-0.002, 0.002)).toFloat() }
    }

    /** Share of strings read within [tolerance] cents over several randomly detuned chords. */
    private fun accuracy(tuning: Tuning, spread: Double, tolerance: Float): Double {
        val rnd = Random(5)
        val targets = tuning.notes.map { Tuning.frequency(it, 440f) }
        val analyzer = StrumAnalyzer(rate, targets.toFloatArray())
        var good = 0
        val rounds = 12
        repeat(rounds) {
            val off = targets.map { rnd.nextDouble(-spread, spread) }
            val cents = analyzer.analyze(chord(targets.mapIndexed { i, f -> (f * 2.0.pow(off[i] / 1200)).toFloat() }, rnd))
            good += cents.indices.count { i -> cents[i]?.let { abs(it - off[i]) <= tolerance } ?: false }
        }
        return good / (rounds * targets.size).toDouble()
    }

    private fun check(instrument: String, tuning: String, minimum: Double) {
        val t = Instrument.ALL.first { it.id == instrument }.tunings.first { it.name == tuning }
        val share = accuracy(t, 40.0, 5f)
        println("STRUM $instrument $tuning: $share")
        assertTrue("$instrument $tuning: $share", share >= minimum)
    }

    @Test fun readsStandardGuitar() = check("guitar", "Standard", 0.95)
    @Test fun readsOpenD() = check("guitar", "Open D-Dur", 0.75)
    @Test fun readsOpenG() = check("guitar", "Open G-Dur", 0.75)
    @Test fun readsBass() = check("bass", "Standard", 0.9)
    @Test fun readsUkulele() = check("ukulele", "Standard", 0.95)

    @Test
    fun missingStringAndNoiseGiveNoReading() {
        val rnd = Random(3)
        val targets = Tuning.GUITAR.first().notes.map { Tuning.frequency(it, 440f) }
        val analyzer = StrumAnalyzer(rate, targets.toFloatArray())
        val cents = analyzer.analyze(chord(targets.filterIndexed { i, _ -> i != 3 }, rnd)) // no G3
        assertNull(cents[3])
        assertEquals(5, cents.count { it != null })
        val noise = analyzer.analyze(FloatArray(StrumAnalyzer.LENGTH) { rnd.nextFloat() * 0.02f - 0.01f })
        assertTrue("$noise", noise.all { it == null })
    }

    @Test
    fun captureStartsWithStrumAndReturnsOneChord() {
        val capture = StrumCapture(8192)
        val quiet = FloatArray(2048) { 0.0002f }
        val loud = FloatArray(2048) { if (it % 2 == 0) 0.1f else -0.1f }
        repeat(20) { assertNull(capture.feed(quiet)) }
        assertTrue(!capture.isCapturing)
        var chord: FloatArray? = null
        var fed = 0
        while (chord == null && fed < 20) {
            chord = capture.feed(loud)
            fed++
        }
        assertNotNull(chord)
        assertEquals(0.1f, abs(chord!![0]), 1e-6f)
        repeat(20) { assertNull(capture.feed(loud)) } // still ringing: no second result
    }
}
