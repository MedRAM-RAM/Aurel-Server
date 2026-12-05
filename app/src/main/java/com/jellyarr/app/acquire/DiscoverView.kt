package com.jellyarr.app.acquire

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.jellyarr.app.AppTheme
import com.jellyarr.app.UiKit
import com.termux.R
import com.jellyarr.app.acquire.DiscoverUi.dp
import com.jellyarr.app.acquire.DiscoverUi.tr
import java.util.concurrent.Executors

/** Discover's own choices. */
object DiscoverPrefs {
    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("aurel_discover", Context.MODE_PRIVATE)
    fun type(c: Context): String = sp(c).getString("type", "movie") ?: "movie"
    fun setType(c: Context, v: String) = sp(c).edit().putString("type", v).apply()
    /** Also search the public torrent indexes when the user picks a release by hand. */
    fun publicIndexes(c: Context) = sp(c).getBoolean("public_indexes", true)
    fun setPublicIndexes(c: Context, v: Boolean) = sp(c).edit().putBoolean("public_indexes", v).apply()
    fun hideLibrary(c: Context) = sp(c).getBoolean("hide_library", false)
    fun setHideLibrary(c: Context, v: Boolean) = sp(c).edit().putBoolean("hide_library", v).apply()
    fun guideSeen(c: Context) = sp(c).getBoolean("guide_seen", false)
    fun setGuideSeen(c: Context) = sp(c).edit().putBoolean("guide_seen", true).apply()
}

/**
 * The Discover tab: find movies and series, add them, and follow them to the library. Three sections (Discover,
 * Upcoming, Requests) and a stack of pages on top (title, see all, releases, how it works); Back pops the stack.
 */
class DiscoverView(private val act: Activity, val host: Host) {

    interface Host {
        fun openAddonSettings()
    }

    val repo = DiscoverRepository(act)
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newFixedThreadPool(4)
    private val root = UiKit.column(act)
    private val body = FrameLayout(act)
    private val pages = ArrayList<Page>()
    private val tabs = ArrayList<Pair<Int, LinearLayout>>()
    private var section = HOME
    var attached = false
        private set

    private val home = HomePage(this)
    private val upcoming = UpcomingPage(this)
    private val requests = RequestsPage(this)

    val view: View get() = root
    val activity: Activity get() = act

    /** A page pushed over the sections. [onShown] runs when it becomes the top page again. */
    abstract class Page(val view: View) {
        open fun onShown() {}
        open fun onClosed() {}
    }

    init {
        root.setBackgroundColor(AppTheme.bg())
        root.addView(buildTopBar(), LinearLayout.LayoutParams(-1, -2))
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        body.addView(home.view, FrameLayout.LayoutParams(-1, -1))
        body.addView(upcoming.view, FrameLayout.LayoutParams(-1, -1))
        body.addView(requests.view, FrameLayout.LayoutParams(-1, -1))
        showSection(HOME)
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                attached = true
                requests.start()
                home.onShown()
            }

