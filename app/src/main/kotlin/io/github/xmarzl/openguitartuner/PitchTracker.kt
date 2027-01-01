package io.github.xmarzl.openguitartuner

import kotlin.math.abs
import kotlin.math.log2

/**
 * Turns raw pitch readings into a steady one. While a note rings on, its overtones can briefly
 * outweigh it; such jumps to a multiple of the current pitch are folded back unless a new note
 * was plucked. Any other jump has to be confirmed by a second reading.
 */
class PitchTracker {

    private val recent = FloatArray(3)
    private var count = 0
    private var current = 0f // 0: no note
    private var pending = 0f
    private var missed = 0
    private var previousRms = 0f
    private var sinceOnset = ONSET_FRAMES

    /** Feeds one reading (null: no clear pitch) with its loudness; returns the pitch to show. */
    fun update(reading: Float?, rms: Float): Float? {
        sinceOnset = if (rms > ONSET_RATIO * previousRms) 0 else sinceOnset + 1
        previousRms = rms

        if (reading == null) {
            // Keep the last reading through short dropouts while a note decays.
            missed++
            if (missed >= HOLD_FRAMES) {
                current = 0f
                pending = 0f
            }
            return shown()
        }
        missed = 0

        var pitch: Float = reading
        if (current > 0f && sinceOnset >= ONSET_FRAMES) {
            for (k in 2..4) {
                if (distance(pitch, k * current) < SAME_NOTE_CENTS) {
                    pitch /= k
                    break
                }
            }
        }

        if (current > 0f && distance(pitch, current) < SAME_NOTE_CENTS) {
            pending = 0f
            recent[count % 3] = pitch
            count++
            // Median of the last three readings suppresses single outliers.
            current = if (count < 3) pitch else median(recent[0], recent[1], recent[2])
        } else if (pending > 0f && distance(pitch, pending) < SAME_NOTE_CENTS) {
            pending = 0f
            recent[0] = pitch
            count = 1
            current = pitch
        } else {
            pending = pitch
        }
        return shown()
    }

    private fun shown(): Float? = if (current > 0f) current else null

    private fun distance(a: Float, b: Float) = abs(1200 * log2(a / b))

    private fun median(a: Float, b: Float, c: Float) = maxOf(minOf(a, b), minOf(maxOf(a, b), c))

    private companion object {
        const val HOLD_FRAMES = 20 // ≈ 0.9 s
        const val ONSET_FRAMES = 5 // how long after a pluck any jump is believed
        const val ONSET_RATIO = 1.5f
        const val SAME_NOTE_CENTS = 60f
    }
}
