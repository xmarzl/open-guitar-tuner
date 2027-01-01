package io.github.xmarzl.openguitartuner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * The whole tuner screen, painted in a watercolour style: a top bar (instrument, tuning,
 * reference pitch), a full-screen red–yellow–green–yellow–red wash with a position bar, and
 * the string row.
 */
class TunerView(context: Context) : View(context) {

    var instrumentName: String = ""
        set(value) { field = value; invalidate() }
    var tuningName: String = ""
        set(value) { field = value; invalidate() }
    var referenceHz: Int = 440
        set(value) { field = value; invalidate() }
    var stringLabels: List<String> = emptyList()
        set(value) { field = value; invalidate() }

    /** Number of string dots; they are part of the painted background. */
    var stringCount: Int = 6
        set(value) {
            if (field != value) {
                field = value
                layoutAndPaintBackground()
            }
        }

    /** The string the user pinned, or -1 when the closest string is picked automatically. */
    var lockedString: Int = -1
        set(value) { field = value; invalidate() }

    /** Shown while no note sounds. */
    var hint: String = ""
        set(value) { field = value; invalidate() }

    /** Always shown, in place of the hint. */
    var warning: String = ""
        set(value) { field = value; invalidate() }

    /** Small line at the very bottom: app version and update status. */
    var footer: String = ""
        set(value) { field = value; invalidate() }

    var onInstrumentClick: (() -> Unit)? = null
    var onTuningClick: (() -> Unit)? = null
    var onHertzClick: (() -> Unit)? = null
    var onStringClick: ((Int) -> Unit)? = null
    var onBodyClick: (() -> Unit)? = null
    var onFooterClick: (() -> Unit)? = null
    var onThemeClick: (() -> Unit)? = null

    private val dp = resources.displayMetrics.density
    private val serif = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
    private val serifBold = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    private val serifItalic = Typeface.create(Typeface.SERIF, Typeface.ITALIC)

    private val labelInstrument = context.getString(R.string.label_instrument)
    private val labelTuning = context.getString(R.string.label_tuning)
    private val labelHertz = context.getString(R.string.label_hertz)
    private val labelHigh = context.getString(R.string.too_high)
    private val labelLow = context.getString(R.string.too_low)

    private var insetTop = 0f
    private var insetBottom = 0f

    private var background: Bitmap? = null
    private val chips = Array(3) { RectF() }
    private val strip = RectF()
    private var stringsY = 0f
    private var stringRadius = 0f
    private var numberSize = 0f

    private var frequency: Float? = null
    private var activeString = -1
    private var cents = 0f
    private var barPos = 0.5f
    private var barAlpha = 0f

    /** Strings already in tune, with the time their circle started to be drawn. */
    private val tunedSince = HashMap<Int, Long>()
    private var circles: List<Path> = emptyList()
    private val circleMeasure = PathMeasure()
    private val circleSegment = Path()

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val palette: Palette get() = Palette.current

    /** Shows a detected pitch, or clears the display when [hz] is null. */
    fun showPitch(hz: Float?, stringIndex: Int = -1, centsOff: Float = 0f) {
        frequency = hz
        activeString = stringIndex
        cents = centsOff
        invalidate()
    }

    /** Circles a string as in tune (or removes the circle again). */
    fun setTuned(stringIndex: Int, tuned: Boolean) {
        if (tuned) {
            if (tunedSince.containsKey(stringIndex)) return
            tunedSince[stringIndex] = SystemClock.uptimeMillis()
        } else if (tunedSince.remove(stringIndex) == null) {
            return
        }
        invalidate()
    }

    fun clearTuned() {
        tunedSince.clear()
        invalidate()
    }

    /** Repaints everything after the palette changed. */
    fun repaint() = layoutAndPaintBackground()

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

    private fun slotWidth() = (width - 32 * dp) / stringCount

    private fun stringX(index: Int) = 16 * dp + slotWidth() * (index + 0.5f)

    private fun layoutAndPaintBackground() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        val top = insetTop + 14 * dp
        val gap = 8 * dp
        val chipW = (w - 24 * dp - 2 * gap) / 3
        for (i in chips.indices) {
            val left = 12 * dp + i * (chipW + gap)
            chips[i].set(left, top, left + chipW, top + 66 * dp)
        }

