package io.github.xmarzl.openguitartuner

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow

/** A guitar tuning: strings as MIDI note numbers, lowest string first. */
class Tuning(val name: String, val notes: List<Int>) {

    /** Result of matching a frequency to the closest string. */
    class Match(val stringIndex: Int, val cents: Float)

    fun labels(): List<String> = notes.map { noteName(it) }

    /** Finds the string closest to [hz]; cents is positive when [hz] is sharp. */
    fun nearest(hz: Float, a4: Float): Match {
        var best = 0
        var bestCents = Float.MAX_VALUE
        for (i in notes.indices) {
            val cents = 1200f * log2(hz / frequency(notes[i], a4))
            if (abs(cents) < abs(bestCents)) {
                best = i
                bestCents = cents
            }
        }
        return Match(best, bestCents)
    }

    companion object {
        private val NAMES = arrayOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")

        fun noteName(midi: Int): String = NAMES[midi % 12] + (midi / 12 - 1)

        fun frequency(midi: Int, a4: Float): Float = a4 * 2f.pow((midi - 69) / 12f)

        val ALL = listOf(
            Tuning("Standard", listOf(40, 45, 50, 55, 59, 64)),
            Tuning("Drop D", listOf(38, 45, 50, 55, 59, 64)),
            Tuning("Halbton tiefer", listOf(39, 44, 49, 54, 58, 63)),
            Tuning("Ganzton tiefer", listOf(38, 43, 48, 53, 57, 62)),
            Tuning("Drop C", listOf(36, 43, 48, 53, 57, 62)),
            Tuning("DADGAD", listOf(38, 45, 50, 55, 57, 62)),
            Tuning("Open D", listOf(38, 45, 50, 54, 57, 62)),
            Tuning("Open G", listOf(38, 43, 50, 55, 59, 62)),
            Tuning("Open E", listOf(40, 47, 52, 56, 59, 64)),
        )
    }
}
