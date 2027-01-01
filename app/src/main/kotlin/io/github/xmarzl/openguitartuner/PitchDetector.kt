package io.github.xmarzl.openguitartuner

import kotlin.math.sqrt

/**
 * Monophonic pitch detection with the YIN algorithm
 * (de Cheveigné & Kawahara, 2002).
 */
class PitchDetector(
    private val sampleRate: Int,
    private val bufferSize: Int,
    minFrequency: Float = 55f,
    maxFrequency: Float = 1000f,
) {
    private val tauMin = (sampleRate / maxFrequency).toInt().coerceAtLeast(2)
    private val tauMax = (sampleRate / minFrequency).toInt().coerceAtMost(bufferSize / 2)
    private val window = bufferSize - tauMax
    private val diff = FloatArray(tauMax + 1)

    /** Returns the fundamental frequency of [samples] in Hz, or null if there is no clear pitch. */
    fun detect(samples: FloatArray): Float? {
        require(samples.size >= bufferSize)

        var energy = 0f
        for (i in 0 until bufferSize) energy += samples[i] * samples[i]
        if (sqrt(energy / bufferSize) < SILENCE_RMS) return null

        // Difference function, then cumulative mean normalisation.
        diff[0] = 1f
        var runningSum = 0f
        for (tau in 1..tauMax) {
            var sum = 0f
            for (j in 0 until window) {
                val d = samples[j] - samples[j + tau]
                sum += d * d
            }
            runningSum += sum
            diff[tau] = if (runningSum > 0f) sum * tau / runningSum else 1f
        }

        // First dip below the threshold, followed down to its local minimum.
        var tau = tauMin
        var found = false
        var best = tauMin
        while (tau < tauMax) {
            if (diff[tau] < THRESHOLD) {
                while (tau + 1 < tauMax && diff[tau + 1] < diff[tau]) tau++
                found = true
                break
            }
            if (diff[tau] < diff[best]) best = tau
            tau++
        }
        if (!found) {
            // A quiet, noisy note may never dip that low: accept the deepest dip if it is still
            // clearly periodic. Plain noise stays far above this limit.
            if (diff[best] > FALLBACK_THRESHOLD) return null
            // Multiples of the period dip about equally deep, so take the first dip that comes
            // close to the deepest one rather than a subharmonic.
            val limit = diff[best] + FALLBACK_MARGIN
            tau = tauMin
            while (diff[tau] > limit) tau++
            while (tau + 1 < tauMax && diff[tau + 1] < diff[tau]) tau++
            if (tau <= tauMin) return null
        }

        // If the fundamental is faint, the octave overtone already looks periodic - but the true
        // period still fits clearly better. For a correct reading both fit about equally well.
        for (attempt in 0 until 2) {
            val doubled = lowestNear(2 * tau) ?: break
            val depth = depthAt(tau)
            if (depth < OCTAVE_MIN_DEPTH || depthAt(doubled) > OCTAVE_RATIO * depth) break
            tau = doubled
        }

        // Parabolic interpolation for sub-sample accuracy.
        val a = diff[tau - 1]
        val b = diff[tau]
        val c = diff[tau + 1]
        val denominator = a - 2 * b + c
        val refined = if (denominator != 0f) tau + (a - c) / (2 * denominator) else tau.toFloat()
        return sampleRate / refined
    }

    /** The deepest lag within 3 % of [lag], or null if that is out of range. */
    private fun lowestNear(lag: Int): Int? {
        val reach = (lag * 0.03f).toInt() + 1
        if (lag + reach >= tauMax) return null
        return (lag - reach..lag + reach).minByOrNull { diff[it] }
    }

    /** Depth of the dip at [tau] between the samples (0 = perfectly periodic). */
    private fun depthAt(tau: Int): Float {
        val a = diff[tau - 1]
        val b = diff[tau]
        val c = diff[tau + 1]
        val curve = a - 2 * b + c
        return if (curve > 0f) (b - (a - c) * (a - c) / (8 * curve)).coerceAtLeast(0f) else b
    }

    private companion object {
        const val THRESHOLD = 0.15f
        const val OCTAVE_MIN_DEPTH = 0.006f
        const val OCTAVE_RATIO = 0.4f
        const val FALLBACK_THRESHOLD = 0.3f
        const val FALLBACK_MARGIN = 0.06f

        // Only rejects digital silence; quiet notes (thin strings, unprocessed mic) must pass.
        const val SILENCE_RMS = 0.001f
    }
}
