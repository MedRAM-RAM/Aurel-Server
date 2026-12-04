package com.aurel.server.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Aurel palette: cyan accent on dark surfaces (from the Aurel logo). */
object Palette {
    const val BG = 0xFF0B1220.toInt()
    const val SURFACE = 0xFF141E2E.toInt()
    const val SURFACE_HI = 0xFF1D2A40.toInt()
    const val ACCENT = 0xFF38B2DC.toInt()
    const val ON_ACCENT = 0xFF06222C.toInt()
    const val TEXT = 0xFFE8EEF5.toInt()
    const val MUTED = 0xFF8FA3B8.toInt()
    const val OK = 0xFF3DD68C.toInt()
    const val WARN = 0xFFF5B642.toInt()
    const val ERR = 0xFFFF6B6B.toInt()
}

class Ui(private val ctx: Context) {
    private val density = ctx.resources.displayMetrics.density
    fun dp(v: Int) = (v * density).toInt()

    fun shape(color: Int, radiusDp: Int, strokeColor: Int? = null): GradientDrawable = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radiusDp).toFloat()
        if (strokeColor != null) setStroke(dp(1), strokeColor)
    }

    fun text(value: String, sizeSp: Float = 14f, color: Int = Palette.TEXT, bold: Boolean = false, mono: Boolean = false) =
        TextView(ctx).apply {
            text = value; textSize = sizeSp; setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            if (mono) typeface = Typeface.MONOSPACE
        }

    fun vertical(pad: Int = 0) = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(pad), dp(pad), dp(pad), dp(pad)) }

    fun horizontal(gravity: Int = Gravity.CENTER_VERTICAL) = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; this.gravity = gravity }

    fun card(): LinearLayout = vertical(16).apply {
        background = shape(Palette.SURFACE, 16, 0xFF22324A.toInt())
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
    }

    fun chip(label: String, color: Int) = TextView(ctx).apply {
        text = label; textSize = 12f; setTextColor(color); setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(10), dp(4), dp(10), dp(4))
        background = shape(Color.argb(40, Color.red(color), Color.green(color), Color.blue(color)), 12)
    }

    fun button(label: String, primary: Boolean, onClick: () -> Unit) = Button(ctx).apply {
        text = label; isAllCaps = false; textSize = 14f
        setTextColor(if (primary) Palette.ON_ACCENT else Palette.TEXT)
        background = shape(if (primary) Palette.ACCENT else Palette.SURFACE_HI, 12)
        stateListAnimator = null
        minHeight = dp(44); minimumHeight = dp(44)
        setPadding(dp(16), 0, dp(16), 0)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply { rightMargin = dp(8) }
    }

    fun badge(letter: String, color: Int) = TextView(ctx).apply {
        text = letter; textSize = 18f; gravity = Gravity.CENTER; setTextColor(color); setTypeface(typeface, Typeface.BOLD)
        background = shape(Color.argb(38, Color.red(color), Color.green(color), Color.blue(color)), 14)
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(12) }
    }

    fun spacer(h: Int) = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }
}
