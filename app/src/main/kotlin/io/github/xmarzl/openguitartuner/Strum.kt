package io.github.xmarzl.openguitartuner

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Waits for a strum and cuts out the ringing chord that follows it. */
class StrumCapture(private val length: Int) {

    private val buffer = FloatArray(length)
    private var filled = -1 // -1: waiting for a strum
    private var skip = 0
    private var level = 0f

    val isCapturing: Boolean get() = filled >= 0

    /** Feeds the next [chunk]; returns the chord once it is complete (valid until the next call). */
    fun feed(chunk: FloatArray): FloatArray? {
        var energy = 0f
        for (x in chunk) energy += x * x
        val rms = sqrt(energy / chunk.size)
        val onset = rms > MIN_RMS && rms > ONSET_RATIO * level
        level = 0.6f * level + 0.4f * rms

        if (onset) {
            // Also restarts a running capture, so the last of several strums counts.
            filled = 0
            skip = ATTACK_CHUNKS
            return null
        }
        if (filled < 0) return null
        if (skip > 0) {
            skip--
            return null
        }
        val n = minOf(chunk.size, length - filled)
        chunk.copyInto(buffer, filled, 0, n)
        filled += n
        if (filled < length) return null
        filled = -1
        return buffer
    }

    private companion object {
        const val MIN_RMS = 0.003f
        const val ONSET_RATIO = 2.2f
        const val ATTACK_CHUNKS = 3 // the pick noise and the strum running across the strings
    }
}

/**
 * Reads the tuning of every string from one strummed chord: looks for the strongest spectral
 * peak close to where each string should be. Strings have to be roughly in tune already.
 */
class StrumAnalyzer(private val sampleRate: Int, private val targets: FloatArray) {

    private class Peak(val hz: Double, val magnitude: Double)

    /**
     * Deviation of each string in cents, null where no clear tone was found. Both halves of the
     * chord have to agree with the whole; a string that wavers is better reported as unknown.
     */
    fun analyze(samples: FloatArray): List<Float?> {
        val half = samples.size / 2
        val whole = read(samples)
        val first = read(samples.copyOfRange(0, half))
        val second = read(samples.copyOfRange(half, samples.size))
        return whole.mapIndexed { i, cents ->
            cents?.takeIf {
                listOf(first[i], second[i]).all { part -> part != null && abs(part - cents) <= AGREE_CENTS }
            }
        }
    }

    private fun read(samples: FloatArray): List<Float?> {
        val magnitude = spectrum(samples)
        val binHz = sampleRate.toDouble() / samples.size
        val result = arrayOfNulls<Float>(targets.size)
        val found = ArrayList<Double>()

        // Low strings first: their overtones may fall on the higher strings.
        for (i in targets.indices.sortedBy { targets[it] }) {
            val target = targets[i].toDouble()
            var hz = pick(peaksNear(magnitude, binHz, target), found)
            if (hz == null && !isOvertoneShared(i)) {
                // Phone microphones can miss a low fundamental; its octave tells the same.
                hz = pick(peaksNear(magnitude, binHz, 2 * target), found)?.div(2)
            }
            if (hz != null) {
                found.add(hz)
                result[i] = (1200 * log2(hz / target)).toFloat()
            }
        }
        return result.toList()
    }

    private fun isOvertoneShared(index: Int): Boolean = targets.indices.any { j ->
        j != index && (1..6).any { k -> abs(1200 * log2(k * targets[j] / (2 * targets[index]))) < 2 * RANGE_CENTS }
    }

    /** Prefers the strongest peak that is not just an overtone of a lower string. */
    private fun pick(peaks: List<Peak>, lower: List<Double>): Double? {
        val strongest = peaks.maxByOrNull { it.magnitude } ?: return null
        val own = peaks.filter { peak ->
            peak.magnitude > OWN_PEAK_SHARE * strongest.magnitude && lower.none { f ->
                (2..8).any { k -> abs(1200 * log2(peak.hz / (k * f))) < OVERTONE_CENTS }
            }
        }.maxByOrNull { it.magnitude }
        return (own ?: strongest).hz
    }

    private fun peaksNear(magnitude: DoubleArray, binHz: Double, hz: Double): List<Peak> {
        val ratio = 2.0.pow(RANGE_CENTS / 1200.0)
        val from = (hz / ratio / binHz).toInt().coerceAtLeast(2)
        val to = (hz * ratio / binHz).toInt() + 1
        if (to + 2 >= magnitude.size) return emptyList()

        // Noise floor: median of the wider neighbourhood.
        val around = magnitude.copyOfRange((from - 40).coerceAtLeast(1), (to + 40).coerceAtMost(magnitude.size))
        around.sort()
        val floor = around[around.size / 2]

        val peaks = ArrayList<Peak>()
        for (b in from..to) {
            val m = magnitude[b]
            if (m <= magnitude[b - 1] || m < magnitude[b + 1] || m < PEAK_OVER_FLOOR * floor || m < MIN_PEAK) continue
            // Parabola through the logarithms gives the position between the bins.
            val l = ln(magnitude[b - 1] + 1e-12)
            val c = ln(m)
            val r = ln(magnitude[b + 1] + 1e-12)
            val curve = l - 2 * c + r
            val offset = if (curve != 0.0) 0.5 * (l - r) / curve else 0.0
            val peakHz = (b + offset) * binHz
            if (abs(1200 * log2(peakHz / hz)) <= RANGE_CENTS) peaks.add(Peak(peakHz, m))
        }
        return peaks
    }

    /** Magnitudes of a Hann-windowed FFT, scaled so that a sine of amplitude a gives about a. */
    private fun spectrum(samples: FloatArray): DoubleArray {
        val n = samples.size
        require(n > 0 && n and (n - 1) == 0) { "length must be a power of two" }
        val re = DoubleArray(n) { samples[it] * (0.5 - 0.5 * cos(2 * PI * it / n)) }
        val im = DoubleArray(n)
        fft(re, im)
        return DoubleArray(n / 2) { hypot(re[it], im[it]) * 4 / n }
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                val t = re[i]
                re[i] = re[j]
                re[j] = t // the imaginary part is still all zero
            }
        }
        val cosines = DoubleArray(n / 2) { cos(2 * PI * it / n) }
        val sines = DoubleArray(n / 2) { -sin(2 * PI * it / n) }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            for (start in 0 until n step size) {
                for (k in 0 until half) {
                    val a = start + k
                    val b = a + half
                    val wr = cosines[k * step]
                    val wi = sines[k * step]
                    val xr = re[b] * wr - im[b] * wi
                    val xi = re[b] * wi + im[b] * wr
                    re[b] = re[a] - xr
                    im[b] = im[a] - xi
                    re[a] += xr
                    im[a] += xi
                }
            }
            size *= 2
        }
    }

    companion object {
        /** About 1.5 s at 44.1 kHz. */
        const val LENGTH = 65536

        /** How far off a string may be to be recognised as itself. */
        const val RANGE_CENTS = 60.0
        private const val AGREE_CENTS = 8f
        private const val OVERTONE_CENTS = 6.0
        private const val OWN_PEAK_SHARE = 0.2
        private const val PEAK_OVER_FLOOR = 6.0
        private const val MIN_PEAK = 1e-4
    }
}
