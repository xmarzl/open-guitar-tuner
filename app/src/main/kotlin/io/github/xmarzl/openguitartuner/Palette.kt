package io.github.xmarzl.openguitartuner

/** The colours of one watercolour look. RGB values without alpha are named `…Rgb`. */
class Palette(
    val dark: Boolean,
    val paper: Int,
    val ink: Int,
    /** Bar and marks once a string is in tune. */
    val inTune: Int,
    val red: Int,
    val orange: Int,
    val yellow: Int,
    val green: Int,
    val washStrength: Float,
    /** Patches behind the top bar and the strings. */
    val patchRgb: Int,
    val patchStrength: Float,
    /** Water blooms inside a wash (ARGB centre colour). */
    val bloom: Int,
    val veil: Int,
    val panelRgb: Int,
    val selectedRgb: Int,
) {
    companion object {
        val LIGHT = Palette(
            dark = false,
            paper = 0xFFFAF5E9.toInt(),
            ink = 0xFF2F3A56.toInt(), // Payne's grey
            inTune = 0xFF2E5E3E.toInt(), // hooker's green, deep
            red = 0xFFC9504C.toInt(), // alizarin
            orange = 0xFFE08A4F.toInt(),
            yellow = 0xFFEEC65A.toInt(), // gamboge
            green = 0xFF7FB56A.toInt(), // sap green
            washStrength = 0.86f,
            patchRgb = 0xFFF6E3, // pigment lifted off with a wet brush
            patchStrength = 0.3f,
            bloom = 0x38FFFDF5,
            veil = 0x732F3A56,
            panelRgb = 0x7FA8C9,
            selectedRgb = 0x7FB56A,
        )

        /** The same painting on black paper: deep washes, chalk-white ink. */
        val DARK = Palette(
            dark = true,
            paper = 0xFF14161F.toInt(),
            ink = 0xFFF4ECDC.toInt(),
            inTune = 0xFFCFF5C8.toInt(),
            red = 0xFFC2484C.toInt(),
            orange = 0xFFD07A3E.toInt(),
            yellow = 0xFFDDB548.toInt(),
            green = 0xFF5FA968.toInt(),
            washStrength = 0.62f,
            patchRgb = 0x0B0C12, // pooled, darker pigment
            patchStrength = 0.42f,
            bloom = 0x1EFFF2DC,
            veil = 0x99000000.toInt(),
            panelRgb = 0x44668C,
            selectedRgb = 0x5FA968,
        )

        var current: Palette = LIGHT
    }
}
