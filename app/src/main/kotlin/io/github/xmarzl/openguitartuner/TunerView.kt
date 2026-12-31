package io.github.xmarzl.openguitartuner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random

/**
 * The whole tuner screen, painted in a watercolour style: a top bar (tuning, reference pitch),
 * a vertical red–yellow–green–yellow–red strip with a position bar, and the string row.
 */
class TunerView(context: Context) : View(context) {

    var tuningName: String = ""
        set(value) { field = value; invalidate() }
    var stringLabels: List<String> = emptyList()
        set(value) { field = value; invalidate() }
    var referenceHz: Int = 440
        set(value) { field = value; invalidate() }
    var hint: String = ""
        set(value) { field = value; invalidate() }

    /** Small line at the very bottom: app version and update status. */
    var footer: String = ""
        set(value) { field = value; invalidate() }

    var onTuningClick: (() -> Unit)? = null
    var onHertzClick: (() -> Unit)? = null
    var onBodyClick: (() -> Unit)? = null
    var onFooterClick: (() -> Unit)? = null

    private val dp = resources.displayMetrics.density
    private val serif = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
    private val serifBold = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    private val serifItalic = Typeface.create(Typeface.SERIF, Typeface.ITALIC)

    private val labelTuning = context.getString(R.string.label_tuning)
    private val labelHertz = context.getString(R.string.label_hertz)
    private val labelHigh = context.getString(R.string.too_high)
    private val labelLow = context.getString(R.string.too_low)

    private var insetTop = 0f
    private var insetBottom = 0f

    private var background: Bitmap? = null
    private val leftChip = RectF()
    private val rightChip = RectF()
    private val strip = RectF()
    private var stringsY = 0f
    private var stringRadius = 0f

    private var frequency: Float? = null
    private var activeString = -1
    private var cents = 0f
    private var barPos = 0.5f
    private var barAlpha = 0f

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Shows a detected pitch, or clears the display when [hz] is null. */
    fun showPitch(hz: Float?, stringIndex: Int = -1, centsOff: Float = 0f) {
        frequency = hz
        activeString = stringIndex
        cents = centsOff
        invalidate()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val cutout = insets.displayCutout
        val top = cutout?.safeInsetTop?.toFloat() ?: 0f
        val bottom = cutout?.safeInsetBottom?.toFloat() ?: 0f
        if (top != insetTop || bottom != insetBottom) {
            insetTop = top
            insetBottom = bottom
            layoutAndPaintBackground()
        }
        return super.onApplyWindowInsets(insets)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        layoutAndPaintBackground()
    }

    private fun layoutAndPaintBackground() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        val top = insetTop + 14 * dp
        val chipH = 66 * dp
        leftChip.set(16 * dp, top, w / 2 - 7 * dp, top + chipH)
        rightChip.set(w / 2 + 7 * dp, top, w - 16 * dp, top + chipH)

        stringRadius = minOf(21 * dp, (w - 32 * dp) / 6 * 0.42f)
        stringsY = h - insetBottom - 40 * dp - stringRadius
        val stripW = minOf(w * 0.5f, 230 * dp)
        strip.set(
            (w - stripW) / 2, leftChip.bottom + 30 * dp,
            (w + stripW) / 2, stringsY - stringRadius - 62 * dp
        )