        stringRadius = minOf(21 * dp, slotWidth() * 0.4f)
        stringsY = h - insetBottom - 44 * dp - stringRadius
        // The colour scale fills the whole screen; this is the part the bar travels through.
        strip.set(0f, chips[0].bottom + 30 * dp, w, stringsY - stringRadius - 64 * dp)
        numberSize = minOf(w * 0.5f, 230 * dp) * 0.27f
        circles = List(stringCount) { scribbledCircle(stringX(it), stringsY, stringRadius, it) }

        background?.recycle()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        paintBackground(Canvas(bitmap), w, h)
        background = bitmap
        invalidate()
    }

    /** A quick pencil-like loop around a string: a little uneven, ends overlapping. */
    private fun scribbledCircle(cx: Float, cy: Float, radius: Float, seed: Int): Path {
        val rnd = Random(40 + seed)
        val start = rnd.nextFloat() * TWO_PI
        val phase = rnd.nextFloat() * TWO_PI
        val squash = 0.93f + rnd.nextFloat() * 0.1f
        val steps = 44
        val xs = FloatArray(steps + 1)
        val ys = FloatArray(steps + 1)
        for (k in 0..steps) {
            val t = k / steps.toFloat()
            val angle = start + t * TWO_PI * 1.13f
            // Wobbles, and drifts outwards so the overlapping end misses the start.
            val r = radius * (1.2f + 0.05f * sin(angle * 1.7f + phase) + 0.1f * t)
            xs[k] = cx + r * cos(angle) * 1.04f
            ys[k] = cy + r * sin(angle) * squash
        }
        val path = Path()
        path.moveTo(xs[0], ys[0])
        for (k in 1 until steps) {
            path.quadTo(xs[k], ys[k], (xs[k] + xs[k + 1]) / 2, (ys[k] + ys[k + 1]) / 2)
        }
        return path
    }

    // ---------------------------------------------------------------- static watercolour layer

    private fun paintBackground(c: Canvas, w: Float, h: Float) {
        val p = palette
        val rnd = Random(7)
        val wc = Watercolor(dp)
        val grain = wc.grainShader(rnd)

        // The whole screen is one wash: red – yellow – green – yellow – red. Outside the bar's
        // range the red simply continues behind the top bar and the strings.
        c.drawColor(p.paper)
        val gradient = LinearGradient(
            0f, strip.top, 0f, strip.bottom,
            intArrayOf(p.red, p.red, p.orange, p.yellow, p.green, p.green, p.yellow, p.orange, p.red, p.red),
            floatArrayOf(0f, 0.10f, 0.24f, 0.35f, 0.45f, 0.55f, 0.65f, 0.76f, 0.90f, 1f),
            Shader.TileMode.CLAMP
        )
        val bleed = 40 * dp // keeps the wash's wobbly edge off screen
        wc.wash(c, RectF(-bleed, -bleed, w + bleed, h + bleed), 0f, gradient, 0, p.washStrength, grain, rnd)

        for (chip in chips) wc.wash(c, chip, 22 * dp, null, p.patchRgb, p.patchStrength, grain, rnd)

        val dot = RectF()
        for (i in 0 until stringCount) {
            val cx = stringX(i)
            dot.set(cx - stringRadius, stringsY - stringRadius, cx + stringRadius, stringsY + stringRadius)
            wc.wash(c, dot, stringRadius, null, p.patchRgb, p.patchStrength, grain, rnd)
        }
    }

    // ---------------------------------------------------------------- dynamic layer

    override fun onDraw(canvas: Canvas) {
        val bg = background ?: return
        canvas.drawBitmap(bg, 0f, 0f, bitmapPaint)

        drawChip(canvas, chips[0], labelInstrument, instrumentName)
        drawChip(canvas, chips[1], labelTuning, tuningName)
        drawChip(canvas, chips[2], labelHertz, "$referenceHz Hz")
        drawScale(canvas)
        var animating = drawBar(canvas)
        drawFrequency(canvas)
        animating = drawStrings(canvas) || animating
        drawMessage(canvas)
        drawFooter(canvas)

        if (animating) postInvalidateOnAnimation()
    }

    private fun drawChip(c: Canvas, rect: RectF, label: String, value: String) {
        textPaint.typeface = serifItalic
        textPaint.textSize = 13 * dp
        textPaint.color = withAlpha(palette.ink, 180)
        c.drawText(label, rect.centerX(), rect.top + 24 * dp, textPaint)

        textPaint.typeface = serifBold
        textPaint.textSize = 19 * dp
        textPaint.color = palette.ink
        fitText(value, rect.width() - 18 * dp)
        c.drawText(value, rect.centerX(), rect.top + 50 * dp, textPaint)
    }

    /** Shrinks the current text size until [text] fits into [maxWidth]. */
    private fun fitText(text: String, maxWidth: Float) {
        val measured = textPaint.measureText(text)
        if (measured > maxWidth) textPaint.textSize *= maxWidth / measured
    }

    /** Small tick marks at the screen edges and the sharp / flat captions. */
    private fun drawScale(c: Canvas) {
        linePaint.strokeWidth = 1.3f * dp
        for (i in -4..4) {
            val y = strip.centerY() - i * strip.height() / 10
            val len = if (i == 0) 20 * dp else 11 * dp
            linePaint.color = withAlpha(palette.ink, if (i == 0) 170 else 90)
            c.drawLine(0f, y, len, y, linePaint)
            c.drawLine(width - len, y, width.toFloat(), y, linePaint)
        }
        textPaint.typeface = serifItalic
        textPaint.textSize = 13 * dp
        textPaint.color = withAlpha(palette.ink, 170)
        c.drawText(labelHigh, width / 2f, strip.top - 9 * dp, textPaint)
        c.drawText(labelLow, width / 2f, strip.bottom + 18 * dp, textPaint)
    }

    private fun inTune() = frequency != null && abs(cents) <= IN_TUNE_CENTS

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
            val color = if (inTune()) palette.inTune else palette.ink
            // Across the whole screen; the round ends stay off screen.
            val left = -12 * dp
            val right = width + 12 * dp
            // Two overlapping strokes give the bar a brushed, uneven density.
            linePaint.color = withAlpha(color, (150 * barAlpha).toInt())
            linePaint.strokeWidth = 9 * dp
            c.drawLine(left, y, right, y, linePaint)
            linePaint.color = withAlpha(color, (190 * barAlpha).toInt())
            linePaint.strokeWidth = 5 * dp
            c.drawLine(left + 5 * dp, y + 0.8f * dp, right - 3 * dp, y - 0.6f * dp, linePaint)
        }
        return abs(target - barPos) > 0.0005f || abs(targetAlpha - barAlpha) > 0.01f
    }

    /** The detected frequency and its distance in cents, always sitting in the green zone. */
    private fun drawFrequency(c: Canvas) {
        val hz = frequency
        val text = if (hz != null) String.format(Locale.getDefault(), "%.1f", hz) else "–"
        val cx = strip.centerX()
        val size = numberSize
        val baseline = strip.centerY() + size * 0.34f

        textPaint.typeface = serifBold
        textPaint.textSize = size
        drawHaloText(c, text, cx, baseline, 5 * dp)

        textPaint.typeface = serifItalic
        textPaint.textSize = size * 0.32f
        textPaint.color = withAlpha(palette.ink, 200)
        c.drawText("Hz", cx, baseline + size * 0.44f, textPaint)

        if (hz != null) {
            val rounded = cents.roundToInt()
            val sign = if (rounded > 0) "+" else if (rounded < 0) "−" else "±"
            textPaint.typeface = serifBold
            textPaint.textSize = size * 0.4f
            drawHaloText(c, "$sign${abs(rounded)} Cent", cx, baseline + size * 0.98f, 3.5f * dp)
        }
    }

    /** Text with a paper-coloured outline, readable on any part of the wash and over the bar. */
    private fun drawHaloText(c: Canvas, text: String, x: Float, y: Float, halo: Float) {
        textPaint.style = Paint.Style.STROKE
        textPaint.strokeWidth = halo
        textPaint.strokeJoin = Paint.Join.ROUND
        textPaint.color = withAlpha(palette.paper, 200)
        c.drawText(text, x, y, textPaint)
        textPaint.style = Paint.Style.FILL
        textPaint.color = palette.ink
        c.drawText(text, x, y, textPaint)
    }

    /** Labels, lock and "in tune" circles of the string row; true while a circle is being drawn. */
    private fun drawStrings(c: Canvas): Boolean {
        var animating = false
        val now = SystemClock.uptimeMillis()
        for (i in 0 until minOf(stringLabels.size, stringCount)) {
            val cx = stringX(i)
            val active = i == activeString && frequency != null
            val locked = i == lockedString

            if (locked) {
                // Pinned: a solid drop of ink with the note left blank in it.
                fillPaint.color = withAlpha(palette.ink, 225)
                c.drawCircle(cx, stringsY, stringRadius * 1.02f, fillPaint)
            } else if (active) {
                fillPaint.color = withAlpha(if (inTune()) palette.inTune else palette.ink, 70)
                c.drawCircle(cx, stringsY, stringRadius * 1.04f, fillPaint)
                c.drawCircle(cx + dp, stringsY - dp, stringRadius * 0.9f, fillPaint)
            }

            textPaint.typeface = if (active || locked) serifBold else serif
            textPaint.textSize = stringRadius * 0.72f
            val dimmed = lockedString >= 0 && !locked
            textPaint.color = when {
                locked -> palette.paper
                else -> withAlpha(palette.ink, if (active) 255 else if (dimmed) 110 else 200)
            }
            fitText(stringLabels[i], stringRadius * 1.7f)
            c.drawText(stringLabels[i], cx, stringsY + stringRadius * 0.26f, textPaint)

            val since = tunedSince[i] ?: continue
            val progress = ((now - since) / CIRCLE_MILLIS).coerceIn(0f, 1f)
            if (progress < 1f) animating = true
            circleMeasure.setPath(circles[i], false)
            circleSegment.rewind()
            circleMeasure.getSegment(0f, circleMeasure.length * progress, circleSegment, true)
            linePaint.color = withAlpha(palette.inTune, 235)
            linePaint.strokeWidth = 2.4f * dp
            c.drawPath(circleSegment, linePaint)
        }
        return animating
    }

    private fun drawMessage(c: Canvas) {
        val text = warning.ifEmpty { if (frequency == null) hint else "" }
        if (text.isEmpty()) return
        textPaint.typeface = if (warning.isNotEmpty()) serifBold else serifItalic
        textPaint.textSize = 15 * dp
        textPaint.color = withAlpha(palette.ink, if (warning.isNotEmpty()) 235 else 190)
        fitText(text, width - 28 * dp)
        c.drawText(text, width / 2f, strip.bottom + 44 * dp, textPaint)
    }

    private fun drawFooter(c: Canvas) {
        val baseline = height - insetBottom - 12 * dp
        if (footer.isNotEmpty()) {
            textPaint.typeface = serifItalic
            textPaint.textSize = 13 * dp
            textPaint.color = withAlpha(palette.ink, 200)
            textPaint.isUnderlineText = true
            fitText(footer, width - 112 * dp)
            c.drawText(footer, width / 2f, baseline, textPaint)
            textPaint.isUnderlineText = false
        }

        // Theme switch: a moon leads to the dark painting, a sun back to the light one.
        val cx = width - 30 * dp
        val cy = baseline - 5 * dp
        linePaint.color = withAlpha(palette.ink, 220)
        linePaint.strokeWidth = 1.7f * dp
        if (palette.dark) {
            c.drawCircle(cx, cy, 4.2f * dp, linePaint)
            for (k in 0 until 8) {
                val a = k * TWO_PI / 8
                c.drawLine(
                    cx + cos(a) * 6.6f * dp, cy + sin(a) * 6.6f * dp,
                    cx + cos(a) * 9 * dp, cy + sin(a) * 9 * dp, linePaint
                )
            }
        } else {
            val moon = Path()
            moon.addCircle(cx, cy, 7.5f * dp, Path.Direction.CW)
            val bite = Path()
            bite.addCircle(cx + 4.5f * dp, cy - 3 * dp, 6.5f * dp, Path.Direction.CW)
            moon.op(bite, Path.Op.DIFFERENCE)
            fillPaint.color = withAlpha(palette.ink, 220)
            c.drawPath(moon, fillPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            val x = event.x
            val y = event.y
            when {
                y < chips[0].bottom + 10 * dp -> when {
                    x < (chips[0].right + chips[1].left) / 2 -> onInstrumentClick?.invoke()
                    x < (chips[1].right + chips[2].left) / 2 -> onTuningClick?.invoke()
                    else -> onHertzClick?.invoke()
                }
                y > stringsY + stringRadius + 12 * dp ->
                    if (x > width - 60 * dp) onThemeClick?.invoke() else onFooterClick?.invoke()
                y > stringsY - stringRadius - 12 * dp -> {
                    val index = ((x - 16 * dp) / slotWidth()).toInt().coerceIn(0, stringCount - 1)
                    onStringClick?.invoke(index)
                }
                else -> onBodyClick?.invoke()
            }
            performClick()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun withAlpha(color: Int, alpha: Int) =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    companion object {
        const val IN_TUNE_CENTS = 5f
        private const val CIRCLE_MILLIS = 420f
        private const val TWO_PI = (2 * Math.PI).toFloat()
    }
}
