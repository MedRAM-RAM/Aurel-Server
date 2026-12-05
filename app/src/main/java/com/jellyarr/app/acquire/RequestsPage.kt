package com.jellyarr.app.acquire

import android.app.AlertDialog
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

/** Everything asked for, filtered by state, with progress, retry and remove; and the series being followed. */
class RequestsPage(private val d: DiscoverView) {
    private val act = d.activity
    val view: LinearLayout = UiKit.column(act)
    private val list = UiKit.column(act)
    private val filters = UiKit.row(act)
    private var filter = ALL
    private var lastSignature = ""
    private val tick = object : Runnable {
        override fun run() {
            if (!d.attached) return
            if (view.visibility == View.VISIBLE) render(onlyIfChanged = true)
            d.later(3000, this)
        }
    }

    init {
        filters.setPadding(dp(act, 16f), dp(act, 2f), dp(act, 16f), dp(act, 6f))
        view.addView(UiKit.chipScroller(act, filters))
        val scroll = ScrollView(act)
        list.setPadding(dp(act, 16f), dp(act, 4f), dp(act, 16f), dp(act, 120f))
        scroll.addView(list, ViewGroup.LayoutParams(-1, -2))
        view.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    fun start() {
        d.cancel(tick)
        d.later(3000, tick)
    }

    fun stop() = d.cancel(tick)

    private fun matches(r: MediaRequest, f: Int) = when (f) {
        ACTIVE -> r.isActive
        DONE -> r.status == RequestStatus.DONE
        FAILED -> r.status == RequestStatus.FAILED
        else -> true
    }

    fun render(onlyIfChanged: Boolean = false) {
        val all = AcquisitionPipeline.store(act).all()
        val follows = AcquisitionPipeline.follows(act).all()
        val sig = all.joinToString { "${it.id}${it.status}${(it.progress() * 100).toInt()}${it.message}" } + follows.size + filter
        if (onlyIfChanged && sig == lastSignature) return
        lastSignature = sig

        filters.removeAllViews()
        for ((f, label) in listOf(ALL to "All", ACTIVE to "Active", DONE to "Done", FAILED to "Failed")) {
            val n = all.count { matches(it, f) }
            val c = UiKit.chip(act, "${tr(label)} $n", f == filter)
            c.setOnClickListener { filter = f; render() }
            filters.addView(c, UiKit.chipLp(act))
        }

        list.removeAllViews()
        val shown = all.filter { matches(it, filter) }
        if (all.isEmpty()) {
            list.addView(UiKit.empty(act, tr("No requests yet"), tr("Titles you download from Discover show up here with their progress.")))
            list.addView(UiKit.buttonRow(act,
                UiKit.primary(act, tr("Browse")) { d.goTo(DiscoverView.HOME) },
                UiKit.tonal(act, tr("How it works")) { d.openGuide() }))
        } else if (shown.isEmpty()) {
            list.addView(UiKit.empty(act, tr("Nothing here"), tr("No request matches this filter.")))
        } else {
            // open ones first, then the most recently changed
            for (r in shown.sortedWith(compareBy<MediaRequest> { !it.isActive }.thenByDescending { it.updatedAt })) list.addView(card(r))
            val done = shown.filter { it.status == RequestStatus.DONE }
            if (done.size > 1) {
                list.addView(UiKit.outline(act, trf("Clear {0} finished", done.size)) {
                    d.bg { done.forEach { AcquisitionPipeline.store(act).remove(it.id) }; d.ui { render() } }
                }, LinearLayout.LayoutParams(-1, dp(act, 48f)).apply { topMargin = dp(act, 4f) })
            }
        }

        if (follows.isNotEmpty()) {
            list.addView(DiscoverUi.sectionHeader(act, trf("Following ({0})", follows.size), R.drawable.ic_bell_on).apply { setPadding(0, dp(act, 16f), 0, 0) })
            list.addView(UiKit.caption(act, tr("New episodes of these series download on their own, checked every six hours.")).apply { setPadding(0, 0, 0, dp(act, 8f)) })
            for (f in follows) list.addView(followCard(f))
        }
    }

    private fun statusText(r: MediaRequest): String = when (r.status) {
        RequestStatus.SEARCHING -> tr("Finding sources")
        RequestStatus.DOWNLOADING -> trf("Downloading {0}%", (r.progress() * 100).toInt())
        RequestStatus.IMPORTING -> tr("Adding to the library")
        RequestStatus.DONE -> tr("In your library")
        RequestStatus.FAILED -> tr("Failed")
    }

    private fun statusColor(r: MediaRequest): Int = when (r.status) {
        RequestStatus.DONE -> AppTheme.success()
        RequestStatus.FAILED -> AppTheme.danger()
        RequestStatus.SEARCHING -> AppTheme.warning()
        else -> AppTheme.accent()
    }

    private fun previewOf(r: MediaRequest) = MetaPreview(r.imdbId, r.type, r.title, r.year, r.poster, null, null)

    private fun card(r: MediaRequest): View {
        val card = UiKit.card(act)
        val row = UiKit.row(act)
        row.gravity = Gravity.TOP
        row.isClickable = true
        row.isFocusable = true
        row.background = UiKit.rowRipple(act)
        row.addView(DiscoverUi.poster(act, r.poster, dp(act, 80f)), LinearLayout.LayoutParams(dp(act, 60f), dp(act, 90f)))
        val col = UiKit.column(act)
        col.setPadding(dp(act, 12f), 0, 0, 0)
        col.addView(UiKit.subtitle(act, if (r.year > 0) "${r.title} (${r.year})" else r.title).apply { maxLines = 2 })
        col.addView(UiKit.caption(act, if (r.isMovie) tr("Movie") else RequestText.summarize(r.wanted)).apply { maxLines = 2 })
        col.addView(UiKit.badge(act, statusText(r), statusColor(r)), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(act, 8f) })
        if (r.status == RequestStatus.DOWNLOADING) {
            col.addView(UiKit.progress(act, (r.progress() * 100).toInt(), AppTheme.accent()))
            if (r.jobs.size > 1) col.addView(UiKit.caption(act, trf("{0} downloads", r.jobs.size)).apply { setPadding(0, dp(act, 4f), 0, 0) })
        }
        val detail = ArrayList<String>()
        if (r.message.isNotEmpty()) detail.add(tr(r.message))
        if (r.status == RequestStatus.DONE && r.subtitleCount > 0) detail.add(trf("{0} subtitles", r.subtitleCount))
        if (detail.isNotEmpty()) col.addView(UiKit.caption(act, detail.joinToString(" · ")).apply {
            setPadding(0, dp(act, 6f), 0, 0)
            if (r.status == RequestStatus.FAILED) setTextColor(AppTheme.danger())
        })
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(DiscoverUi.iconButton(act, R.drawable.ic_close, "Remove", AppTheme.textSecondary()) { confirmRemove(r) })
        row.contentDescription = "${r.title}, ${statusText(r)}"
        row.setOnClickListener { d.openTitle(previewOf(r)) }
        card.addView(row)
        if (r.status == RequestStatus.FAILED) {
            card.addView(UiKit.buttonRow(act,
                UiKit.tonal(act, tr("Try again")) { d.bg { AcquisitionPipeline.retry(act, r.id); d.ui { render() } } },
                UiKit.outline(act, tr("Pick a release")) {
                    // a series request may span many episodes: its page offers episode and season-pack releases
                    if (r.isMovie) d.openReleases(previewOf(r), null) else d.openTitle(previewOf(r))
                }).apply { setPadding(0, dp(act, 10f), 0, 0) })
        }
        return card
    }