            override fun onViewDetachedFromWindow(v: View) {
                attached = false
                requests.stop()
                home.onHidden()
            }
        })
        if (!DiscoverPrefs.guideSeen(act)) main.post { DiscoverPrefs.setGuideSeen(act); push(GuidePage(this)) }
    }

    fun ui(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    fun later(ms: Long, block: Runnable) = main.postDelayed(block, ms)
    fun cancel(block: Runnable) = main.removeCallbacks(block)

    fun bg(work: () -> Unit) {
        try {
            io.execute { try { work() } catch (_: Throwable) { /* each task reports its own failure */ } }
        } catch (_: Exception) {
            // shutting down
        }
    }

    /** Called when the tab is shown again. */
    fun refresh() {
        if (pages.isNotEmpty()) pages.last().onShown()
        else when (section) {
            HOME -> home.onShown()
            UPCOMING -> upcoming.load()
            REQUESTS -> requests.render()
        }
    }

    /** True when the screen used the back press. */
    fun onBack(): Boolean {
        if (pages.isNotEmpty()) {
            pop()
            return true
        }
        if (home.onBack()) return true
        if (section != HOME) {
            showSection(HOME)
            return true
        }
        return false
    }

    fun push(p: Page) {
        pages.lastOrNull()?.view?.visibility = View.GONE
        pages.add(p)
        p.view.setBackgroundColor(AppTheme.bg())
        p.view.isClickable = true
        body.addView(p.view, FrameLayout.LayoutParams(-1, -1))
        if (!DiscoverUi.reducedMotion(act)) {
            p.view.alpha = 0f
            p.view.translationY = dp(act, 16f).toFloat()
            p.view.animate().alpha(1f).translationY(0f).setDuration(180).start()
        }
    }

    fun pop() {
        val top = pages.removeAt(pages.size - 1)
        top.onClosed()
        body.removeView(top.view)
        val next = pages.lastOrNull()
        if (next != null) {
            next.view.visibility = View.VISIBLE
            next.onShown()
        } else refresh()
    }

    private fun clearPages() {
        while (pages.isNotEmpty()) {
            val p = pages.removeAt(pages.size - 1)
            p.onClosed()
            body.removeView(p.view)
        }
    }

    // ---- navigation used by the pages ------------------------------------------------------------------------------

    fun openTitle(m: MetaPreview) = push(TitlePage(this, m))
    fun openBrowse(shelf: Shelf, title: String) = push(BrowsePage(this, shelf, title))
    fun openReleases(m: MetaPreview, episode: EpisodeKey?) = push(ReleasePage(this, m, episode))
    fun openGuide() = push(GuidePage(this))

    /** Opens the Discover home on movies or series. */
    fun browse(type: String) {
        goTo(HOME)
        home.pickType(type)
    }

    fun goTo(s: Int) {
        clearPages()
        showSection(s)
    }

    // ---- top bar ---------------------------------------------------------------------------------------------------

    private fun buildTopBar(): View {
        val bar = UiKit.row(act)
        bar.setPadding(dp(act, 12f), dp(act, 10f), dp(act, 4f), dp(act, 6f))
        val group = UiKit.row(act)
        group.background = UiKit.shape(act, AppTheme.card(), AppTheme.outline(), UiKit.R_PILL)
        group.setPadding(dp(act, 4f), dp(act, 4f), dp(act, 4f), dp(act, 4f))
        addTab(group, HOME, R.drawable.ic_discover, "Discover")
        addTab(group, UPCOMING, R.drawable.ic_calendar, "Upcoming")
        addTab(group, REQUESTS, R.drawable.ic_queue, "Requests")
        bar.addView(group, LinearLayout.LayoutParams(-2, -2))
        bar.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(DiscoverUi.iconButton(act, R.drawable.ic_help, "How it works") { goTo(section); openGuide() })
        bar.addView(DiscoverUi.iconButton(act, R.drawable.ic_tune, "Discover settings") { showSettings() })
        return bar
    }

    private fun addTab(group: LinearLayout, id: Int, icon: Int, label: String) {
        val t = UiKit.row(act)
        t.gravity = Gravity.CENTER
        t.minimumHeight = dp(act, 44f)
        t.minimumWidth = dp(act, 48f)
        t.setPadding(dp(act, 12f), 0, dp(act, 12f), 0)
        t.isClickable = true
        t.isFocusable = true
        t.contentDescription = tr(label)
        ViewCompat.setTooltipText(t, tr(label))
        val img = ImageView(act)
        img.setImageResource(icon)
        img.tag = "icon"
        t.addView(img, LinearLayout.LayoutParams(dp(act, 20f), dp(act, 20f)))
        val text = UiKit.text(act, tr(label), 13f, AppTheme.text(), UiKit.MEDIUM)
        text.setPadding(dp(act, 8f), 0, 0, 0)
        text.tag = "label"
        text.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        t.addView(text)
        t.setOnClickListener { goTo(id) }
        group.addView(t, LinearLayout.LayoutParams(-2, -2).apply { if (tabs.isNotEmpty()) marginStart = dp(act, 2f) })
        tabs.add(id to t)
    }

    private fun showSection(s: Int) {
        section = s
        for ((id, t) in tabs) {
            val on = id == s
            t.background = if (on) UiKit.shape(act, AppTheme.accentContainer(), 0, UiKit.R_PILL) else UiKit.rowRipple(act)
            t.isSelected = on
            val fg = if (on) AppTheme.onAccentContainer() else AppTheme.textSecondary()
            (t.findViewWithTag<View>("icon") as ImageView).setColorFilter(fg)
            // icon-first: only the selected section shows its name; the others keep it as their description
            (t.findViewWithTag<View>("label") as TextView).apply { setTextColor(fg); visibility = if (on) View.VISIBLE else View.GONE }
        }
        home.view.visibility = if (s == HOME) View.VISIBLE else View.GONE
        upcoming.view.visibility = if (s == UPCOMING) View.VISIBLE else View.GONE
        requests.view.visibility = if (s == REQUESTS) View.VISIBLE else View.GONE
        when (s) {
            HOME -> home.onShown()
            UPCOMING -> upcoming.load()
            REQUESTS -> requests.render()
        }
    }

    // ---- settings ----------------------------------------------------------------------------------------------------

    private fun switchRow(label: String, help: String, on: Boolean, onChange: (Boolean) -> Unit): View {
        val r = UiKit.row(act)
        r.minimumHeight = dp(act, 56f)
        r.setPadding(0, dp(act, 6f), 0, dp(act, 6f))
        val col = UiKit.column(act)
        col.addView(UiKit.text(act, tr(label), 14f, AppTheme.text(), UiKit.MEDIUM))
        col.addView(UiKit.caption(act, tr(help)))
        r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = Switch(act)
        sw.isChecked = on
        sw.contentDescription = tr(label)
        sw.setOnCheckedChangeListener { _, v -> onChange(v) }
        r.addView(sw)
        r.setOnClickListener { sw.toggle() }
        return r
    }

    fun showSettings() {
        val col = UiKit.column(act)
        col.setPadding(dp(act, 20f), dp(act, 4f), dp(act, 20f), dp(act, 28f))
        col.addView(UiKit.title(act, tr("Discover settings")))

        col.addView(UiKit.overline(act, tr("Best quality to download")).apply { setPadding(0, dp(act, 16f), 0, dp(act, 6f)) })
        val chips = UiKit.row(act)
        val res = intArrayOf(720, 1080, 2160)
        val views = ArrayList<TextView>()
        val current = AddonStore.preference(act).maxResolution
        for (r in res) {
            val c = UiKit.chip(act, "${r}p", r == current)
            c.setOnClickListener {
                AddonStore.setMaxResolution(act, r)
                views.forEachIndexed { i, v -> UiKit.styleChip(act, v, res[i] == r) }
            }
            views.add(c)
            chips.addView(c, UiKit.chipLp(act))
        }
        col.addView(chips)
        col.addView(UiKit.caption(act, tr("Automatic downloads take the best release up to this, with the most seeders.")).apply { setPadding(0, dp(act, 6f), 0, dp(act, 8f)) })

        col.addView(switchRow("Search public indexes", "When you pick a release yourself, also list results from public torrent indexes.",
            DiscoverPrefs.publicIndexes(act)) { DiscoverPrefs.setPublicIndexes(act, it) })
        col.addView(switchRow("Hide titles in my library", "Rows and search skip what Jellyfin already has.",
            DiscoverPrefs.hideLibrary(act)) { DiscoverPrefs.setHideLibrary(act, it); home.reload() })

        val langs = AddonStore.subtitleLanguages(act).joinToString(", ")
        col.addView(UiKit.kv(act, tr("Subtitle languages"), langs.ifEmpty { "—" }))
        col.addView(UiKit.kv(act, tr("Stream addons"), AddonStore.list(act, AddonRole.STREAM).size.toString()))
        col.addView(UiKit.kv(act, tr("Subtitle addons"), AddonStore.list(act, AddonRole.SUBTITLE).size.toString()))

        val d = DiscoverUi.sheet(act, col)
        col.addView(UiKit.tonal(act, tr("Manage addons")) { d.dismiss(); host.openAddonSettings() },
            LinearLayout.LayoutParams(-1, dp(act, 48f)).apply { topMargin = dp(act, 16f) })
        col.addView(UiKit.outline(act, tr("Clear cache")) {
            bg { repo.clearCache(); ui { home.reload() } }
            d.dismiss()
        }, LinearLayout.LayoutParams(-1, dp(act, 48f)).apply { topMargin = dp(act, 8f) })
        d.show()
    }

    companion object {
        const val HOME = 0
        const val UPCOMING = 1
        const val REQUESTS = 2
    }
}
