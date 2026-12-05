package com.jellyarr.app.acquire

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import com.jellyarr.app.AppTheme
import com.jellyarr.app.I18n
import com.jellyarr.app.UiKit
import com.termux.R
import java.util.concurrent.Executors

/** Settings page for the addons the acquisition flow uses, the preferred quality and the subtitle languages. */
class AddonSettingsView(private val act: Activity) {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val root = UiKit.column(act)

    val view: View get() = root

    init {
        render()
    }

    private fun dp(v: Float) = UiKit.dp(act, v)
    private fun tr(s: String) = I18n.tr(s)

    private fun render() {
        root.removeAllViews()
        root.addView(section(AddonRole.CATALOG, "Catalog addons",
            "Where Discover lists and searches titles. Cinemeta is the default; remove it or add others beside it.", "catalog"))
        root.addView(section(AddonRole.STREAM, "Stream addons",
            "Where torrent sources come from. Empty by default: paste the link of an addon you trust.", "stream"))
        root.addView(section(AddonRole.SUBTITLE, "Subtitle addons",
            "Where subtitles are fetched after a title reaches the library. Empty by default.", "subtitles"))
        root.addView(qualityCard())
        root.addView(languagesCard())
    }

    private fun section(role: AddonRole, title: String, hint: String, resource: String): View {
        val card = UiKit.card(act)
        card.addView(UiKit.subtitle(act, tr(title)))
        val h = UiKit.caption(act, tr(hint))
        h.setPadding(0, dp(2f), 0, dp(8f))
        card.addView(h)
        val items = AddonStore.list(act, role)
        if (items.isEmpty()) card.addView(UiKit.caption(act, tr("None added")).apply { setPadding(0, dp(4f), 0, dp(8f)) })
        for (base in items) card.addView(addonRow(role, base))
        val input = UiKit.input(act, tr("Addon link (manifest.json)"))
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        input.textDirection = View.TEXT_DIRECTION_LTR
        card.addView(input, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6f) })
        val status = UiKit.caption(act, "")
        status.setPadding(0, dp(6f), 0, 0)
        val add = UiKit.tonal(act, tr("Add addon")) {}
        add.setOnClickListener {
            val base = AddonUrl.normalize(input.text.toString())
            if (base == null) {
                status.text = tr("That is not a valid link.")
                status.setTextColor(AppTheme.danger())
                return@setOnClickListener
            }
            add.isEnabled = false
            status.text = tr("Checking the addon…")
            status.setTextColor(AppTheme.textSecondary())
            io.execute {
                val m = StremioAddonClient.manifest(base)
                main.post {
                    add.isEnabled = true
                    when {
                        m == null -> {
                            status.text = tr("The addon did not answer. Check the link.")
                            status.setTextColor(AppTheme.danger())
                        }
                        resource !in m.resources -> {
                            status.text = tr("This addon does not offer this kind of data.")
                            status.setTextColor(AppTheme.danger())
                        }
                        else -> {
                            AddonStore.add(act, role, base)
                            Toast.makeText(act, tr("Addon added"), Toast.LENGTH_SHORT).show()
                            render()
                        }
                    }
                }
            }
        }
        card.addView(status)
        card.addView(add, LinearLayout.LayoutParams(-1, dp(48f)).apply { topMargin = dp(6f) })
        return card
    }

    private fun addonRow(role: AddonRole, base: String): View {
        val row = UiKit.row(act)
        row.minimumHeight = dp(48f)
        val name = UiKit.mono(act, AddonUrl.label(base))
        name.maxLines = 1
        name.ellipsize = android.text.TextUtils.TruncateAt.END
        name.textDirection = View.TEXT_DIRECTION_LTR
        row.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
        val rm = ImageView(act)
        rm.setImageResource(R.drawable.ic_close)
        rm.setColorFilter(AppTheme.textSecondary())
        rm.scaleType = ImageView.ScaleType.CENTER
        rm.contentDescription = tr("Remove")
        ViewCompat.setTooltipText(rm, tr("Remove"))
        rm.setOnClickListener {
            AddonStore.remove(act, role, base)
            render()
        }
        row.addView(rm, LinearLayout.LayoutParams(dp(48f), dp(48f)))
        return row
    }

    private fun qualityCard(): View {
        val card = UiKit.card(act)
        card.addView(UiKit.subtitle(act, tr("Preferred quality")))
        val h = UiKit.caption(act, tr("The best source up to this resolution is chosen."))
        h.setPadding(0, dp(2f), 0, dp(8f))
        card.addView(h)
        val chips = UiKit.row(act)
        val current = AddonStore.preference(act).maxResolution
        val views = ArrayList<Pair<Int, TextView>>()
        for (res in listOf(480, 720, 1080, 2160)) {
            val c = UiKit.chip(act, if (res == 2160) "4K" else "${res}p", res == current)
            c.setOnClickListener {
                AddonStore.setMaxResolution(act, res)
                views.forEach { (r, v) -> UiKit.styleChip(act, v, r == res) }
            }
            views.add(res to c)
            chips.addView(c, UiKit.chipLp(act))
        }
        card.addView(UiKit.chipScroller(act, chips))
        return card
    }

    private fun languagesCard(): View {
        val card = UiKit.card(act)
        card.addView(UiKit.subtitle(act, tr("Subtitle languages")))
        val h = UiKit.caption(act, tr("One subtitle per language is saved next to each video."))
        h.setPadding(0, dp(2f), 0, dp(8f))
        card.addView(h)
        val chips = UiKit.row(act)
        val chosen = AddonStore.subtitleLanguages(act).toMutableList()
        for ((code, label) in LANGUAGES) {
            val c = UiKit.chip(act, tr(label), code in chosen)
            c.setOnClickListener {
                if (code in chosen) chosen.remove(code) else chosen.add(code)
                AddonStore.setSubtitleLanguages(act, chosen)
                UiKit.styleChip(act, c, code in chosen)
            }
            chips.addView(c, UiKit.chipLp(act))
        }
        card.addView(UiKit.chipScroller(act, chips))
        return card
    }

    companion object {
        private val LANGUAGES = listOf(
            "ara" to "Arabic", "eng" to "English", "fre" to "French", "spa" to "Spanish", "tur" to "Turkish",
            "per" to "Persian", "ger" to "German", "por" to "Portuguese", "ita" to "Italian", "rus" to "Russian",
        )
    }
}
