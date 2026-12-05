package com.jellyarr.app.acquire

import android.text.Editable
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.jellyarr.app.AppTheme
import com.jellyarr.app.UiKit
import com.jellyarr.app.acquire.DiscoverUi.dp
import com.jellyarr.app.acquire.DiscoverUi.tr
import com.jellyarr.app.acquire.DiscoverUi.trf
import com.termux.R
import kotlin.math.abs

/** The Discover home: search, the type switch, what is on its way, a hero and the catalog rows. */
class HomePage(private val d: DiscoverView) {
    private val act = d.activity
    val view: LinearLayout = UiKit.column(act)
    private val content = UiKit.column(act)
    private val scroll = ScrollView(act)
    private val search = UiKit.input(act, tr("Search movies and series"))
    private val chipMovies = UiKit.chip(act, tr("Movies"), true)
    private val chipSeries = UiKit.chip(act, tr("Series"), false)
    private var type = DiscoverPrefs.type(act)
    private var query = ""
    private var generation = 0
    private var built = false
    private var heroTimer: Runnable? = null
    private var progressStrip: LinearLayout? = null
    private val shelfViews = HashMap<String, LinearLayout>()

    private val typing = Runnable { submit(search.text.toString()) }

    init {
        val top = UiKit.column(act)
        top.setPadding(dp(act, 16f), dp(act, 2f), dp(act, 16f), dp(act, 6f))
        val box = FrameLayout(act)
        search.imeOptions = EditorInfo.IME_ACTION_SEARCH
        search.contentDescription = tr("Search movies and series")
        search.setPadding(dp(act, 44f), dp(act, 12f), dp(act, 48f), dp(act, 12f))
        search.background = UiKit.shape(act, AppTheme.card(), AppTheme.outline(), UiKit.R_PILL)
        if (DiscoverUi.isRtl(act)) search.setPadding(dp(act, 48f), dp(act, 12f), dp(act, 44f), dp(act, 12f))
        box.addView(search, FrameLayout.LayoutParams(-1, dp(act, 50f)))
        val glass = DiscoverUi.icon(act, R.drawable.ic_search, AppTheme.textMuted(), 20f)
        box.addView(glass, FrameLayout.LayoutParams(dp(act, 20f), dp(act, 20f), Gravity.CENTER_VERTICAL or Gravity.START).apply { marginStart = dp(act, 16f) })
        val clear = DiscoverUi.iconButton(act, R.drawable.ic_close, "Clear", AppTheme.textSecondary()) {
            search.setText("")
            hideKeyboard()
        }
        clear.visibility = View.GONE
        box.addView(clear, FrameLayout.LayoutParams(dp(act, 48f), dp(act, 48f), Gravity.CENTER_VERTICAL or Gravity.END))
        top.addView(box)
        search.setOnEditorActionListener { v, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                d.cancel(typing)
                submit(v.text.toString())
                hideKeyboard()
                true
            } else false
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                clear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                d.cancel(typing)
                val t = s?.toString()?.trim() ?: ""
                if (t.isEmpty()) submit("") else if (t.length >= 2) d.later(500, typing)
            }
        })

        val chips = UiKit.row(act)
        chips.setPadding(0, dp(act, 10f), 0, 0)
        chipMovies.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0)
        chipMovies.setOnClickListener { pickType("movie") }
        chipSeries.setOnClickListener { pickType("series") }
        chips.addView(chipMovies, UiKit.chipLp(act))
        chips.addView(chipSeries, UiKit.chipLp(act))
        top.addView(chips)
        view.addView(top)

        content.setPadding(0, 0, 0, dp(act, 120f))
        scroll.addView(content, ViewGroup.LayoutParams(-1, -2))
        scroll.isFillViewport = true
        view.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        styleType()
    }

    private fun hideKeyboard() {
        search.clearFocus()
        (act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(search.windowToken, 0)
    }

    private fun styleType() {
        UiKit.styleChip(act, chipMovies, type == "movie")
        UiKit.styleChip(act, chipSeries, type == "series")
        chipMovies.isSelected = type == "movie"
        chipSeries.isSelected = type == "series"
    }

    fun pickType(t: String) {
        if (t == type) return
        type = t
        DiscoverPrefs.setType(act, t)
        styleType()
        reload()
    }

    private fun submit(q: String) {
        val t = q.trim()
        if (t == query) return
        query = t
        reload()
    }

    /** Back clears a search first. */
    fun onBack(): Boolean {
        if (query.isEmpty()) return false
        search.setText("")
        return true
    }

    fun onShown() {
        if (!built) reload() else refreshStates()
        startHero()
    }

    fun onHidden() = stopHero()

    fun reload() {
        built = true
        val gen = ++generation
        stopHero()
        content.removeAllViews()
        shelfViews.clear()
        progressStrip = null
        scroll.scrollTo(0, 0)
        if (AddonStore.list(act, AddonRole.CATALOG).isEmpty()) {
            content.addView(UiKit.empty(act, tr("No catalog addon"), tr("Add a catalog addon to browse and search.")))
            content.addView(UiKit.tonal(act, tr("Manage addons")) { d.host.openAddonSettings() },
                LinearLayout.LayoutParams(-1, dp(act, 48f)).apply { setMargins(dp(act, 16f), 0, dp(act, 16f), 0) })
            return
        }
        if (query.isNotEmpty()) loadSearch(gen) else loadHome(gen)
    }

    // ---- search ------------------------------------------------------------------------------------------------------

    private fun loadSearch(gen: Int) {
        val q = query
        val t = type
        content.addView(UiKit.loading(act, tr("Searching…")))
        d.bg {
            val other = if (t == "movie") "series" else "movie"
            val main = d.repo.search(t, q)
            val more = d.repo.search(other, q)
            val lib = d.repo.libraryIds()
            d.ui {
                if (gen != generation) return@ui
                content.removeAllViews()
                val hide = DiscoverPrefs.hideLibrary(act)
                fun visible(l: List<MetaPreview>) = l.filter { !hide || d.repo.stateOf(it.id, lib) != TitleState.IN_LIBRARY }
                val a = visible(main)
                val b = visible(more)
                if (a.isEmpty() && b.isEmpty()) {
                    content.addView(UiKit.empty(act, tr("No results"), trf("Nothing matched \"{0}\". Check the spelling or try the original title.", q)))
                    return@ui
                }
                val cols = DiscoverUi.gridColumns(act)
                if (a.isNotEmpty()) {
                    content.addView(DiscoverUi.sectionHeader(act, tr(if (t == "movie") "Movies" else "Series"), if (t == "movie") R.drawable.ic_movie else R.drawable.ic_tv))
                    DiscoverUi.addGrid(act, content, a.map { m -> DiscoverUi.posterCard(act, m, d.repo.stateOf(m.id, lib), 0) { d.openTitle(m) } }, cols)
                }
                if (b.isNotEmpty()) {
                    content.addView(DiscoverUi.sectionHeader(act, tr(if (other == "movie") "Movies" else "Series"), if (other == "movie") R.drawable.ic_movie else R.drawable.ic_tv))
                    DiscoverUi.addGrid(act, content, b.take(cols * 3).map { m -> DiscoverUi.posterCard(act, m, d.repo.stateOf(m.id, lib), 0) { d.openTitle(m) } }, cols)
                }
            }
        }
    }

    // ---- home --------------------------------------------------------------------------------------------------------

    private fun loadHome(gen: Int) {
        if (AddonStore.list(act, AddonRole.STREAM).isEmpty()) content.addView(readinessCard())
        val strip = UiKit.column(act)
        progressStrip = strip
        content.addView(strip)
        renderProgress()
        val heroSlot = FrameLayout(act)
        content.addView(heroSlot)
        val rowsSlot = UiKit.column(act)
        content.addView(rowsSlot)
        val genreSlot = UiKit.column(act)
        content.addView(genreSlot)
        rowsSlot.addView(UiKit.loading(act, tr("Loading…")))
        val t = type
        d.bg {
            val shelves = d.repo.shelves(t)
            val genres = d.repo.genres(t)
            val lib = d.repo.libraryIds()
            val cached = shelves.associateWith { d.repo.cachedRow(it) }
            d.ui {
                if (gen != generation) return@ui
                rowsSlot.removeAllViews()
                if (shelves.isEmpty()) {
                    rowsSlot.addView(UiKit.error(act, tr("Could not load the catalogs"), tr("Check the internet connection and try again."),
                        tr("Try again")) { reload() }.apply { (layoutParams as? ViewGroup.MarginLayoutParams)?.setMargins(dp(act, 16f), dp(act, 8f), dp(act, 16f), 0) })
                    return@ui
                }
                for (s in shelves) {
                    val slot = UiKit.column(act)
                    shelfViews[s.key] = slot
                    rowsSlot.addView(slot)
                    val rows = cached[s]
                    if (rows != null) fillShelf(slot, s, rows, lib) else slot.addView(shelfSkeleton(shelfTitle(s)))
                }
                cached[shelves.first()]?.let { fillHero(heroSlot, it) }
                genres?.let { (shelf, list) -> fillGenres(genreSlot, shelf, list) }
            }
            // fresh copies, three at a time; each row replaces its old copy as soon as it arrives
            val pool = java.util.concurrent.Executors.newFixedThreadPool(3)
            try {
                val jobs = shelves.map { s -> pool.submit<Pair<Shelf, List<MetaPreview>>> { s to (if (d.repo.isFresh(s) && cached[s] != null) cached[s]!! else d.repo.row(s)) } }
                for (j in jobs) {
                    val (s, rows) = try { j.get() } catch (_: Exception) { continue }
                    if (rows === cached[s]) continue
                    d.ui {
                        if (gen != generation) return@ui
                        shelfViews[s.key]?.let { fillShelf(it, s, rows, d.repo.knownLibraryIds()) }
                        if (s == shelves.first() && heroSlot.childCount == 0) fillHero(heroSlot, rows)
                    }
                }
            } finally {
                pool.shutdown()
            }
        }
    }

    private fun shelfTitle(s: Shelf): String {
        val base = tr(s.def.name.ifEmpty { s.def.id })
        val label = if (s.genre != null && s.def.genreRequired) "$base · ${tr(s.genre)}" else base
        val many = AddonStore.list(act, AddonRole.CATALOG).size > 1
        return if (many && s.base != AddonStore.CINEMETA) "$label · ${AddonUrl.label(s.base)}" else label
    }

    private fun fillShelf(slot: LinearLayout, s: Shelf, rows: List<MetaPreview>, lib: Set<String>) {
        slot.removeAllViews()
        val hide = DiscoverPrefs.hideLibrary(act)
        val shown = rows.filter { !hide || d.repo.stateOf(it.id, lib) != TitleState.IN_LIBRARY }.take(20)
        if (shown.isEmpty()) return
        val title = shelfTitle(s)
        slot.addView(DiscoverUi.sectionHeader(act, title) { d.openBrowse(s, title) })
        val line = UiKit.row(act)
        line.gravity = Gravity.TOP
        line.setPadding(dp(act, 16f), dp(act, 4f), dp(act, 6f), 0)
        val w = dp(act, 116f)
        for (m in shown) {
            line.addView(DiscoverUi.posterCard(act, m, d.repo.stateOf(m.id, lib), w) { d.openTitle(m) },
                LinearLayout.LayoutParams(w, -2).apply { marginEnd = dp(act, 10f) })
        }
        slot.addView(UiKit.chipScroller(act, line))
    }

    private fun shelfSkeleton(title: String): View {
        val col = UiKit.column(act)
        col.addView(DiscoverUi.sectionHeader(act, title))
        val line = UiKit.row(act)
        line.setPadding(dp(act, 16f), dp(act, 4f), 0, 0)
        repeat(4) {
            val v = View(act)
            v.background = UiKit.shape(act, AppTheme.inner(), 0, UiKit.R_INNER)
            line.addView(v, LinearLayout.LayoutParams(dp(act, 116f), dp(act, 174f)).apply { marginEnd = dp(act, 10f) })
        }
        col.addView(line)
        col.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        return col
    }

    /** Re-reads the requests and the library and re-colours the posters' state marks. */
    private fun refreshStates() {
        renderProgress()
        val gen = generation
        d.bg {
            d.repo.libraryIds()
            d.ui {
                if (gen != generation || query.isNotEmpty()) return@ui
                // cheap: rows are rebuilt from the memory copies
                d.bg {
                    val shelves = d.repo.shelves(type)
                    val rows = shelves.associateWith { d.repo.cachedRow(it) }
                    d.ui {
                        if (gen != generation) return@ui
                        for (s in shelves) rows[s]?.let { r -> shelfViews[s.key]?.let { fillShelf(it, s, r, d.repo.knownLibraryIds()) } }
                    }
                }
            }
        }
    }

    // ---- readiness and progress --------------------------------------------------------------------------------------

    private fun readinessCard(): View {
        val card = UiKit.card(act)
        (card.layoutParams as ViewGroup.MarginLayoutParams).setMargins(dp(act, 16f), dp(act, 8f), dp(act, 16f), dp(act, 4f))
        val r = UiKit.row(act)
        r.gravity = Gravity.TOP
        r.addView(DiscoverUi.icon(act, R.drawable.ic_extension, AppTheme.accent(), 22f))
        val col = UiKit.column(act)
        col.setPadding(dp(act, 12f), 0, 0, 0)
        col.addView(UiKit.text(act, tr("Add a source to start downloading"), 14.5f, AppTheme.text(), UiKit.BOLD))
        col.addView(DiscoverUi.para(act, tr("Browsing works now. Downloads need a stream addon: Aurel has no built-in source.")))
        r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(r)
        val buttons = UiKit.buttonRow(act,
            UiKit.primary(act, tr("Add addon")) { d.host.openAddonSettings() },
            UiKit.tonal(act, tr("How it works")) { d.openGuide() })
        buttons.setPadding(0, dp(act, 12f), 0, 0)
        card.addView(buttons)
        return card
    }

    /** Requests on their way: posters with progress, tap goes to Requests. */
    private fun renderProgress() {
        val strip = progressStrip ?: return
        strip.removeAllViews()
        val active = AcquisitionPipeline.store(act).active()
        if (active.isEmpty()) return
        strip.addView(DiscoverUi.sectionHeader(act, trf("On the way ({0})", active.size), R.drawable.ic_download) { d.goTo(DiscoverView.REQUESTS) })
        val line = UiKit.row(act)
        line.setPadding(dp(act, 16f), dp(act, 4f), dp(act, 6f), dp(act, 4f))
        for (r in active.take(12)) {
            val c = UiKit.column(act)
            c.isClickable = true
            c.isFocusable = true
            c.background = UiKit.rowRipple(act)
            val w = dp(act, 84f)
            c.addView(DiscoverUi.poster(act, r.poster, w), LinearLayout.LayoutParams(w, (w * 1.5f).toInt()))
            val pct = (r.progress() * 100).toInt()
            c.addView(UiKit.progress(act, if (r.status == RequestStatus.SEARCHING) 0 else pct, AppTheme.accent()), LinearLayout.LayoutParams(w, dp(act, 5f)).apply { topMargin = dp(act, 6f) })
            val label = when (r.status) {
                RequestStatus.SEARCHING -> tr("Finding sources")
                RequestStatus.IMPORTING -> tr("Adding to the library")
                else -> "$pct%"
            }
            c.addView(UiKit.caption(act, label).apply { maxLines = 1; setPadding(0, dp(act, 4f), 0, 0) }, LinearLayout.LayoutParams(w, -2))
            c.contentDescription = "${r.title}, $label"
            c.setOnClickListener { d.goTo(DiscoverView.REQUESTS) }
            line.addView(c, LinearLayout.LayoutParams(w, -2).apply { marginEnd = dp(act, 10f) })
        }
        strip.addView(UiKit.chipScroller(act, line))
    }

    // ---- hero --------------------------------------------------------------------------------------------------------

    private fun fillHero(slot: FrameLayout, rows: List<MetaPreview>) {
        val items = rows.filter { it.background != null }.take(6)
        slot.removeAllViews()
        if (items.isEmpty()) return
        var index = 0
        val wrap = UiKit.column(act)
        wrap.setPadding(dp(act, 16f), dp(act, 8f), dp(act, 16f), 0)
        val card = RatioFrame(act, 9f / 16f)
        DiscoverUi.rounded(card, 20f)
        card.tag = "h-scroll"
        val dots = UiKit.row(act)
        dots.gravity = Gravity.CENTER
        dots.setPadding(0, dp(act, 10f), 0, 0)
        dots.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        fun show(i: Int) {
            index = (i + items.size) % items.size
            val m = items[index]
            card.removeAllViews()
            card.addView(DiscoverUi.backdrop(act, m.backgroundSmall, m.background), FrameLayout.LayoutParams(-1, -1))
            card.addView(DiscoverUi.scrim(act), FrameLayout.LayoutParams(-1, -1))
            val info = UiKit.column(act)
            info.setPadding(dp(act, 16f), 0, dp(act, 16f), dp(act, 14f))
            val name = UiKit.text(act, m.name, 21f, android.graphics.Color.WHITE, UiKit.BOLD)
            name.maxLines = 2
            info.addView(name)
            val facts = listOfNotNull(m.year.takeIf { it > 0 }?.toString(), DiscoverUi.typeText(m.type), m.genres.take(2).joinToString(", ") { tr(it) }.ifEmpty { null })
            val metaRow = UiKit.row(act)
            metaRow.setPadding(0, dp(act, 4f), 0, 0)
            m.rating?.let {
                metaRow.addView(DiscoverUi.pill(act, it, android.graphics.Color.WHITE, 0x55000000, R.drawable.ic_star))
                metaRow.addView(View(act), LinearLayout.LayoutParams(dp(act, 8f), 1))
            }
            metaRow.addView(UiKit.text(act, facts.joinToString(" · "), 12.5f, 0xE6FFFFFF.toInt(), UiKit.MEDIUM))
            info.addView(metaRow)
            card.addView(info, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            val state = d.repo.stateOf(m.id)
            if (state != TitleState.NONE) {
                val s = dp(act, 28f)
                card.addView(DiscoverUi.stateMark(act, state), FrameLayout.LayoutParams(s, s, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(act, 12f), dp(act, 12f), 0) })
            }
            card.contentDescription = "${DiscoverUi.titleLabel(m)}, ${tr("Details")}"
            dots.removeAllViews()
            for (k in items.indices) {
                val dot = View(act)
                dot.background = UiKit.shape(act, if (k == index) AppTheme.accent() else AppTheme.outlineStrong(), 0, UiKit.R_PILL)
                dots.addView(dot, LinearLayout.LayoutParams(dp(act, if (k == index) 18f else 6f), dp(act, 6f)).apply { marginStart = dp(act, 3f); marginEnd = dp(act, 3f) })
            }
        }
        val gestures = GestureDetector(act, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean { d.openTitle(items[index]); return true }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (abs(vx) < abs(vy)) return false
                val forward = (vx < 0) != DiscoverUi.isRtl(act)
                show(if (forward) index + 1 else index - 1)
                restartHeroTimer { show(index + 1) }
                return true
            }
        })
        card.isClickable = true
        card.isFocusable = true
        card.setOnTouchListener { v, e ->
            if (e.action == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(false)
            gestures.onTouchEvent(e)
        }
        card.setOnClickListener { d.openTitle(items[index]) }
        show(0)
        wrap.addView(card, LinearLayout.LayoutParams(-1, -2))
        wrap.addView(dots)
        slot.addView(wrap)
        restartHeroTimer { show(index + 1) }
    }

    private var heroStep: (() -> Unit)? = null

    private fun restartHeroTimer(step: () -> Unit) {
        heroStep = step
        startHero()
    }

    private fun startHero() {
        stopHero()
        val step = heroStep ?: return
        if (DiscoverUi.reducedMotion(act) || !d.attached) return
        val r = object : Runnable {
            override fun run() {
                if (!d.attached || view.visibility != View.VISIBLE) return
                step()
                d.later(7000, this)
            }
        }
        heroTimer = r
        d.later(7000, r)
    }

    private fun stopHero() {
        heroTimer?.let { d.cancel(it) }
        heroTimer = null
    }

    // ---- genres ------------------------------------------------------------------------------------------------------

    private fun fillGenres(slot: LinearLayout, shelf: Shelf, genres: List<String>) {
        slot.removeAllViews()
        slot.addView(DiscoverUi.sectionHeader(act, tr("Genres"), R.drawable.ic_tune))
        val flow = FlowLayout(act, dp(act, 8f))
        flow.setPadding(dp(act, 16f), dp(act, 4f), dp(act, 16f), 0)
        for (g in genres) {
            val c: TextView = UiKit.chip(act, tr(g), false)
            c.setOnClickListener { d.openBrowse(shelf.copy(genre = g), tr(g)) }
            flow.addView(c)
        }
        slot.addView(flow)
    }
}

/** Lays children left to right and wraps to a new line when full (start to end in RTL). */
class FlowLayout(c: android.content.Context, private val gap: Int) : ViewGroup(c) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val maxW = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var lineH = 0
        for (i in 0 until childCount) {
            val ch = getChildAt(i)
            if (ch.visibility == GONE) continue
            measureChild(ch, MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (x > 0 && x + ch.measuredWidth > maxW) { x = 0; y += lineH + gap; lineH = 0 }
            x += ch.measuredWidth + gap
            lineH = maxOf(lineH, ch.measuredHeight)
        }
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), y + lineH + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val maxW = r - l - paddingLeft - paddingRight
        var x = 0
        var y = paddingTop
        var lineH = 0
        for (i in 0 until childCount) {
            val ch = getChildAt(i)
            if (ch.visibility == GONE) continue
            if (x > 0 && x + ch.measuredWidth > maxW) { x = 0; y += lineH + gap; lineH = 0 }
            val left = if (rtl) r - l - paddingRight - x - ch.measuredWidth else paddingLeft + x
            ch.layout(left, y, left + ch.measuredWidth, y + ch.measuredHeight)
            x += ch.measuredWidth + gap
            lineH = maxOf(lineH, ch.measuredHeight)
        }
    }
}
