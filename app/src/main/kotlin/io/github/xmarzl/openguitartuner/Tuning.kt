package io.github.xmarzl.openguitartuner

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/** A guitar tuning: strings as MIDI note numbers, lowest string first. */
class Tuning(
    val name: String,
    val notes: List<Int>,
    private val spelling: Array<String> = NAMES,
) {

    /** Result of matching a frequency: the string (or note) it is closest to. */
    class Match(val stringIndex: Int, val note: Int, val cents: Float)

    /** A tuning without fixed strings accepts every semitone. */
    val isChromatic: Boolean get() = notes.isEmpty()

    fun labels(): List<String> = notes.map { noteName(it, spelling) }

    /** Finds the string closest to [hz]; cents is positive when [hz] is sharp. */
    fun nearest(hz: Float, a4: Float): Match {
        if (isChromatic) {
            val exact = 69 + 12 * log2(hz / a4)
            val note = exact.roundToInt()
            return Match(-1, note, (exact - note) * 100f)
        }
        var best = 0
        var bestCents = Float.MAX_VALUE
        for (i in notes.indices) {
            val cents = 1200f * log2(hz / frequency(notes[i], a4))
            if (abs(cents) < abs(bestCents)) {
                best = i
                bestCents = cents
            }
        }
        return Match(best, notes[best], bestCents)
    }

    companion object {
        private val NAMES = arrayOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")

        private val SHARPS = arrayOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")
        private val FLATS = arrayOf("C", "D♭", "D", "E♭", "E", "F", "G♭", "G", "A♭", "A", "B♭", "B")

        // Roots (pitch classes) whose key signature is written with sharps.
        private val SHARP_MAJOR = setOf(0, 7, 2, 9, 4, 11, 6)
        private val SHARP_MINOR = setOf(9, 4, 11, 6, 1, 8)

        fun noteName(midi: Int, spelling: Array<String> = NAMES): String =
            spelling[midi % 12] + (midi / 12 - 1)

        fun frequency(midi: Int, a4: Float): Float = a4 * 2f.pow((midi - 69) / 12f)

        /** Open tuning (strings form the chord) for a root pitch class 0 = C … 11 = B. */
        private fun open(root: Int, minor: Boolean): Tuning {
            val third = if (minor) 3 else 4
            val notes = if (root in 5..9) {
                // F … A: shape of Open G (5 1 5 1 3 5), root on the fifth string.
                val r = 36 + root
                listOf(r - 5, r, r + 7, r + 12, r + 12 + third, r + 19)
            } else {
                // B♭ … E: shape of Open D (1 5 1 3 5 1), root on the lowest string.
                val r = if (root >= 10) 24 + root else 36 + root
                listOf(r, r + 7, r + 12, r + 12 + third, r + 19, r + 24)
            }
            val spelling = if (root in (if (minor) SHARP_MINOR else SHARP_MAJOR)) SHARPS else FLATS
            return Tuning("Open ${spelling[root]}-${if (minor) "Moll" else "Dur"}", notes, spelling)
        }

        val ALL: List<Tuning> = listOf(
            Tuning("Standard", listOf(40, 45, 50, 55, 59, 64)),
            Tuning("Chromatisch", emptyList()),
            Tuning("Drop D", listOf(38, 45, 50, 55, 59, 64)),
            Tuning("Halbton tiefer", listOf(39, 44, 49, 54, 58, 63)),
            Tuning("Ganzton tiefer", listOf(38, 43, 48, 53, 57, 62)),
            Tuning("Drop C", listOf(36, 43, 48, 53, 57, 62)),
            Tuning("DADGAD", listOf(38, 45, 50, 55, 57, 62)),
        ) + (0..11).map { open(it, minor = false) } + (0..11).map { open(it, minor = true) }
    }
}