    private fun followCard(f: Followed): View {
        val card = UiKit.card(act)
        val row = UiKit.row(act)
        row.isClickable = true
        row.background = UiKit.rowRipple(act)
        row.addView(DiscoverUi.poster(act, f.poster, dp(act, 60f)), LinearLayout.LayoutParams(dp(act, 40f), dp(act, 60f)))
        val col = UiKit.column(act)
        col.setPadding(dp(act, 12f), 0, 0, 0)
        col.addView(UiKit.subtitle(act, if (f.year > 0) "${f.title} (${f.year})" else f.title))
        col.addView(UiKit.caption(act, trf("{0} episodes known", f.known.size)))
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(DiscoverUi.iconButton(act, R.drawable.ic_close, "Stop following", AppTheme.textSecondary()) {
            d.bg { AcquisitionPipeline.unfollow(act, f.imdbId); d.ui { render() } }
        })
        row.setOnClickListener { d.openTitle(MetaPreview(f.imdbId, "series", f.title, f.year, f.poster, null, null)) }
        card.addView(row)
        return card
    }

    private fun confirmRemove(r: MediaRequest) {
        val doRemove = { d.bg { AcquisitionPipeline.cancel(act, r.id); d.ui { render() } } }
        if (!r.isActive) {
            doRemove()
            return
        }
        AlertDialog.Builder(act)
            .setMessage(tr("Remove this request? Its download will be cancelled."))
            .setPositiveButton(tr("Remove")) { _, _ -> doRemove() }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    companion object {
        private const val ALL = 0
        private const val ACTIVE = 1
        private const val DONE = 2
        private const val FAILED = 3
    }
}