        background?.recycle()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        paintBackground(Canvas(bitmap), w, h)
        background = bitmap
        invalidate()
    }

    // ---------------------------------------------------------------- static watercolour layer

    private fun paintBackground(c: Canvas, w: Float, h: Float) {
        val rnd = Random(7)
        val grain = BitmapShader(makeGrain(rnd), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Paper with a few very pale stains.
        c.drawColor(PAPER)
        val stains = intArrayOf(0x7FA8C9, 0xE3A6A1, 0xEEC65A, 0x9CC5A1)
        for (i in 0 until 7) {
            val r = w * (0.25f + rnd.nextFloat() * 0.35f)
            val x = rnd.nextFloat() * w
            val y = rnd.nextFloat() * h
            val color = stains[i % stains.size]
            p.shader = RadialGradient(
                x, y, r, (0x16 shl 24) or color, color, Shader.TileMode.CLAMP
            )
            c.drawCircle(x, y, r, p)
        }
        p.shader = grain
        p.alpha = 255
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null

        // Top bar washes.
        wash(c, leftChip, 22 * dp, null, 0x7FA8C9, 0.62f, grain, rnd)
        wash(c, rightChip, 22 * dp, null, 0xB59AC6, 0.62f, grain, rnd)

        // The tuning strip: red – yellow – green – yellow – red.
        val gradient = LinearGradient(
            0f, strip.top, 0f, strip.bottom,
            intArrayOf(RED, RED, ORANGE, YELLOW, GREEN, GREEN, YELLOW, ORANGE, RED, RED),
            floatArrayOf(0f, 0.10f, 0.24f, 0.35f, 0.45f, 0.55f, 0.65f, 0.76f, 0.90f, 1f),
            Shader.TileMode.CLAMP
        )
        wash(c, strip, 30 * dp, gradient, 0, 0.82f, grain, rnd)

        // String dots.
        val slot = (w - 32 * dp) / 6
        val dot = RectF()
        for (i in 0 until 6) {
            val cx = 16 * dp + slot * (i + 0.5f)
            dot.set(cx - stringRadius, stringsY - stringRadius, cx + stringRadius, stringsY + stringRadius)
            wash(c, dot, stringRadius, null, 0xD9B77A, 0.5f, grain, rnd)
        }
    }

    /**
     * Paints one watercolour wash: two translucent, slightly different wobbly layers with soft
     * edges, a darker pigment rim, lighter water blooms and paper grain showing through.
     */
    private fun wash(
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
    private fun wobblyRect(rect: RectF, radius: Float, jitter: Float, rnd: Random): Path {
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

    // ---------------------------------------------------------------- dynamic layer

    override fun onDraw(canvas: Canvas) {
        val bg = background ?: return
        canvas.drawBitmap(bg, 0f, 0f, bitmapPaint)

        drawChip(canvas, leftChip, labelTuning, tuningName)
        drawChip(canvas, rightChip, labelHertz, "$referenceHz Hz")
        drawScale(canvas)
        val animating = drawBar(canvas)
        drawFrequency(canvas)
        drawStrings(canvas)

        if (hint.isNotEmpty() && frequency == null) {
            textPaint.typeface = serifItalic
            textPaint.textSize = 15 * dp
            textPaint.color = withAlpha(INK, 150)
            canvas.drawText(hint, width / 2f, strip.bottom + 44 * dp, textPaint)
        }
        if (footer.isNotEmpty()) {
            textPaint.typeface = serifItalic
            textPaint.textSize = 13 * dp
            textPaint.color = withAlpha(INK, 170)
            textPaint.isUnderlineText = true
            canvas.drawText(footer, width / 2f, height - insetBottom - 11 * dp, textPaint)
            textPaint.isUnderlineText = false
        }
        if (animating) postInvalidateOnAnimation()
    }

    private fun drawChip(c: Canvas, rect: RectF, label: String, value: String) {
        textPaint.typeface = serifItalic
        textPaint.textSize = 13 * dp
        textPaint.color = withAlpha(INK, 170)
        c.drawText(label, rect.centerX(), rect.top + 24 * dp, textPaint)

        textPaint.typeface = serifBold
        textPaint.textSize = 20 * dp
        textPaint.color = INK
        val maxWidth = rect.width() - 20 * dp
        val measured = textPaint.measureText(value)
        if (measured > maxWidth) textPaint.textSize *= maxWidth / measured
        c.drawText(value, rect.centerX(), rect.top + 50 * dp, textPaint)
    }

    /** Small tick marks and the sharp / flat captions beside the strip. */
    private fun drawScale(c: Canvas) {
        barPaint.strokeWidth = 1.3f * dp
        for (i in -4..4) {
            val y = strip.centerY() - i * strip.height() / 10
            val len = if (i == 0) 12 * dp else 7 * dp
            barPaint.color = withAlpha(INK, if (i == 0) 150 else 70)
            c.drawLine(strip.left - 12 * dp - len, y, strip.left - 12 * dp, y, barPaint)
            c.drawLine(strip.right + 12 * dp, y, strip.right + 12 * dp + len, y, barPaint)
        }
        textPaint.typeface = serifItalic
        textPaint.textSize = 13 * dp
        textPaint.color = withAlpha(INK, 140)
        c.drawText(labelHigh, width / 2f, strip.top - 9 * dp, textPaint)
        c.drawText(labelLow, width / 2f, strip.bottom + 18 * dp, textPaint)
    }

    /** The position bar; returns true while it is still moving or fading. */
    private fun drawBar(c: Canvas): Boolean {
        val active = frequency != null
        val target = if (active) (0.5f - cents / 100f).coerceIn(0.03f, 0.97f) else barPos
        val targetAlpha = if (active) 1f else 0f
        // Jump straight to the position when the bar reappears, glide otherwise.
        if (barAlpha < 0.02f) barPos = target else barPos += (target - barPos) * 0.22f
        barAlpha += (targetAlpha - barAlpha) * 0.18f

        if (barAlpha > 0.01f) {
            val y = strip.top + barPos * strip.height()
            val inTune = active && abs(cents) <= IN_TUNE_CENTS
            val color = if (inTune) INK_GREEN else INK
            val left = strip.left - 9 * dp
            val right = strip.right + 9 * dp
            // Two overlapping strokes give the bar a brushed, uneven density.
            barPaint.color = withAlpha(color, (150 * barAlpha).toInt())
            barPaint.strokeWidth = 9 * dp
            c.drawLine(left, y, right, y, barPaint)
            barPaint.color = withAlpha(color, (190 * barAlpha).toInt())
            barPaint.strokeWidth = 5 * dp
            c.drawLine(left + 5 * dp, y + 0.8f * dp, right - 3 * dp, y - 0.6f * dp, barPaint)
        }
        return abs(target - barPos) > 0.0005f || abs(targetAlpha - barAlpha) > 0.01f
    }

    /** The detected frequency, always sitting in the green zone. */
    private fun drawFrequency(c: Canvas) {
        val hz = frequency
        val text = if (hz != null) String.format(Locale.getDefault(), "%.1f", hz) else "–"
        val cx = strip.centerX()
        val size = strip.width() * 0.25f
        val baseline = strip.centerY() + size * 0.34f

        textPaint.typeface = serifBold
        textPaint.textSize = size
        // A light halo keeps the digits readable when the bar passes behind them.
        textPaint.style = Paint.Style.STROKE
        textPaint.strokeWidth = 5 * dp
        textPaint.strokeJoin = Paint.Join.ROUND
        textPaint.color = withAlpha(HALO, 215)
        c.drawText(text, cx, baseline, textPaint)
        textPaint.style = Paint.Style.FILL
        textPaint.color = INK
        c.drawText(text, cx, baseline, textPaint)

        textPaint.typeface = serifItalic
        textPaint.textSize = size * 0.32f
        textPaint.color = withAlpha(INK, 190)
        c.drawText("Hz", cx, baseline + size * 0.44f, textPaint)
    }

    private fun drawStrings(c: Canvas) {
        val slot = (width - 32 * dp) / 6
        for (i in stringLabels.indices.take(6)) {
            val cx = 16 * dp + slot * (i + 0.5f)
            val active = i == activeString && frequency != null
            if (active) {
                val inTune = abs(cents) <= IN_TUNE_CENTS
                fillPaint.color = withAlpha(if (inTune) INK_GREEN else INK, 70)
                c.drawCircle(cx, stringsY, stringRadius * 1.04f, fillPaint)
                c.drawCircle(cx + dp, stringsY - dp, stringRadius * 0.9f, fillPaint)
            }
            textPaint.typeface = if (active) serifBold else serif
            textPaint.textSize = stringRadius * 0.72f
            textPaint.color = withAlpha(INK, if (active) 255 else 190)
            c.drawText(stringLabels[i], cx, stringsY + stringRadius * 0.26f, textPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            when {
                event.y > stringsY + stringRadius + 2 * dp -> onFooterClick?.invoke()
                event.y > leftChip.bottom + 10 * dp -> onBodyClick?.invoke()
                event.x < width / 2f -> onTuningClick?.invoke()
                else -> onHertzClick?.invoke()
            }
            performClick()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun withAlpha(color: Int, alpha: Int) =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private companion object {
        const val IN_TUNE_CENTS = 5f

        // Watercolour palette.
        const val PAPER = 0xFFFAF5E9.toInt()
        const val HALO = 0xFFF4F7E6.toInt()
        const val INK = 0xFF2F3A56.toInt()       // Payne's grey
        const val INK_GREEN = 0xFF2E5E3E.toInt() // hooker's green, deep
        const val RED = 0xFFC9504C.toInt()       // alizarin
        const val ORANGE = 0xFFE08A4F.toInt()
        const val YELLOW = 0xFFEEC65A.toInt()    // gamboge
        const val GREEN = 0xFF7FB56A.toInt()     // sap green
    }
}
