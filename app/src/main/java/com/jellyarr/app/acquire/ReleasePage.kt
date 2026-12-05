package com.jellyarr.app.acquire

import android.app.AlertDialog
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.jellyarr.app.AppTheme
import com.jellyarr.app.UiKit
import com.jellyarr.app.acquire.DiscoverUi.dp
import com.jellyarr.app.acquire.DiscoverUi.tr
import com.jellyarr.app.acquire.DiscoverUi.trf
import com.termux.R

/**
 * Pick a release yourself: every source the stream addons (and, if allowed, the public indexes) offer for a movie, an
 * episode, or a season pack ([episode] with episode 0), with quality, size and seeders. Picking one starts it at once.
 */
class ReleasePage(private val d: DiscoverView, private val m: MetaPreview, private val episode: EpisodeKey?) :
    DiscoverView.Page(UiKit.column(d.activity)) {

    private val act = d.activity
    private val list = UiKit.column(act)
    private var all: List<Release> = emptyList()
    private var order = ReleaseSort.BEST
    private var resolution = 0
    private var closed = false
    private val filterRow = UiKit.row(act)
    private val sortRow = UiKit.row(act)

    init {
        val col = view as LinearLayout
        val top = UiKit.row(act)
        top.setPadding(dp(act, 4f), dp(act, 4f), dp(act, 8f), 0)
        top.addView(DiscoverUi.backButton(act) { d.pop() })
        val head = UiKit.column(act)
        val title = UiKit.title(act, tr("Pick a release"))
        androidx.core.view.ViewCompat.setAccessibilityHeading(title, true)
        head.addView(title)
        head.addView(UiKit.caption(act, subject()).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        top.addView(head, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(DiscoverUi.iconButton(act, R.drawable.ic_restart, "Search again") { load() })
        col.addView(top)

        filterRow.setPadding(dp(act, 16f), dp(act, 6f), dp(act, 16f), 0)
        sortRow.setPadding(dp(act, 16f), dp(act, 8f), dp(act, 16f), dp(act, 4f))
        col.addView(UiKit.chipScroller(act, filterRow))
        col.addView(UiKit.chipScroller(act, sortRow))
        buildChips()

        val scroll = ScrollView(act)
        list.setPadding(dp(act, 16f), dp(act, 6f), dp(act, 16f), dp(act, 120f))
        scroll.addView(list, ViewGroup.LayoutParams(-1, -2))
        col.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        load()
    }

    private fun subject(): String = when {
        episode == null -> DiscoverUi.titleLabel(m)
        episode.episode == 0 -> "${m.name} · ${trf("Season {0}", episode.season)}"
        else -> "${m.name} · ${episode.tag()}"
    }

    private fun buildChips() {
        filterRow.removeAllViews()
        val res = listOf(0 to tr("All"), 2160 to "2160p", 1080 to "1080p", 720 to "720p", 480 to "SD")
        for ((v, label) in res) {
            val n = if (all.isEmpty()) "" else " ${ReleaseSort.filter(all, v).size}"
            val c = UiKit.chip(act, label + n, v == resolution)
            c.setOnClickListener { resolution = v; buildChips(); render() }
            filterRow.addView(c, UiKit.chipLp(act))
        }
        sortRow.removeAllViews()
        sortRow.addView(DiscoverUi.icon(act, R.drawable.ic_tune, AppTheme.textMuted(), 18f).apply { contentDescription = tr("Sort") })
        sortRow.addView(View(act), LinearLayout.LayoutParams(dp(act, 8f), 1))
        val sorts = listOf(ReleaseSort.BEST to "Best", ReleaseSort.SEEDERS to "Most seeders", ReleaseSort.SIZE_SMALL to "Smallest", ReleaseSort.SIZE_LARGE to "Largest")
        for ((v, label) in sorts) {
            val c = UiKit.chip(act, tr(label), v == order)
            c.setOnClickListener { order = v; buildChips(); render() }
            sortRow.addView(c, UiKit.chipLp(act))
        }
    }

    private fun load() {
        list.removeAllViews()
        val pub = DiscoverPrefs.publicIndexes(act)
        val addons = AddonStore.list(act, AddonRole.STREAM).size
        list.addView(UiKit.loading(act, when {
            addons > 0 && pub -> tr("Asking your addons and the public indexes…")
            addons > 0 -> tr("Asking your addons…")
            else -> tr("Searching the public indexes…")
        }))
        d.bg {
            val found = d.repo.releases(m, episode, pub)
            d.ui {
                if (closed) return@ui
                all = found
                buildChips()
                render()
            }
        }
    }

    private fun render() {
        list.removeAllViews()
        val pub = DiscoverPrefs.publicIndexes(act)
        val addons = AddonStore.list(act, AddonRole.STREAM)
        if (all.isEmpty()) {
            val why = when {
                addons.isEmpty() && !pub -> tr("You have no stream addon and the public index search is off. Add an addon or turn the search on in Discover settings.")
                episode?.episode == 0 && !pub -> tr("Season packs come from the public indexes. Turn the search on in Discover settings.")
                else -> tr("No source offered this title. Try again later, or another episode or season.")
            }
            list.addView(UiKit.empty(act, tr("No releases found"), why))
            list.addView(UiKit.buttonRow(act,
                UiKit.tonal(act, tr("Manage addons")) { d.host.openAddonSettings() },
                UiKit.outline(act, tr("Discover settings")) { d.showSettings() }))
            return
        }
        val shown = ReleaseSort.sort(ReleaseSort.filter(all, resolution), order)
        list.addView(UiKit.caption(act, trf("{0} releases · tap one to download it", shown.size)).apply { setPadding(dp(act, 2f), 0, 0, dp(act, 8f)) })
        if (shown.isEmpty()) {
            list.addView(UiKit.empty(act, tr("None at this quality"), tr("Choose another resolution above.")))
            return
        }
        val best = ReleaseSort.sort(all, ReleaseSort.BEST).firstOrNull()
        for (r in shown.take(80)) list.addView(releaseCard(r, r === best))
    }

    private fun releaseCard(r: Release, best: Boolean): View {
        val card = UiKit.card(act)
        card.isClickable = true
        card.isFocusable = true
        if (android.os.Build.VERSION.SDK_INT >= 23) card.foreground = UiKit.rowRipple(act)
        val name = UiKit.text(act, r.name, 13f, AppTheme.text(), UiKit.MEDIUM)
        name.maxLines = 3
        name.ellipsize = TextUtils.TruncateAt.END
        name.textDirection = View.TEXT_DIRECTION_LTR
        card.addView(name)
        val pills = FlowLayout(act, dp(act, 6f))
        pills.setPadding(0, dp(act, 8f), 0, 0)
        if (best) pills.addView(DiscoverUi.pill(act, tr("Best match"), AppTheme.onAccentContainer(), AppTheme.accentContainer(), R.drawable.ic_star))
        if (r.quality.isNotEmpty()) pills.addView(DiscoverUi.pill(act, r.quality, AppTheme.text(), AppTheme.inner()))
        DiscoverUi.size(r.sizeBytes).takeIf { it.isNotEmpty() }?.let { pills.addView(DiscoverUi.pill(act, it, AppTheme.text(), AppTheme.inner(), R.drawable.ic_storage)) }
        val seedColor = when {
            r.seeders >= 20 -> AppTheme.success()
            r.seeders > 0 -> AppTheme.warning()
            else -> AppTheme.danger()
        }
        pills.addView(DiscoverUi.pill(act, trf("{0} seeders", r.seeders), seedColor, AppTheme.withAlpha(seedColor, 0x22), R.drawable.ic_seed))
        pills.addView(DiscoverUi.pill(act, if (r.fromAddon) r.source else trf("{0} (public)", r.source), AppTheme.textSecondary(), AppTheme.inner(),
            if (r.fromAddon) R.drawable.ic_extension else R.drawable.ic_search))
        card.addView(pills)
        card.contentDescription = listOf(r.name, r.quality, DiscoverUi.size(r.sizeBytes), trf("{0} seeders", r.seeders), r.source)
            .filter { it.isNotEmpty() }.joinToString(", ")
        card.setOnClickListener { confirm(r) }
        return card
    }

    private fun confirm(r: Release) {
        val msg = StringBuilder(r.name)
        DiscoverUi.size(r.sizeBytes).takeIf { it.isNotEmpty() }?.let { msg.append("\n\n").append(it) }
        if (r.seeders == 0) msg.append("\n\n").append(tr("Nobody seeds this release: it may never finish."))
        AlertDialog.Builder(act)
            .setTitle(tr("Download this release?"))
            .setMessage(msg)
            .setPositiveButton(tr("Download")) { _, _ -> grab(r) }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    private fun grab(r: Release) {
        val wanted: List<EpisodeKey> = when {
            episode == null -> emptyList()
            episode.episode == 0 -> {
                val meta = d.repo.cachedMeta(m.type, m.id)
                meta?.episodesOf(episode.season)?.filter { !RequestText.isFuture(it.released, today()) }?.map { EpisodeKey(it.season, it.episode) }
                    ?: emptyList()
            }
            else -> listOf(episode)
        }
        if (m.type != "movie" && wanted.isEmpty()) {
            Toast.makeText(act, tr("The episode list is not loaded yet. Go back and open the series again."), Toast.LENGTH_LONG).show()
            return
        }
        d.bg {
            AcquisitionPipeline.requestRelease(act, m, wanted, r.magnet, r.infoHash, r.fileIdx)
            d.ui {
                Toast.makeText(act, tr("Download started. Follow it in Requests."), Toast.LENGTH_SHORT).show()
                d.goTo(DiscoverView.REQUESTS)
            }
        }
    }

    private fun today() = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

    override fun onClosed() {
        closed = true
    }
}
