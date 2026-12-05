package com.jellyarr.app.acquire

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Outline
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import com.jellyarr.app.AppTheme
import com.jellyarr.app.I18n
import com.termux.R
import com.jellyarr.app.UiKit
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Discover and Requests in one screen: browse or search the catalog addons, open a title, choose a movie or
 * episodes, and follow each request until it is in the library.
 */
class DiscoverView(private val act: Activity, private val host: Host) {

    interface Host {
        fun openAddonSettings()
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newFixedThreadPool(3)
    private val root = UiKit.column(act)
    private val body = FrameLayout(act)
    private val pages = ArrayList<View>()
    private var section = SECTION_DISCOVER
    private var type = "movie"
    private var query = ""
    private var generation = 0
    private var attached = false
    private var discoverScroll: ScrollView? = null
    private var loadingView: View? = null
    private lateinit var discoverPage: LinearLayout
    private lateinit var discoverContent: LinearLayout
    private lateinit var requestsPage: LinearLayout
    private lateinit var requestsList: LinearLayout
    private lateinit var tabDiscover: LinearLayout
    private lateinit var tabRequests: LinearLayout
    private val tick = object : Runnable {
        override fun run() {
            if (!attached) return
            if (section == SECTION_REQUESTS && pages.isEmpty()) renderRequests()
            main.postDelayed(this, 3000)
        }
    }

    val view: View get() = root

    init {
        root.setBackgroundColor(AppTheme.bg())
        root.addView(buildTabs(), LinearLayout.LayoutParams(-1, -2))
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        buildDiscoverPage()
        buildRequestsPage()
        showSection(SECTION_DISCOVER)
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                attached = true
                main.removeCallbacks(tick)
                main.post(tick)
            }

