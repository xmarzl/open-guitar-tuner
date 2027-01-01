package io.github.xmarzl.openguitartuner

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.floor
import kotlin.math.sin

/**
 * The last seconds of the position bar as a strip of brush dabs: "now" is at the right edge,
 * the past drifts left, where the dabs crumble to dust and fade out.
 */
class PitchTrail(private val dp: Float) {

    private class Dab(val slot: Long, val position: Float, val inTune: Boolean)

    private val dabs = ArrayDeque<Dab>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    var seconds: Int = 5
        set(value) {
            field = value
            clear() // the time slots change their length
        }

    private val slotMillis: Float get() = seconds * 1000f / SLOTS

    fun clear() = dabs.clear()

    /** Remembers the bar at [position] (0 = top of the scale, 1 = bottom). */
    fun add(now: Long, position: Float, inTune: Boolean) {
        val slot = (now / slotMillis).toLong()
        if (dabs.lastOrNull()?.slot == slot) dabs.removeLast()
        dabs.addLast(Dab(slot, position, inTune))
    }

    /** Draws the strip into [area]; true while anything is left to move. */
    fun draw(c: Canvas, area: RectF, now: Long, palette: Palette): Boolean {
        val time = now / slotMillis
        while (dabs.isNotEmpty() && time - dabs.first().slot > SLOTS + 1) dabs.removeFirst()

        val step = area.width() / SLOTS
        val halfHeight = 6 * dp
        for (dab in dabs) {
            val age = ((time - dab.slot) / SLOTS).coerceIn(0f, 1f)
            val right = area.right - (time - dab.slot - 1) * step
            val y = area.top + dab.position * area.height() + (noise(dab.slot, 0) - 0.5f) * 1.6f * dp
            val color = (if (dab.inTune) palette.inTune else palette.ink) and 0xFFFFFF
            val decay = ((age - CRUMBLE_FROM) / (1 - CRUMBLE_FROM)).coerceIn(0f, 1f)

            val solid = 1 - decay * 2.2f
            if (solid > 0f) {
                paint.color = ((150 * solid).toInt() shl 24) or color
                val h = halfHeight * (0.85f + 0.3f * noise(dab.slot, 1))
                rect.set(right - step * 0.94f, y - h, right, y + h)
                c.drawRoundRect(rect, 1.8f * dp, 1.8f * dp, paint)
            }
            if (decay > 0f) {
                // Grains start where the dab was, then scatter, sink a little and vanish.
                val alpha = (190 * minOf(1f, decay * 4) * (1 - decay)).toInt()
                paint.color = (alpha shl 24) or color
                for (g in 0 until GRAINS) {
                    val sx = noise(dab.slot, 10 + g)
                    val sy = noise(dab.slot, 30 + g)
                    val drift = noise(dab.slot, 50 + g)
                    val x = right - sx * step - decay * decay * drift * 26 * dp
                    val gy = y + (sy - 0.5f) * 2 * halfHeight * (1 + 4.5f * decay) + decay * decay * 16 * dp * drift
                    c.drawCircle(x, gy, (0.7f + 1.1f * sx * drift + 0.5f * sy) * dp * (1 - 0.5f * decay), paint)
                }
            }
        }
        return dabs.isNotEmpty()
    }

    /** A fixed pseudo-random value in 0..1, so grains keep their path from frame to frame. */
    private fun noise(slot: Long, salt: Int): Float {
        val v = sin((slot % 4093) * 12.9898 + salt * 78.233) * 43758.5453
        return (v - floor(v)).toFloat()
    }

    private companion object {
        const val SLOTS = 56
        const val GRAINS = 11
        const val CRUMBLE_FROM = 0.62f
    }
}
