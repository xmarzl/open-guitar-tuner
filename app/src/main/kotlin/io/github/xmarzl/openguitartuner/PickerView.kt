package io.github.xmarzl.openguitartuner

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * A full-screen pop-up in the app's watercolour style: a washed panel with a title and a
 * scrolling list of choices. Tapping a choice picks it, tapping outside closes the pop-up.
 */
class PickerView(
    context: Context,
    title: String,
    items: List<Item>,
    selected: Int,
    fadeIn: Boolean = true,
    private val onPick: (Int) -> Unit,
) : FrameLayout(context) {

    /** One choice: a [name] and an optional smaller [detail] line. */
    class Item(val name: String, val detail: String? = null)

    private val dp = resources.displayMetrics.density
    private val palette = Palette.current

    init {
        // Dim the tuner so the panel stands out.
        setBackgroundColor(palette.veil)
        setOnClickListener { dismiss() }

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = WashDrawable(dp, palette.panelRgb, 0.5f, 30f, onPaper = true)
            setPadding(px(22), px(24), px(22), px(26))
            isClickable = true // taps on the panel must not close it
        }

        panel.addView(TextView(context).apply {
            text = title
            typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
            textSize = 17f
            setTextColor(withAlpha(palette.ink, 190))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, px(12))
        })

        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var selectedRow: View? = null
        items.forEachIndexed { index, item ->
            val row = row(item, index == selected)
            row.setOnClickListener {
                onPick(index)
                dismiss()
            }
            if (index == selected) selectedRow = row
            list.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(px(28))
            addView(list, ViewGroup.LayoutParams(MATCH, WRAP))
        }
        panel.addView(scroll, LinearLayout.LayoutParams(MATCH, WRAP))

        val params = LayoutParams(MATCH, WRAP, Gravity.CENTER)
        params.setMargins(px(22), px(70), px(22), px(70))
        addView(panel, params)

        // Start with the current choice in the middle of the list.
        selectedRow?.let { row ->
            scroll.addOnLayoutChangeListener(object : OnLayoutChangeListener {
                override fun onLayoutChange(
                    v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int,
                ) {
                    scroll.removeOnLayoutChangeListener(this)
                    scroll.scrollTo(0, row.top - (scroll.height - row.height) / 2)
                }
            })
        }

        if (fadeIn) {
            alpha = 0f
            animate().alpha(1f).setDuration(160).start()
        }
    }

    private fun row(item: Item, isSelected: Boolean): TextView = TextView(context).apply {
        val label = SpannableString(if (item.detail != null) item.name + "\n" + item.detail else item.name)
        val nameEnd = item.name.length
        if (isSelected) label.setSpan(StyleSpan(Typeface.BOLD), 0, nameEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (item.detail != null) {
            label.setSpan(RelativeSizeSpan(0.72f), nameEnd, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            label.setSpan(
                ForegroundColorSpan(withAlpha(palette.ink, 150)), nameEnd, label.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        text = label
        typeface = Typeface.SERIF
        textSize = 19f
        setTextColor(palette.ink)
        gravity = Gravity.CENTER
        setPadding(px(12), px(13), px(12), px(13))
        if (isSelected) background = WashDrawable(dp, palette.selectedRgb, 0.75f, 26f, seed = 11)
    }

    fun dismiss() {
        (parent as? ViewGroup)?.removeView(this)
    }

    private fun px(value: Int) = (value * dp).toInt()

    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