            override fun onViewDetachedFromWindow(v: View) {
                attached = false
                main.removeCallbacks(tick)
            }
        })
    }

    private fun dp(v: Float) = UiKit.dp(act, v)
    private fun tr(s: String) = I18n.tr(s)
    private fun trf(t: String, vararg a: Any): String {
        var s = t
        a.forEachIndexed { i, v -> s = s.replace("{$i}", v.toString()) }
        return I18n.tr(s)
    }

    private fun ui(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    private fun bg(work: () -> Unit) {
        try {
            io.execute {
                try {
                    work()
                } catch (_: Throwable) {
                    // each task reports its own failure to the screen
                }
            }
        } catch (_: Exception) {
            // shutting down
        }
    }

    fun refresh() {
        if (section == SECTION_REQUESTS && pages.isEmpty()) renderRequests()
        else if (section == SECTION_DISCOVER && discoverContent.childCount == 0) loadDiscover()
    }

    /** True when the screen used the back press (closing a title page, or leaving Requests). */
    fun onBack(): Boolean {
        if (pages.isNotEmpty()) {
            val top = pages.removeAt(pages.size - 1)
            body.removeView(top)
            if (pages.isEmpty()) showSection(section)
            return true
        }
        if (section != SECTION_DISCOVER) {
            showSection(SECTION_DISCOVER)
            return true
        }
        return false
    }

    // ---- top tabs -----------------------------------------------------------------------------------------------

    private fun tab(icon: Int, desc: String, onClick: () -> Unit): LinearLayout {
        val t = LinearLayout(act)
        t.orientation = LinearLayout.HORIZONTAL
        t.gravity = Gravity.CENTER
        t.minimumHeight = dp(48f)
        t.setPadding(dp(16f), 0, dp(18f), 0)
        t.isClickable = true
        t.isFocusable = true
        t.contentDescription = tr(desc)
        ViewCompat.setTooltipText(t, tr(desc))
        val img = ImageView(act)
        img.setImageResource(icon)
        t.addView(img, LinearLayout.LayoutParams(dp(22f), dp(22f)))
        val label = UiKit.text(act, tr(desc), 13f, AppTheme.text(), UiKit.MEDIUM)
        label.setPadding(dp(8f), 0, 0, 0)
        label.tag = "label"
        t.addView(label)
        img.tag = "icon"
        t.setOnClickListener { onClick() }
        return t
    }

    private fun styleTab(t: LinearLayout, selected: Boolean) {
        t.background = UiKit.pressable(act, if (selected) AppTheme.accentContainer() else AppTheme.card(),
            if (selected) 0 else AppTheme.outline(), UiKit.R_PILL)
        val fg = if (selected) AppTheme.onAccentContainer() else AppTheme.textSecondary()
        (t.findViewWithTag<View>("icon") as ImageView).setColorFilter(fg)
        (t.findViewWithTag<View>("label") as TextView).setTextColor(fg)
    }

    private fun buildTabs(): View {
        val row = UiKit.row(act)
        row.setPadding(dp(16f), dp(12f), dp(16f), dp(8f))
        tabDiscover = tab(R.drawable.ic_discover, "Discover") { onBackToSection(SECTION_DISCOVER) }
        tabRequests = tab(R.drawable.ic_queue, "Requests") { onBackToSection(SECTION_REQUESTS) }
        row.addView(tabDiscover, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8f) })
        row.addView(tabRequests)
        return row
    }

    private fun onBackToSection(s: Int) {
        while (pages.isNotEmpty()) body.removeView(pages.removeAt(pages.size - 1))
        showSection(s)
    }

    private fun showSection(s: Int) {
        section = s
        styleTab(tabDiscover, s == SECTION_DISCOVER)
        styleTab(tabRequests, s == SECTION_REQUESTS)
        discoverPage.visibility = if (s == SECTION_DISCOVER) View.VISIBLE else View.GONE
        requestsPage.visibility = if (s == SECTION_REQUESTS) View.VISIBLE else View.GONE
        if (s == SECTION_REQUESTS) renderRequests()
        else if (discoverContent.childCount == 0) loadDiscover()
    }

    // ---- discover -----------------------------------------------------------------------------------------------

    private fun buildDiscoverPage() {
        discoverPage = UiKit.column(act)
        val search = UiKit.input(act, tr("Search movies and series"))
        search.imeOptions = EditorInfo.IME_ACTION_SEARCH
        search.contentDescription = tr("Search movies and series")
        search.setOnEditorActionListener { v, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                query = v.text.toString().trim()
                loadDiscover()
                true
            } else false
        }
        val sp = LinearLayout.LayoutParams(-1, -2)
        sp.setMargins(dp(16f), dp(4f), dp(16f), dp(8f))
        discoverPage.addView(search, sp)

        val chips = UiKit.row(act)
        val movies = UiKit.chip(act, tr("Movies"), true)
        val series = UiKit.chip(act, tr("Series"), false)
        fun pick(t: String) {
            type = t
            UiKit.styleChip(act, movies, t == "movie")
            UiKit.styleChip(act, series, t == "series")
            loadDiscover()
        }
        movies.setOnClickListener { pick("movie") }
        series.setOnClickListener { pick("series") }
        chips.addView(movies, UiKit.chipLp(act))
        chips.addView(series, UiKit.chipLp(act))
        chips.setPadding(dp(16f), 0, dp(16f), dp(8f))
        discoverPage.addView(chips)

        val scroll = ScrollView(act)
        discoverScroll = scroll
        discoverContent = UiKit.column(act)
        discoverContent.setPadding(0, 0, 0, dp(110f))
        scroll.addView(discoverContent, ViewGroup.LayoutParams(-1, -2))
        discoverPage.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        body.addView(discoverPage, FrameLayout.LayoutParams(-1, -1))
    }

    private fun pad(v: View, top: Int = 0): View {
        v.setPadding(dp(16f), dp(top.toFloat()), dp(16f), 0)
        return v
    }

    private fun loadDiscover() {
        val gen = ++generation
        discoverContent.removeAllViews()
        val addons = AddonStore.list(act, AddonRole.CATALOG)
        if (addons.isEmpty()) {
            discoverContent.addView(pad(UiKit.empty(act, tr("No catalog addon"),
                tr("Add a catalog addon in Settings to browse and search.")), 24))
            discoverContent.addView(pad(UiKit.tonal(act, tr("Open addon settings")) { host.openAddonSettings() }, 8))
            return
        }
        loadingView = UiKit.loading(act, tr("Loading…")).also { discoverContent.addView(it) }
        val q = query
        val t = type
        bg {
            var shown = 0
            for (base in addons) {
                if (gen != generation) return@bg
                val manifest = StremioAddonClient.manifest(base) ?: continue
                if (q.isNotEmpty()) {
                    val found = LinkedHashMap<String, MetaPreview>()
                    for (c in manifest.catalogs.filter { it.type == t && it.searchable }.take(2)) {
                        StremioAddonClient.search(base, t, c.id, q).forEach { found.putIfAbsent(it.id, it) }
                    }
                    if (found.isNotEmpty()) {
                        shown++
                        ui { if (gen == generation) { dropLoading(); addGrid(found.values.toList()) } }
                    }
                } else {
                    for (c in manifest.catalogs.filter { it.type == t && !it.needsExtra  }.take(3)) {
                        val items = StremioAddonClient.catalog(base, t, c.id).take(24)
                        if (items.isEmpty()) continue
                        shown++
                        val title = c.name.ifEmpty { c.id }
                        ui { if (gen == generation) { dropLoading(); addRow(title, items) } }
                    }
                }
            }
            ui {
                if (gen != generation) return@ui
                dropLoading()
                if (shown == 0) {
                    discoverContent.addView(pad(UiKit.error(act, tr("Nothing to show"),
                        tr(if (q.isEmpty()) "The catalog could not be loaded. Check the connection." else "No results for this search."),
                        tr("Try again")) { loadDiscover() }, 24))
                }
            }
        }
    }

    private fun dropLoading() {
        loadingView?.let { if (it.parent === discoverContent) discoverContent.removeView(it) }
        loadingView = null
    }

    private fun addRow(title: String, items: List<MetaPreview>) {
        val h = UiKit.subtitle(act, title)
        h.setPadding(dp(16f), dp(14f), dp(16f), dp(8f))
        discoverContent.addView(h)
        val line = UiKit.row(act)
        line.setPadding(dp(16f), 0, dp(16f), 0)
        items.forEach { m -> line.addView(posterCard(m, 112), LinearLayout.LayoutParams(dp(112f), -2).apply { marginEnd = dp(10f) }) }
        discoverContent.addView(UiKit.chipScroller(act, line))
    }

    private fun addGrid(items: List<MetaPreview>) {
        val cols = 3
        items.chunked(cols).forEach { rowItems ->
            val r = UiKit.row(act)
            r.gravity = Gravity.TOP
            r.setPadding(dp(16f), dp(10f), dp(16f), 0)
            for (i in 0 until cols) {
                val cell = FrameLayout(act)
                rowItems.getOrNull(i)?.let { cell.addView(posterCard(it, 0)) }
                r.addView(cell, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(10f) })
            }
            discoverContent.addView(r)
        }
    }

    private fun rounded(v: View, radiusDp: Float) {
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, dp(radiusDp).toFloat())
        }
        v.clipToOutline = true
    }

    private fun posterImage(url: String?, widthDp: Int): ImageView {
        val img = ImageView(act)
        img.scaleType = ImageView.ScaleType.CENTER_CROP
        img.setBackgroundColor(AppTheme.inner())
        rounded(img, 12f)
        PosterLoader.load(img, url, dp(widthDp.toFloat().coerceAtLeast(110f)))
        return img
    }

    private fun posterCard(m: MetaPreview, widthDp: Int): View {
        val c = UiKit.column(act)
        c.isClickable = true
        c.isFocusable = true
        c.contentDescription = if (m.year > 0) "${m.name} (${m.year})" else m.name
        val frame = FrameLayout(act)
        val ratio = 1.5f
        val img = posterImage(m.poster, if (widthDp > 0) widthDp else 110)
        frame.addView(img, FrameLayout.LayoutParams(-1, -1))
        c.addView(frame, if (widthDp > 0) LinearLayout.LayoutParams(dp(widthDp.toFloat()), dp(widthDp * ratio))
        else AspectParams(ratio).create(act))
        val name = UiKit.caption(act, m.name)
        name.maxLines = 2
        name.ellipsize = android.text.TextUtils.TruncateAt.END
        name.setTextColor(AppTheme.text())
        name.setPadding(0, dp(6f), 0, 0)
        c.addView(name)
        if (m.year > 0) c.addView(UiKit.caption(act, m.year.toString()).apply { setTextColor(AppTheme.textMuted()) })
        c.setOnClickListener { openTitle(m) }
        return c
    }

    /** Layout for a poster that fills its column width at a 2:3 ratio. */
    private class AspectParams(private val ratio: Float) {
        fun create(a: Activity): LinearLayout.LayoutParams {
            val w = a.resources.displayMetrics.widthPixels
            val cell = (w - UiKit.dp(a, 32f + 20f)) / 3
            return LinearLayout.LayoutParams(cell, (cell * ratio).toInt())
        }
    }

    // ---- title page ---------------------------------------------------------------------------------------------

    private fun pushPage(page: View) {
        pages.add(page)
        body.addView(page, FrameLayout.LayoutParams(-1, -1))
    }

    private fun openTitle(preview: MetaPreview) {
        val page = UiKit.column(act)
        page.setBackgroundColor(AppTheme.bg())
        page.isClickable = true
        val top = UiKit.row(act)
        top.setPadding(dp(8f), dp(8f), dp(16f), 0)
        val back = ImageView(act)
        back.setImageResource(R.drawable.ic_back)
        back.setColorFilter(AppTheme.text())
        back.scaleType = ImageView.ScaleType.CENTER
        back.contentDescription = tr("Back")
        ViewCompat.setTooltipText(back, tr("Back"))
        back.setOnClickListener { onBack() }
        top.addView(back, LinearLayout.LayoutParams(dp(48f), dp(48f)))
        val heading = UiKit.title(act, preview.name)
        heading.maxLines = 1
        heading.ellipsize = android.text.TextUtils.TruncateAt.END
        top.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(top)

        val scroll = ScrollView(act)
        val col = UiKit.column(act)
        col.setPadding(dp(16f), dp(8f), dp(16f), dp(110f))
        scroll.addView(col, ViewGroup.LayoutParams(-1, -2))
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val hero = UiKit.card(act)
        val heroRow = UiKit.row(act)
        heroRow.gravity = Gravity.TOP
        heroRow.addView(posterImage(preview.poster, 110), LinearLayout.LayoutParams(dp(96f), dp(144f)))
        val info = UiKit.column(act)
        info.setPadding(dp(14f), 0, 0, 0)
        val facts = ArrayList<String>()
        if (preview.year > 0) facts.add(preview.year.toString())
        facts.add(tr(if (preview.type == "movie") "Movie" else "Series"))
        preview.rating?.let { facts.add("★ $it") }
        info.addView(UiKit.body(act, facts.joinToString("  ·  ")))
        val genresView = UiKit.caption(act, "")
        genresView.setPadding(0, dp(4f), 0, 0)
        info.addView(genresView)
        val existing = AcquisitionPipeline.store(act).existing(preview.id, emptyList())
        if (existing != null && preview.type == "movie") {
            info.addView(UiKit.badge(act, statusText(existing), statusColor(existing)).apply { setPadding(dp(10f), dp(4f), dp(10f), dp(4f)) },
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10f) })
        }
        heroRow.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        hero.addView(heroRow)
        col.addView(hero)

        preview.description?.let {
            val d = UiKit.body(act, it)
            d.setTextColor(AppTheme.textSecondary())
            d.setPadding(dp(4f), dp(4f), dp(4f), dp(12f))
            col.addView(d)
        }

        val noSources = AddonStore.list(act, AddonRole.STREAM).isEmpty()
        if (noSources) {
            val warn = UiKit.card(act)
            warn.addView(UiKit.body(act, tr("Add a stream addon in Settings before adding titles. The app has no built-in source.")))
            warn.addView(UiKit.tonal(act, tr("Open addon settings")) { host.openAddonSettings() },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f) })
            col.addView(warn)
        }

        val actions = UiKit.column(act)
        col.addView(actions)
        if (preview.type == "movie") {
            val add = UiKit.primary(act, tr("Add to library")) { submit(preview, emptyList()) }
            add.isEnabled = !noSources
            actions.addView(add, LinearLayout.LayoutParams(-1, dp(52f)))
        } else {
            actions.addView(UiKit.loading(act, tr("Loading episodes…")))
        }
        pushPage(page)

        bg {
            val addons = AddonStore.list(act, AddonRole.CATALOG)
            var meta: Meta? = null
            for (a in addons) {
                meta = StremioAddonClient.meta(a, preview.type, preview.id)
                if (meta != null) break
            }
            ui {
                if (!attached || page.parent == null) return@ui
                meta?.let { genresView.text = it.genres.take(3).joinToString(", ") }
                if (preview.type == "series") {
                    actions.removeAllViews()
                    if (meta == null || meta.seasons.isEmpty()) {
                        actions.addView(UiKit.error(act, tr("No episodes found"), tr("The addon did not list any episodes for this series."),
                            tr("Try again")) { onBack(); openTitle(preview) })
                    } else buildEpisodePicker(actions, preview, meta, !noSources)
                }
            }
        }
    }

    private fun buildEpisodePicker(into: LinearLayout, preview: MetaPreview, meta: Meta, canAdd: Boolean) {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val seasons = meta.seasons
        val selected = LinkedHashSet<EpisodeKey>()
        var current = seasons.first()
        val chips = UiKit.row(act)
        val chipViews = HashMap<Int, TextView>()
        val list = UiKit.column(act)
        val addBtn = UiKit.primary(act, "") { submit(preview, selected.toList()) }
        fun updateAdd() {
            addBtn.text = if (selected.isEmpty()) tr("Choose episodes") else trf("Add {0} episodes", selected.size)
            addBtn.isEnabled = canAdd && selected.isNotEmpty()
        }
        fun renderSeason() {
            list.removeAllViews()
            val eps = meta.episodesOf(current)
            val selectable = eps.filter { !RequestText.isFuture(it.released, today) }
            val all = UiKit.row(act)
            val allBox = CheckBox(act)
            allBox.buttonTintList = ColorStateList.valueOf(AppTheme.accent())
            allBox.isChecked = selectable.isNotEmpty() && selectable.all { EpisodeKey(it.season, it.episode) in selected }
            allBox.text = if (current == 0) tr("Specials") else trf("Season {0}", current)
            allBox.setTextColor(AppTheme.text())
            allBox.minHeight = dp(48f)
            all.addView(allBox, LinearLayout.LayoutParams(-1, -2))
            list.addView(all)
            val boxes = ArrayList<Pair<CheckBox, EpisodeKey>>()
            allBox.setOnCheckedChangeListener { _, on ->
                for ((b, k) in boxes) if (b.isEnabled) b.isChecked = on
                if (!on) selectable.forEach { selected.remove(EpisodeKey(it.season, it.episode)) }
                updateAdd()
            }
            for (e in eps) {
                val key = EpisodeKey(e.season, e.episode)
                val future = RequestText.isFuture(e.released, today)
                val b = CheckBox(act)
                b.buttonTintList = ColorStateList.valueOf(AppTheme.accent())
                val label = "${e.episode}.  ${e.title ?: trf("Episode {0}", e.episode)}" + if (future) "  ·  " + tr("Not released") else ""
                b.text = label
                b.setTextColor(if (future) AppTheme.textMuted() else AppTheme.text())
                b.minHeight = dp(48f)
                b.isEnabled = !future
                b.isChecked = key in selected
                b.setOnCheckedChangeListener { _, on ->
                    if (on) selected.add(key) else selected.remove(key)
                    updateAdd()
                }
                boxes.add(b to key)
                list.addView(b, LinearLayout.LayoutParams(-1, -2))
            }
        }
        for (s in seasons) {
            val c = UiKit.chip(act, if (s == 0) tr("Specials") else trf("Season {0}", s), s == current)
            chipViews[s] = c
            c.setOnClickListener {
                current = s
                chipViews.forEach { (k, v) -> UiKit.styleChip(act, v, k == current) }
                renderSeason()
            }
            chips.addView(c, UiKit.chipLp(act))
        }
        into.addView(UiKit.chipScroller(act, chips))
        into.addView(list)
        into.addView(addBtn, LinearLayout.LayoutParams(-1, dp(52f)).apply { topMargin = dp(12f) })
        renderSeason()
        updateAdd()
    }

    private fun submit(preview: MetaPreview, wanted: List<EpisodeKey>) {
        bg {
            val r = AcquisitionPipeline.request(act, preview, wanted)
            ui {
                Toast.makeText(act, tr(if (r.createdAt == r.updatedAt) "Added to your requests" else "Already in your requests"),
                    Toast.LENGTH_SHORT).show()
                onBackToSection(SECTION_REQUESTS)
            }
        }
    }

    // ---- requests -----------------------------------------------------------------------------------------------

    private fun buildRequestsPage() {
        requestsPage = UiKit.column(act)
        val scroll = ScrollView(act)
        requestsList = UiKit.column(act)
        requestsList.setPadding(dp(16f), dp(4f), dp(16f), dp(110f))
        scroll.addView(requestsList, ViewGroup.LayoutParams(-1, -2))
        requestsPage.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        body.addView(requestsPage, FrameLayout.LayoutParams(-1, -1))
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
        else -> AppTheme.accent()
    }

    private fun renderRequests() {
        val all = AcquisitionPipeline.store(act).all()
        requestsList.removeAllViews()
        if (all.isEmpty()) {
            requestsList.addView(UiKit.empty(act, tr("No requests yet"), tr("Titles you add from Discover show up here with their progress.")),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24f) })
            return
        }
        for (r in all) requestsList.addView(requestCard(r))
    }

    private fun requestCard(r: MediaRequest): View {
        val card = UiKit.card(act)
        val row = UiKit.row(act)
        row.gravity = Gravity.TOP
        row.addView(posterImage(r.poster, 80), LinearLayout.LayoutParams(dp(56f), dp(84f)))
        val col = UiKit.column(act)
        col.setPadding(dp(12f), 0, 0, 0)
        col.addView(UiKit.subtitle(act, if (r.year > 0) "${r.title} (${r.year})" else r.title))
        val what = if (r.isMovie) tr("Movie") else RequestText.summarize(r.wanted)
        col.addView(UiKit.caption(act, what))
        val st = UiKit.badge(act, statusText(r), statusColor(r))
        col.addView(st, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8f) })
        if (r.status == RequestStatus.DOWNLOADING) {
            col.addView(UiKit.progress(act, (r.progress() * 100).toInt(), AppTheme.accent()),
                LinearLayout.LayoutParams(-1, dp(6f)).apply { topMargin = dp(8f) })
        }
        val detail = ArrayList<String>()
        if (r.message.isNotEmpty()) detail.add(tr(r.message))
        if (r.status == RequestStatus.DONE && r.subtitleCount > 0) detail.add(trf("{0} subtitles", r.subtitleCount))
        if (detail.isNotEmpty()) {
            val d = UiKit.caption(act, detail.joinToString(" · "))
            d.setPadding(0, dp(6f), 0, 0)
            if (r.status == RequestStatus.FAILED) d.setTextColor(AppTheme.danger())
            col.addView(d)
        }
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        val remove = ImageView(act)
        remove.setImageResource(R.drawable.ic_close)
        remove.setColorFilter(AppTheme.textSecondary())
        remove.scaleType = ImageView.ScaleType.CENTER
        remove.contentDescription = tr("Remove")
        ViewCompat.setTooltipText(remove, tr("Remove"))
        remove.setOnClickListener { confirmRemove(r) }
        row.addView(remove, LinearLayout.LayoutParams(dp(48f), dp(48f)))
        card.addView(row)
        if (r.status == RequestStatus.FAILED) {
            card.addView(UiKit.tonal(act, tr("Try again")) {
                bg { AcquisitionPipeline.retry(act, r.id); ui { renderRequests() } }
            }, LinearLayout.LayoutParams(-1, dp(48f)).apply { topMargin = dp(10f) })
        }
        return card
    }

    private fun confirmRemove(r: MediaRequest) {
        val doRemove = { bg { AcquisitionPipeline.cancel(act, r.id); ui { renderRequests() } } }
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
        private const val SECTION_DISCOVER = 0
        private const val SECTION_REQUESTS = 1
    }
}
