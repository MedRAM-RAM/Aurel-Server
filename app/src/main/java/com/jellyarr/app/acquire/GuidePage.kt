package com.jellyarr.app.acquire

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import com.jellyarr.app.AppTheme
import com.jellyarr.app.UiKit
import com.jellyarr.app.acquire.DiscoverUi.dp
import com.jellyarr.app.acquire.DiscoverUi.tr
import com.jellyarr.app.acquire.DiscoverUi.trf
import com.termux.R

/** How Discover works, step by step, with what is set up and what is missing. */
class GuidePage(private val d: DiscoverView) : DiscoverView.Page(UiKit.column(d.activity)) {
    private val act = d.activity
    private val checks = UiKit.column(act)

    init {
        val col = view as LinearLayout
        val top = UiKit.row(act)
        top.setPadding(dp(act, 4f), dp(act, 4f), dp(act, 16f), 0)
        top.addView(DiscoverUi.backButton(act) { d.pop() })
        val h = UiKit.title(act, tr("How it works"))
        androidx.core.view.ViewCompat.setAccessibilityHeading(h, true)
        top.addView(h, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(top)

        val body = UiKit.column(act)
        body.setPadding(dp(act, 16f), dp(act, 4f), dp(act, 16f), dp(act, 120f))
        body.addView(DiscoverUi.para(act, tr("From a title you like to a file in your Jellyfin library, without leaving this phone.")).apply { setPadding(dp(act, 2f), 0, 0, dp(act, 12f)) })

        body.addView(UiKit.overline(act, tr("Ready to download?")).apply { setPadding(dp(act, 2f), dp(act, 4f), 0, dp(act, 8f)) })
        body.addView(checks)

        body.addView(UiKit.overline(act, tr("The five steps")).apply { setPadding(dp(act, 2f), dp(act, 16f), 0, dp(act, 8f)) })
        val steps = listOf(
            Triple(R.drawable.ic_search, "1. Find", "Browse the rows, open See all for the full list, filter by genre, or search by name. The marks on posters show what you already asked for or have."),
            Triple(R.drawable.ic_add, "2. Choose", "A movie: tap Download. A series: tick episodes, a whole season, or a quick choice such as All released. Turn on Follow to get each new episode when it is released."),
            Triple(R.drawable.ic_extension, "3. Source", "Aurel asks your stream addons for torrents and takes the best quality up to your limit with the most seeders. Or open Pick a release to choose one yourself, also from the public indexes."),
            Triple(R.drawable.ic_download, "4. Download", "Transmission downloads only the files needed (one episode out of a season pack, for example). Follow every request in Requests."),
            Triple(R.drawable.ic_library, "5. Library", "Files are copied into Movies or TV with clean names, subtitles come from your subtitle addons, the torrent is removed as set in Settings > Automation, and Jellyfin scans. Then it is ready to watch."),
        )
        for ((icon, title, text) in steps) body.addView(step(icon, tr(title), tr(text)))

        body.addView(UiKit.overline(act, tr("What the marks mean")).apply { setPadding(dp(act, 2f), dp(act, 16f), 0, dp(act, 8f)) })
        val legend = UiKit.card(act)
        for (s in listOf(TitleState.REQUESTED, TitleState.DOWNLOADING, TitleState.IN_LIBRARY, TitleState.FAILED)) {
            val r = UiKit.row(act)
            r.setPadding(0, dp(act, 6f), 0, dp(act, 6f))
            val sz = dp(act, 24f)
            r.addView(DiscoverUi.stateMark(act, s).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, LinearLayout.LayoutParams(sz, sz))
            val t = UiKit.text(act, DiscoverUi.stateText(s), 14f, AppTheme.text(), UiKit.MEDIUM)
            t.setPadding(dp(act, 12f), 0, 0, 0)
            r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(UiKit.caption(act, tr(when (s) {
                TitleState.REQUESTED -> "Looking for a source"
                TitleState.DOWNLOADING -> "Transmission is on it"
                TitleState.IN_LIBRARY -> "Ready in Jellyfin"
                else -> "Try again or pick a release"
            })))
            legend.addView(r)
        }
        body.addView(legend)

        body.addView(UiKit.overline(act, tr("Other sections")).apply { setPadding(dp(act, 2f), dp(act, 16f), 0, dp(act, 8f)) })
        body.addView(step(R.drawable.ic_calendar, tr("Upcoming"), tr("Air dates of the series you follow or requested: what aired lately and what comes next.")))
        body.addView(step(R.drawable.ic_queue, tr("Requests"), tr("Every request with its progress. Failed ones can be tried again or given a release by hand.")))
        body.addView(step(R.drawable.ic_tune, tr("Discover settings"), tr("Best quality to download, public index search, hiding what you already have, and your addons.")))

        val scroll = ScrollView(act)
        scroll.addView(body, ViewGroup.LayoutParams(-1, -2))
        col.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        renderChecks()
    }

    override fun onShown() = renderChecks()

    private fun step(icon: Int, title: String, text: String): View {
        val card = UiKit.card(act)
        val r = UiKit.row(act)
        r.gravity = Gravity.TOP
        val badge = DiscoverUi.icon(act, icon, AppTheme.onAccentContainer(), 20f)
        badge.scaleType = android.widget.ImageView.ScaleType.CENTER
        badge.background = UiKit.shape(act, AppTheme.accentContainer(), 0, UiKit.R_PILL)
        r.addView(badge, LinearLayout.LayoutParams(dp(act, 40f), dp(act, 40f)))
        val c = UiKit.column(act)
        c.setPadding(dp(act, 12f), 0, 0, 0)
        c.addView(UiKit.text(act, title, 15f, AppTheme.text(), UiKit.BOLD))
        c.addView(DiscoverUi.para(act, text).apply { setPadding(0, dp(act, 2f), 0, 0) })
        r.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(r)
        return card
    }

    private fun renderChecks() {
        checks.removeAllViews()
        val catalogs = AddonStore.list(act, AddonRole.CATALOG).size
        val streams = AddonStore.list(act, AddonRole.STREAM).size
        val subs = AddonStore.list(act, AddonRole.SUBTITLE).size
        val card = UiKit.card(act)
        card.addView(check(catalogs > 0, tr("Catalog addon"), if (catalogs > 0) trf("{0} installed", catalogs) else tr("Needed to browse and search"), true))
        card.addView(check(streams > 0, tr("Stream addon"), if (streams > 0) trf("{0} installed", streams) else tr("Needed for automatic downloads"), true))
        card.addView(check(subs > 0, tr("Subtitle addon"), if (subs > 0) trf("{0} installed", subs) else tr("Optional: subtitles next to each file"), false))
        card.addView(check(true, tr("Best quality"), "${AddonStore.preference(act).maxResolution}p", false))
        card.addView(check(DiscoverPrefs.publicIndexes(act), tr("Public index search"),
            tr(if (DiscoverPrefs.publicIndexes(act)) "On, for Pick a release" else "Off"), false))
        card.addView(UiKit.buttonRow(act,
            UiKit.primary(act, tr("Manage addons")) { d.host.openAddonSettings() },
            UiKit.tonal(act, tr("Discover settings")) { d.showSettings() }).apply { setPadding(0, dp(act, 10f), 0, 0) })
        checks.addView(card)
    }

    private fun check(ok: Boolean, title: String, detail: String, required: Boolean): View {
        val r = UiKit.row(act)
        r.minimumHeight = dp(act, 48f)
        val color = when {
            ok -> AppTheme.success()
            required -> AppTheme.danger()
            else -> AppTheme.textMuted()
        }
        val i = DiscoverUi.icon(act, if (ok) R.drawable.ic_check else if (required) R.drawable.ic_error else R.drawable.ic_schedule, color, 20f)
        r.addView(i)
        val c = UiKit.column(act)
        c.setPadding(dp(act, 12f), 0, 0, 0)
        c.addView(UiKit.text(act, title, 14f, AppTheme.text(), UiKit.MEDIUM))
        c.addView(UiKit.caption(act, detail))
        r.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
        r.contentDescription = "$title, ${if (ok) tr("Ready") else tr("Missing")}, $detail"
        return r
    }
}
