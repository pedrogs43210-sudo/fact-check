package com.factcheck.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/** Small helpers so every screen and overlay is built in code with one consistent look. */
object Ui {
    const val INK = 0xFF1F1F1F.toInt()
    const val MUTED = 0xFF5F6368.toInt()
    const val CARD = 0xFFFFFFFF.toInt()
    const val SHEET = 0xFFF3F5F8.toInt()
    const val ACCENT = 0xFF0B57D0.toInt()
    const val ACCENT_SOFT = 0xFFDCE7FB.toInt()
    const val LINE = 0xFFDADCE0.toInt()

    const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    fun dp(ctx: Context, v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    fun rounded(color: Int, radiusPx: Float, strokeColor: Int? = null, strokePx: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusPx
            if (strokeColor != null) setStroke(strokePx, strokeColor)
        }

    fun text(
        ctx: Context,
        s: CharSequence,
        sizeSp: Float = 15f,
        color: Int = INK,
        bold: Boolean = false
    ): TextView = TextView(ctx).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    fun button(ctx: Context, label: String, primary: Boolean = false, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            val v = dp(ctx, 9)
            val h = dp(ctx, 16)
            setPadding(h, v, h, v)
            val radius = dp(ctx, 20).toFloat()
            if (primary) {
                setTextColor(Color.WHITE)
                background = rounded(ACCENT, radius)
            } else {
                setTextColor(ACCENT)
                background = rounded(Color.WHITE, radius, LINE, dp(ctx, 1))
            }
            isClickable = true
            setOnClickListener { onClick() }
        }

    fun vertical(ctx: Context): LinearLayout = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

    fun horizontal(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun lp(w: Int, h: Int, top: Int = 0, end: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h).apply {
            topMargin = top
            marginEnd = end
        }
}

/** A vertical LinearLayout that never grows taller than [maxH] pixels (used for the bottom sheet). */
class MaxHeightLayout(ctx: Context, private val maxH: Int) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(heightMeasureSpec)
        val size = MeasureSpec.getSize(heightMeasureSpec)
        val limit = if (mode == MeasureSpec.UNSPECIFIED) maxH else minOf(size, maxH)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST))
    }
}
