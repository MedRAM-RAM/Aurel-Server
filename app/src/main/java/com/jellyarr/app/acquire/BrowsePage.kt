package com.jellyarr.app.acquire

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.jellyarr.app.UiKit
import com.jellyarr.app.acquire.DiscoverUi.dp
import com.jellyarr.app.acquire.DiscoverUi.tr

/** "See all": one catalog as a grid, filtered by genre when the catalog has genres, more pages as you scroll. */
class BrowsePage(private val d: DiscoverView, private var shelf: Shelf, title: String) :
    DiscoverView.Page(UiKit.column(d.activity)) {

    private val act = d.activity
    private val grid = UiKit.column(act)
    private val scroll = ScrollView(act)
    private val footer = UiKit.column(act)
    private val seen = HashSet<String>()
    private val pending = ArrayList<MetaPreview>()
    private val cols = DiscoverUi.gridColumns(act)
    private var loaded = 0
    private var loading = false
    private var ended = false
    private var generation = 0

    init {
        val col = view as LinearLayout
        val top = UiKit.row(act)
        top.setPadding(dp(act, 4f), dp(act, 4f), dp(act, 16f), 0)
        top.addView(DiscoverUi.backButton(act) { d.pop() })
        val h = UiKit.title(act, title)
        h.maxLines = 1
        androidx.core.view.ViewCompat.setAccessibilityHeading(h, true)
        top.addView(h, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(top)

        val genres = shelf.def.genres
        if (genres.isNotEmpty()) {
            val chips = UiKit.row(act)
            chips.setPadding(dp(act, 16f), dp(act, 4f), dp(act, 16f), dp(act, 4f))
            val views = ArrayList<Pair<String?, TextView>>()
            val options: List<String?> = (if (shelf.def.genreRequired) emptyList() else listOf(null)) + genres
            for (g in options) {
                val c = UiKit.chip(act, if (g == null) tr("All") else tr(g), g == shelf.genre)
                c.setOnClickListener {
                    shelf = shelf.copy(genre = g)
                    views.forEach { (k, v) -> UiKit.styleChip(act, v, k == g) }
                    restart()
                }
                views.add(g to c)
                chips.addView(c, UiKit.chipLp(act))
            }
            col.addView(UiKit.chipScroller(act, chips))
        }

        val inner = UiKit.column(act)
        inner.addView(grid)
        inner.addView(footer)
        inner.setPadding(0, 0, 0, dp(act, 120f))
        scroll.addView(inner, ViewGroup.LayoutParams(-1, -2))
        scroll.viewTreeObserver.addOnScrollChangedListener {
            val child = scroll.getChildAt(0) ?: return@addOnScrollChangedListener
            if (child.height - (scroll.scrollY + scroll.height) < dp(act, 600f)) more()
        }
        col.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        restart()
    }

    private fun restart() {
        generation++
        grid.removeAllViews()
        seen.clear()
        pending.clear()
        loaded = 0
        ended = false
        loading = false
        scroll.scrollTo(0, 0)
        more()
    }

    private fun more() {
        if (loading || ended) return
        loading = true
        val gen = generation
        val s = shelf
        val skip = loaded
        footer.removeAllViews()
        footer.addView(UiKit.loading(act, tr("Loading…")))
        d.bg {
            val page = d.repo.row(s, skip)
            val lib = d.repo.libraryIds()
            d.ui {
                if (gen != generation) return@ui
                loading = false
                footer.removeAllViews()
                loaded += page.size
                val fresh = page.filter { seen.add(it.id) }
                if (page.isEmpty() || fresh.isEmpty()) ended = true
                val hide = DiscoverPrefs.hideLibrary(act)
                pending.addAll(fresh.filter { !hide || d.repo.stateOf(it.id, lib) != TitleState.IN_LIBRARY })
                // keep rows full: a short last row waits for the next page unless the list has ended
                val take = if (ended) pending.size else pending.size - pending.size % cols
                val batch = pending.take(take)
                pending.subList(0, take).clear()
                DiscoverUi.addGrid(act, grid, batch.map { m -> DiscoverUi.posterCard(act, m, d.repo.stateOf(m.id, lib), 0) { d.openTitle(m) } }, cols)
                if (grid.childCount == 0 && ended) {
                    footer.addView(UiKit.empty(act, tr("Nothing here"), tr("This list is empty for now. Try another genre.")))
                } else if (!ended && grid.childCount < 4) more()
            }
        }
    }

    override fun onShown() {
        if (grid.childCount == 0 && !loading) restart()
    }

    override fun onClosed() {
        generation++
        view.visibility = View.GONE
    }
}
