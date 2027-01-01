package io.github.xmarzl.openguitartuner

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/** A tuning: strings as MIDI note numbers in the order they sit on the instrument. */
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

    /** The notes as text, 12-string tunings on two lines (main strings, octave strings). */
    fun description(): String =
        labels().chunked(if (notes.size > 7) 6 else 7).joinToString("\n") { it.joinToString("  ") }

    /**
     * The same tuning on a 12-string guitar: the six main strings, then their thin partners -
     * an octave up for the four low courses, in unison for the two high ones.
     */
    fun doubled() = Tuning(name, notes + notes.mapIndexed { i, n -> if (i < 4) n + 12 else n }, spelling)

    /** Finds the string closest to [hz]; cents is positive when [hz] is sharp. */
    fun nearest(hz: Float, a4: Float): Match {
        if (isChromatic) {
            val exact = 69 + 12 * log2(hz / a4)
            val note = exact.roundToInt()
            return Match(-1, note, (exact - note) * 100f)
        }
        var best = 0
        for (i in notes.indices) {
            if (abs(centsFrom(i, hz, a4)) < abs(centsFrom(best, hz, a4))) best = i
        }
        return against(best, hz, a4)
    }

    /** Measures [hz] against one particular string, however far off it is. */
    fun against(stringIndex: Int, hz: Float, a4: Float): Match =
        Match(stringIndex, notes[stringIndex], centsFrom(stringIndex, hz, a4))

    private fun centsFrom(stringIndex: Int, hz: Float, a4: Float) =
        1200f * log2(hz / frequency(notes[stringIndex], a4))

    /**
     * How many semitones the most-raised string sits above the same string in [standard];
     * 0 if nothing is raised. Raised strings carry more tension and can snap.
     */
    fun raisedAbove(standard: Tuning): Int {
        if (isChromatic || notes.size != standard.notes.size) return 0
        return notes.indices.maxOf { notes[it] - standard.notes[it] }.coerceAtLeast(0)
    }

    companion object {
        private val NAMES = arrayOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")
        private val SHARPS = arrayOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")
        private val FLATS = arrayOf("C", "D♭", "D", "E♭", "E", "F", "G♭", "G", "A♭", "A", "B♭", "B")

        // Roots (pitch classes) whose key signature is written with sharps.
        private val SHARP_MAJOR = setOf(0, 7, 2, 9, 4, 11, 6)
        private val SHARP_MINOR = setOf(9, 4, 11, 6, 1, 8)

        const val CHROMATIC_NAME = "Chromatisch"

        fun noteName(midi: Int, spelling: Array<String> = NAMES): String =
            spelling[midi % 12] + (midi / 12 - 1)

        fun frequency(midi: Int, a4: Float): Float = a4 * 2f.pow((midi - 69) / 12f)

        fun chromatic() = Tuning(CHROMATIC_NAME, emptyList())

        /** Open guitar tuning (strings form the chord) for a root pitch class 0 = C … 11 = B. */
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

        val GUITAR: List<Tuning> = listOf(
            Tuning("Standard", listOf(40, 45, 50, 55, 59, 64)),
            chromatic(),
            Tuning("Drop D", listOf(38, 45, 50, 55, 59, 64)),
            Tuning("Halbton tiefer", listOf(39, 44, 49, 54, 58, 63)),
            Tuning("Ganzton tiefer", listOf(38, 43, 48, 53, 57, 62)),
            Tuning("Drop C", listOf(36, 43, 48, 53, 57, 62)),
            Tuning("DADGAD", listOf(38, 45, 50, 55, 57, 62)),
        ) + (0..11).map { open(it, minor = false) } + (0..11).map { open(it, minor = true) }
    }
}

/** An instrument with its tunings; the first tuning is its standard one. */
class Instrument(
    val id: String,
    val name: String,
    val tunings: List<Tuning>,
    /** Needs pitch detection well below the guitar's range. */
    val lowRange: Boolean = false,
) {
    val standard: Tuning get() = tunings.first()

    companion object {
        val ALL = listOf(
            Instrument("guitar", "Gitarre", Tuning.GUITAR),
            Instrument(
                "guitar7", "7-Saiter", listOf(
                    Tuning("Standard", listOf(35, 40, 45, 50, 55, 59, 64)),
                    Tuning.chromatic(),
                    Tuning("Drop A", listOf(33, 40, 45, 50, 55, 59, 64)),
                    Tuning("Halbton tiefer", listOf(34, 39, 44, 49, 54, 58, 63)),
                )
            ),
            Instrument(
                "guitar12", "12-Saiter",
                Tuning.GUITAR.map { if (it.isChromatic) Tuning.chromatic() else it.doubled() }
            ),
            Instrument(
                "bass", "Bass", listOf(
                    Tuning("Standard", listOf(28, 33, 38, 43)),
                    Tuning.chromatic(),
                    Tuning("Drop D", listOf(26, 33, 38, 43)),
                    Tuning("Halbton tiefer", listOf(27, 32, 37, 42)),
                    Tuning("Ganzton tiefer", listOf(26, 31, 36, 41)),
                ), lowRange = true
            ),
            Instrument(
                "bass5", "5-Saiter-Bass", listOf(
                    Tuning("Standard", listOf(23, 28, 33, 38, 43)),
                    Tuning.chromatic(),
                    Tuning("Hohes C", listOf(28, 33, 38, 43, 48)),
                ), lowRange = true
            ),
            Instrument(
                "ukulele", "Ukulele", listOf(
                    Tuning("Standard", listOf(67, 60, 64, 69)),
                    Tuning.chromatic(),
                    Tuning("Tiefes G", listOf(55, 60, 64, 69)),
                    Tuning("D-Stimmung", listOf(69, 62, 66, 71)),
                    Tuning("Bariton", listOf(50, 55, 59, 64)),
                )
            ),
            Instrument(
                "banjo", "Banjo", listOf(
                    Tuning("Open G", listOf(67, 50, 55, 59, 62)),
                    Tuning.chromatic(),
                    Tuning("Double C", listOf(67, 48, 55, 60, 62)),
                    Tuning("C-Stimmung", listOf(67, 48, 55, 59, 62)),
                    Tuning("Open D", listOf(66, 50, 54, 57, 62)),
                )
            ),
            Instrument("mandolin", "Mandoline", listOf(Tuning("Standard", listOf(55, 62, 69, 76)), Tuning.chromatic())),
            Instrument("violin", "Violine", listOf(Tuning("Standard", listOf(55, 62, 69, 76)), Tuning.chromatic())),
            Instrument("viola", "Bratsche", listOf(Tuning("Standard", listOf(48, 55, 62, 69)), Tuning.chromatic())),
            Instrument("cello", "Cello", listOf(Tuning("Standard", listOf(36, 43, 50, 57)), Tuning.chromatic())),
        )
    }
}
