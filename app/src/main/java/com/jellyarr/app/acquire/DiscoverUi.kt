package com.jellyarr.app.acquire

import android.app.Activity
import android.content.Context
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.jellyarr.app.AppTheme
import com.jellyarr.app.I18n
import com.jellyarr.app.UiKit
import com.termux.R
import java.util.Locale

/** Small view builders the Discover screens share. Colours come from [AppTheme], controls from [UiKit]. */
object DiscoverUi {

    fun tr(s: String): String = I18n.tr(s)

    /** Translates a template first ("Season {0}"), then fills it, so the Arabic template is used. */
    fun trf(t: String, vararg a: Any): String {
        var s = I18n.tr(t)
        a.forEachIndexed { i, v -> s = s.replace("{$i}", v.toString()) }
        return s
    }

    fun dp(c: Context, v: Float) = UiKit.dp(c, v)

    fun isRtl(c: Context) = c.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL

    fun rounded(v: View, radiusDp: Float) {
        val r = dp(v.context, radiusDp).toFloat()
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, r)
        }
        v.clipToOutline = true
    }

    /** A 48dp icon-only button with its accessible name and tooltip. */
    fun iconButton(c: Context, icon: Int, desc: String, tint: Int = AppTheme.text(), filled: Boolean = false, onClick: () -> Unit): ImageView {
        val b = ImageView(c)
        b.setImageResource(icon)
        b.setColorFilter(if (filled) AppTheme.onAccentContainer() else tint)
        b.scaleType = ImageView.ScaleType.CENTER
        b.contentDescription = tr(desc)
        ViewCompat.setTooltipText(b, tr(desc))
        b.background = if (filled) UiKit.pressable(c, AppTheme.accentContainer(), 0, UiKit.R_PILL) else UiKit.rowRipple(c)
        b.isClickable = true
        b.isFocusable = true
        b.setOnClickListener { onClick() }
        b.layoutParams = LinearLayout.LayoutParams(dp(c, 48f), dp(c, 48f))
        return b
    }

    /** Back arrow that points the right way in RTL. */
    fun backButton(c: Context, onClick: () -> Unit): ImageView =
        iconButton(c, R.drawable.ic_back, "Back", onClick = onClick).apply { if (isRtl(c)) scaleX = -1f }

    /** A round translucent button over images (backdrops). */
    fun overlayButton(c: Context, icon: Int, desc: String, onClick: () -> Unit): ImageView {
        val b = iconButton(c, icon, desc, android.graphics.Color.WHITE, onClick = onClick)
        b.background = UiKit.shape(c, 0x66000000, 0, UiKit.R_PILL)
        if (icon == R.drawable.ic_back && isRtl(c)) b.scaleX = -1f
        return b
    }

    fun icon(c: Context, res: Int, tint: Int, sizeDp: Float = 18f): ImageView {
        val i = ImageView(c)
        i.setImageResource(res)
        i.setColorFilter(tint)
        i.layoutParams = LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp))
        return i
    }

    /** Small pill with an icon and text: rating, size, seeders, quality. */
    fun pill(c: Context, text: String, fg: Int, bg: Int, iconRes: Int = 0): LinearLayout {
        val p = UiKit.row(c)
        p.setPadding(dp(c, 8f), dp(c, 3f), dp(c, 9f), dp(c, 3f))
        p.background = UiKit.shape(c, bg, 0, UiKit.R_PILL)
        if (iconRes != 0) {
            p.addView(icon(c, iconRes, fg, 13f))
            p.addView(View(c), LinearLayout.LayoutParams(dp(c, 4f), 1))
        }
        p.addView(UiKit.text(c, text, 11.5f, fg, UiKit.MEDIUM))
        return p
    }

    fun stateIcon(s: TitleState): Int = when (s) {
        TitleState.IN_LIBRARY -> R.drawable.ic_check
        TitleState.DOWNLOADING -> R.drawable.ic_download
        TitleState.REQUESTED -> R.drawable.ic_schedule
        TitleState.FAILED -> R.drawable.ic_error
        TitleState.NONE -> 0
    }

    fun stateColor(s: TitleState): Int = when (s) {
        TitleState.IN_LIBRARY -> AppTheme.success()
        TitleState.FAILED -> AppTheme.danger()
        TitleState.REQUESTED -> AppTheme.warning()
        else -> AppTheme.accent()
    }

    fun stateText(s: TitleState): String = tr(when (s) {
        TitleState.IN_LIBRARY -> "In your library"
        TitleState.DOWNLOADING -> "Downloading"
        TitleState.REQUESTED -> "Requested"
        TitleState.FAILED -> "Failed"
        TitleState.NONE -> ""
    })

    /** Round state mark for poster corners; the meaning is in its description, the colour is only a hint. */
    fun stateMark(c: Context, s: TitleState): View {
        val i = ImageView(c)
        i.setImageResource(stateIcon(s))
        i.setColorFilter(android.graphics.Color.WHITE)
        i.scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = dp(c, 4f)
        i.setPadding(pad, pad, pad, pad)
        i.background = UiKit.shape(c, stateColor(s), 0, UiKit.R_PILL)
        i.contentDescription = stateText(s)
        return i
    }

    fun poster(c: Context, url: String?, widthPx: Int): ImageView {
        val img = ImageView(c)
        img.scaleType = ImageView.ScaleType.CENTER_CROP
        img.setBackgroundColor(AppTheme.inner())
        img.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        rounded(img, 12f)
        PosterLoader.load(img, url, widthPx.coerceAtLeast(dp(c, 110f)))
        return img
    }

    /**
     * A poster with its name and year, the title's state in a corner and the rating at the bottom. [widthPx] 0 fills
     * the parent's width (grids).
     */
    fun posterCard(c: Context, m: MetaPreview, state: TitleState, widthPx: Int, onClick: () -> Unit): View {
        val col = UiKit.column(c)
        col.isClickable = true
        col.isFocusable = true
        col.background = UiKit.rowRipple(c)
        val desc = StringBuilder(m.name)
        if (m.year > 0) desc.append(", ").append(m.year)
        if (state != TitleState.NONE) desc.append(", ").append(stateText(state))
        col.contentDescription = desc
        val frame = RatioFrame(c, 1.5f)
        frame.addView(poster(c, m.poster, if (widthPx > 0) widthPx else dp(c, 120f)), FrameLayout.LayoutParams(-1, -1))
        if (state != TitleState.NONE) {
            val mark = stateMark(c, state)
            val s = dp(c, 24f)
            frame.addView(mark, FrameLayout.LayoutParams(s, s, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(c, 6f), dp(c, 6f), 0) })
        }
        m.rating?.let { r ->
            val p = pill(c, r, android.graphics.Color.WHITE, 0x99000000.toInt(), R.drawable.ic_star)
            frame.addView(p, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(c, 6f), 0, 0, dp(c, 6f)) })
        }
        col.addView(frame, LinearLayout.LayoutParams(if (widthPx > 0) widthPx else ViewGroup.LayoutParams.MATCH_PARENT, -2))
        val name = UiKit.text(c, m.name, 12.5f, AppTheme.text(), UiKit.MEDIUM)
        name.maxLines = 2
        name.ellipsize = TextUtils.TruncateAt.END
        name.setPadding(dp(c, 2f), dp(c, 6f), dp(c, 2f), 0)
        name.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        col.addView(name)
        if (m.year > 0) {
            val y = UiKit.caption(c, m.year.toString())
            y.setTextColor(AppTheme.textMuted())
            y.setPadding(dp(c, 2f), 0, dp(c, 2f), dp(c, 4f))
            y.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            col.addView(y)
        }
        col.setOnClickListener { onClick() }
        return col
    }

    /** Row heading with an optional "See all" chevron (the whole heading is the touch target). */
    fun sectionHeader(c: Context, title: String, iconRes: Int = 0, onMore: (() -> Unit)? = null): View {
        val r = UiKit.row(c)
        r.minimumHeight = dp(c, 48f)
        r.setPadding(dp(c, 16f), dp(c, 8f), dp(c, 8f), 0)
        if (iconRes != 0) {
            r.addView(icon(c, iconRes, AppTheme.accent(), 18f))
            r.addView(View(c), LinearLayout.LayoutParams(dp(c, 8f), 1))
        }
        val t = UiKit.subtitle(c, title)
        t.maxLines = 1
        t.ellipsize = TextUtils.TruncateAt.END
        ViewCompat.setAccessibilityHeading(t, true)
        r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        if (onMore != null) {
            val more = UiKit.text(c, tr("See all"), 12.5f, AppTheme.accent(), UiKit.MEDIUM)
            r.addView(more)
            val chev = icon(c, R.drawable.ic_chevron_end, AppTheme.accent(), 20f)
            r.addView(chev)
            r.isClickable = true
            r.isFocusable = true
            r.background = UiKit.rowRipple(c)
            r.contentDescription = title + ", " + tr("See all")
            r.setOnClickListener { onMore() }
        }
        return r
    }

    /** Backdrop image: the small copy first, the full one over it when it arrives. */
    fun backdrop(c: Context, small: String?, full: String?): FrameLayout {
        val f = FrameLayout(c)
        f.setBackgroundColor(AppTheme.inner())
        val w = c.resources.displayMetrics.widthPixels
        for (url in listOf(small, full).distinct()) {
            if (url == null) continue
            val img = ImageView(c)
            img.scaleType = ImageView.ScaleType.CENTER_CROP
            img.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            PosterLoader.load(img, url, if (url == small) w / 2 else w)
            f.addView(img, FrameLayout.LayoutParams(-1, -1))
        }
        return f
    }

    /** Dark fade at the bottom of an image, so white text on it stays readable. */
    fun scrim(c: Context, toColor: Int = 0xE6000000.toInt()): View {
        val v = View(c)
        v.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0x22000000, toColor))
        return v
    }

    fun sheet(act: Activity, content: View): BottomSheetDialog {
        val d = BottomSheetDialog(act)
        val wrap = UiKit.column(act)
        val bg = GradientDrawable()
        bg.setColor(AppTheme.card())
        val r = dp(act, 24f).toFloat()
        bg.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        wrap.background = bg
        val handle = View(act)
        handle.background = UiKit.shape(act, AppTheme.outlineStrong(), 0, UiKit.R_PILL)
        wrap.addView(handle, LinearLayout.LayoutParams(dp(act, 36f), dp(act, 4f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(act, 10f); bottomMargin = dp(act, 6f)
        })
        val scroll = android.widget.ScrollView(act)
        scroll.addView(content)
        wrap.addView(scroll)
        d.setContentView(wrap)
        d.setOnShowListener {
            (wrap.parent as? View)?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            d.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            d.behavior.skipCollapsed = true
        }
        return d
    }

    fun size(bytes: Long): String {
        if (bytes <= 0) return ""
        val gb = bytes / 1_073_741_824.0
        return if (gb >= 1) String.format(Locale.US, "%.1f GB", gb) else String.format(Locale.US, "%d MB", bytes / 1_048_576)
    }

    /** Columns for a poster grid: posters about 120dp wide, never fewer than three. */
    fun gridColumns(c: Context): Int {
        val wDp = c.resources.displayMetrics.widthPixels / c.resources.displayMetrics.density
        return (wDp / 124f).toInt().coerceIn(3, 8)
    }

    /** Lays posters out in rows of [cols], appended to [into]. */
    fun addGrid(c: Context, into: LinearLayout, cards: List<View>, cols: Int) {
        cards.chunked(cols).forEach { rowCards ->
            val r = UiKit.row(c)
            r.gravity = Gravity.TOP
            r.setPadding(dp(c, 16f), dp(c, 10f), dp(c, 16f), 0)
            for (i in 0 until cols) {
                val cell = FrameLayout(c)
                rowCards.getOrNull(i)?.let { cell.addView(it, FrameLayout.LayoutParams(-1, -2)) }
                r.addView(cell, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(c, 10f) })
            }
            into.addView(r)
        }
    }

    /** True when the system asks for less motion. */
    fun reducedMotion(c: Context): Boolean = try {
        android.provider.Settings.Global.getFloat(c.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    } catch (_: Throwable) { false }

    fun titleLabel(m: MetaPreview): String = if (m.year > 0) "${m.name} (${m.year})" else m.name

    fun typeText(type: String): String = tr(if (type == "movie") "Movie" else "Series")

    /** A text view that wraps a long line and keeps addresses LTR. */
    fun para(c: Context, s: String, color: Int = AppTheme.textSecondary()): TextView {
        val t = UiKit.body(c, s)
        t.setTextColor(color)
        t.setLineSpacing(0f, 1.15f)
        return t
    }
}

/** A frame whose height follows its width ([ratio] = height / width): posters and backdrops. */
class RatioFrame(c: Context, private val ratio: Float) : FrameLayout(c) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec((w * ratio).toInt(), MeasureSpec.EXACTLY))
    }
}
