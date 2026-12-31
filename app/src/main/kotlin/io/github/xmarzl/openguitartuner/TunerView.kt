package io.github.xmarzl.openguitartuner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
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
 * a full-screen red–yellow–green–yellow–red wash with a position bar, and the string row.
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
    private var numberSize = 0f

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
        // The colour scale fills the whole screen; this is the part the bar travels through.
        strip.set(0f, leftChip.bottom + 30 * dp, w, stringsY - stringRadius - 62 * dp)
        numberSize = minOf(w * 0.5f, 230 * dp) * 0.27f

        background?.recycle()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        paintBackground(Canvas(bitmap), w, h)
        background = bitmap
        invalidate()
    }

    // ---------------------------------------------------------------- static watercolour layer

    private fun paintBackground(c: Canvas, w: Float, h: Float) {
        val rnd = Random(7)
        val wc = Watercolor(dp)
        val grain = wc.grainShader(rnd)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // The whole screen is one wash: red – yellow – green – yellow – red. Outside the bar's
        // range the red simply continues behind the top bar and the strings.
        c.drawColor(Watercolor.PAPER)
        val gradient = LinearGradient(
            0f, strip.top, 0f, strip.bottom,
            intArrayOf(RED, RED, ORANGE, YELLOW, GREEN, GREEN, YELLOW, ORANGE, RED, RED),
            floatArrayOf(0f, 0.10f, 0.24f, 0.35f, 0.45f, 0.55f, 0.65f, 0.76f, 0.90f, 1f),
            Shader.TileMode.CLAMP
        )
        val bleed = 40 * dp // keeps the wash's wobbly edge off screen
        wc.wash(c, RectF(-bleed, -bleed, w + bleed, h + bleed), 0f, gradient, 0, 0.86f, grain, rnd)

        // Top bar: lighter patches, as if pigment had been lifted off with a wet brush.
        wc.wash(c, leftChip, 22 * dp, null, LIFT, 0.3f, grain, rnd)
        wc.wash(c, rightChip, 22 * dp, null, LIFT, 0.3f, grain, rnd)

        // String dots.
        val slot = (w - 32 * dp) / 6
        val dot = RectF()
        for (i in 0 until 6) {
            val cx = 16 * dp + slot * (i + 0.5f)
            dot.set(cx - stringRadius, stringsY - stringRadius, cx + stringRadius, stringsY + stringRadius)
            wc.wash(c, dot, stringRadius, null, LIFT, 0.3f, grain, rnd)
        }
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
            textPaint.color = withAlpha(INK, 190)
            canvas.drawText(hint, width / 2f, strip.bottom + 44 * dp, textPaint)
        }
        if (footer.isNotEmpty()) {
            textPaint.typeface = serifItalic
            textPaint.textSize = 13 * dp
            textPaint.color = withAlpha(INK, 200)
            textPaint.isUnderlineText = true
            val maxWidth = width - 24 * dp
            val measured = textPaint.measureText(footer)
            if (measured > maxWidth) textPaint.textSize *= maxWidth / measured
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
            val len = if (i == 0) 20 * dp else 11 * dp
            barPaint.color = withAlpha(INK, if (i == 0) 170 else 90)
            c.drawLine(0f, y, len, y, barPaint)
            c.drawLine(width - len, y, width.toFloat(), y, barPaint)
        }
        textPaint.typeface = serifItalic
        textPaint.textSize = 13 * dp
        textPaint.color = withAlpha(INK, 170)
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
            // Across the whole screen; the round ends stay off screen.
            val left = -12 * dp
            val right = width + 12 * dp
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
        val size = numberSize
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
        const val HALO = 0xFFF4F7E6.toInt()
        const val INK = Watercolor.INK
        const val INK_GREEN = 0xFF2E5E3E.toInt() // hooker's green, deep
        const val RED = 0xFFC9504C.toInt()       // alizarin
        const val ORANGE = 0xFFE08A4F.toInt()
        const val YELLOW = 0xFFEEC65A.toInt()    // gamboge
        const val GREEN = 0xFF7FB56A.toInt()     // sap green
        const val LIFT = 0xFFF6E3                // lifted pigment
    }
}
