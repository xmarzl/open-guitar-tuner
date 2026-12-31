package io.github.xmarzl.openguitartuner

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.random.Random

/** Watercolour painting primitives shared by the tuner screen and its pop-ups. */
class Watercolor(private val dp: Float) {

    fun grainShader(rnd: Random): Shader =
        BitmapShader(makeGrain(rnd), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)

    /**
     * Paints one watercolour wash: two translucent, slightly different wobbly layers with soft
     * edges, a darker pigment rim, lighter water blooms and paper grain showing through.
     */
    fun wash(
        c: Canvas, rect: RectF, radius: Float, shader: Shader?, rgb: Int,
        strength: Float, grain: Shader, rnd: Random,
    ) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = shader
        if (shader == null) p.color = Color.BLACK or rgb

        val outer = wobblyRect(rect, radius, 2.6f * dp, rnd)
        val innerRect = RectF(rect).apply { inset(2.5f * dp, 2.5f * dp) }
        val inner = wobblyRect(innerRect, radius, 4f * dp, rnd)

        p.maskFilter = BlurMaskFilter(4 * dp, BlurMaskFilter.Blur.NORMAL)
        p.alpha = (200 * strength).toInt()
        c.drawPath(outer, p)
        p.maskFilter = BlurMaskFilter(1.5f * dp, BlurMaskFilter.Blur.NORMAL)
        p.alpha = (110 * strength).toInt()
        c.drawPath(inner, p)

        // Pigment collects at the edge of a wet wash.
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.2f * dp
        p.maskFilter = BlurMaskFilter(1.2f * dp, BlurMaskFilter.Blur.NORMAL)
        p.alpha = (120 * strength).toInt()
        c.drawPath(outer, p)
        p.style = Paint.Style.FILL
        p.maskFilter = null

        c.save()
        c.clipPath(outer)
        // Blooms where water pushed the pigment away.
        val blooms = ((rect.width() * rect.height()) / (9000 * dp * dp)).toInt().coerceIn(2, 14)
        val bloom = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until blooms) {
            val r = minOf(rect.width(), rect.height()) * (0.25f + rnd.nextFloat() * 0.4f)
            val x = rect.left + rnd.nextFloat() * rect.width()
            val y = rect.top + rnd.nextFloat() * rect.height()
            bloom.shader = RadialGradient(
                x, y, r, (0x38 shl 24) or 0xFFFDF5, 0x00FFFDF5, Shader.TileMode.CLAMP
            )
            c.drawCircle(x, y, r, bloom)
        }
        bloom.shader = grain
        bloom.alpha = 255
        c.drawRect(rect, bloom)
        c.restore()
    }

    /** A rounded rectangle whose outline wanders like a brush edge. */
    fun wobblyRect(rect: RectF, radius: Float, jitter: Float, rnd: Random): Path {
        val base = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        val measure = PathMeasure(base, true)
        val length = measure.length
        val n = (length / (16 * dp)).toInt().coerceAtLeast(12)
        val xs = FloatArray(n)
        val ys = FloatArray(n)
        val pos = FloatArray(2)
        val tan = FloatArray(2)
        for (i in 0 until n) {
            measure.getPosTan(length * i / n, pos, tan)
            val offset = (rnd.nextFloat() * 2 - 1) * jitter
            xs[i] = pos[0] + tan[1] * offset
            ys[i] = pos[1] - tan[0] * offset
        }
        val path = Path()
        path.moveTo((xs[n - 1] + xs[0]) / 2, (ys[n - 1] + ys[0]) / 2)
        for (i in 0 until n) {
            val j = (i + 1) % n
            path.quadTo(xs[i], ys[i], (xs[i] + xs[j]) / 2, (ys[i] + ys[j]) / 2)
        }
        path.close()
        return path
    }

    /** Tileable speckle texture imitating cold-pressed paper. */
    private fun makeGrain(rnd: Random): Bitmap {
        val size = (96 * dp).toInt().coerceAtLeast(64)
        val pixels = IntArray(size * size)
        for (i in pixels.indices) {
            val v = rnd.nextFloat()
            pixels[i] = when {
                v < 0.45f -> ((rnd.nextInt(16)) shl 24) or 0x6B5B45 // shadowed fibre
                v < 0.60f -> ((rnd.nextInt(26)) shl 24) or 0xFFFFFF // raised fibre
                else -> 0
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    companion object {
        const val PAPER = 0xFFFAF5E9.toInt()
        const val INK = 0xFF2F3A56.toInt() // Payne's grey
    }
}

/**
 * A watercolour wash as a view background. With [onPaper] the wash sits on an opaque patch of
 * paper, so whatever lies underneath does not shine through.
 */
class WashDrawable(
    private val dp: Float,
    private val rgb: Int,
    private val strength: Float,
    private val radiusDp: Float,
    private val onPaper: Boolean = false,
    private val seed: Int = 3,
) : Drawable() {

    private var bitmap: Bitmap? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    override fun onBoundsChange(bounds: Rect) {
        bitmap = null
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        val cached = bitmap ?: render(b.width(), b.height()).also { bitmap = it }
        canvas.drawBitmap(cached, b.left.toFloat(), b.top.toFloat(), paint)
    }

    private fun render(w: Int, h: Int): Bitmap {
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(result)
        val wc = Watercolor(dp)
        val rnd = Random(seed)
        val grain = wc.grainShader(rnd)
        // Leave room for the wobbling, bleeding edge.
        val rect = RectF(7 * dp, 7 * dp, w - 7 * dp, h - 7 * dp)
        val radius = minOf(radiusDp * dp, rect.height() / 2)
        if (onPaper) wc.wash(c, rect, radius, null, Watercolor.PAPER and 0xFFFFFF, 1.27f, grain, Random(seed))
        wc.wash(c, rect, radius, null, rgb, strength, grain, rnd)
        return result
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
