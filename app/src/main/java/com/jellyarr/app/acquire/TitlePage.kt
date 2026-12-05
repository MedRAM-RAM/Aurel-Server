package com.jellyarr.app.acquire

import android.content.Intent
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import com.jellyarr.app.AppTheme
import com.jellyarr.app.UiKit
import com.jellyarr.app.acquire.DiscoverUi.dp
import com.jellyarr.app.acquire.DiscoverUi.tr
import com.jellyarr.app.acquire.DiscoverUi.trf
import com.termux.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A movie or series: what it is, where it stands, and how to get it. A movie downloads with one tap (or a release you
 * pick); a series lets you pick episodes, whole seasons or a season pack, and follow new episodes.
 */
class TitlePage(private val d: DiscoverView, private var preview: MetaPreview) : DiscoverView.Page(FrameLayout(d.activity)) {

    private val act = d.activity
    private val col = UiKit.column(act)
    private val scroll = ScrollView(act)
    private val heroSlot = FrameLayout(act)
    private val headSlot = UiKit.column(act)
    private val actionsSlot = UiKit.column(act)
    private val aboutSlot = UiKit.column(act)
    private val episodesSlot = UiKit.column(act)
    private val similarSlot = UiKit.column(act)
    private var meta: Meta? = null
    private var closed = false
    private val today: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    private val isMovie get() = preview.type == "movie"

    // series selection
    private val selected = LinkedHashSet<EpisodeKey>()
    private var season = -1
    private var downloadButtons = ArrayList<TextView>()
    private var selectionText: TextView? = null

    init {
        val root = view as FrameLayout
        col.addView(heroSlot)
        col.addView(headSlot)
        col.addView(actionsSlot)
        col.addView(aboutSlot)
        col.addView(episodesSlot)
        col.addView(similarSlot)
        col.setPadding(0, 0, 0, dp(act, 120f))
        scroll.addView(col, ViewGroup.LayoutParams(-1, -2))
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        val back = DiscoverUi.overlayButton(act, R.drawable.ic_back, "Back") { d.pop() }
        root.addView(back, FrameLayout.LayoutParams(dp(act, 44f), dp(act, 44f), Gravity.TOP or Gravity.START).apply { setMargins(dp(act, 12f), dp(act, 10f), dp(act, 12f), 0) })
        renderHero()
        renderHead()
        renderActions()
        aboutSlot.addView(UiKit.loading(act, tr("Loading details…")))
        load()
    }

    private fun load() {
        d.bg {
            val m = d.repo.meta(preview.type, preview.id)
            d.repo.libraryIds()
            d.ui {
                if (closed) return@ui
                meta = m
                if (m != null) {
                    // the meta page has the backdrop and genres a search result may lack
                    preview = preview.copy(
                        background = preview.background ?: m.preview.background,
                        poster = preview.poster ?: m.preview.poster,
                        description = preview.description ?: m.preview.description,
                        rating = preview.rating ?: m.preview.rating,
                        year = if (preview.year > 0) preview.year else m.preview.year,
                        genres = preview.genres.ifEmpty { m.genres },
                    )
                    renderHero()
                    renderHead()
                }
                renderActions()
                renderAbout()
                if (!isMovie) renderEpisodes()
                loadSimilar()
            }
        }
    }

    override fun onShown() {
        if (closed) return
        renderHead()
        renderActions()
        if (!isMovie && meta != null) renderEpisodeList()
    }

    override fun onClosed() {
        closed = true
    }

    // ---- hero and heading --------------------------------------------------------------------------------------------

    private fun renderHero() {
        heroSlot.removeAllViews()
        val f = RatioFrame(act, 9f / 16f)
        f.addView(DiscoverUi.backdrop(act, preview.backgroundSmall ?: preview.poster, preview.background ?: preview.poster), FrameLayout.LayoutParams(-1, -1))
        f.addView(DiscoverUi.scrim(act, AppTheme.bg()), FrameLayout.LayoutParams(-1, -1))
        meta?.details?.trailer?.let { yt ->
            val play = DiscoverUi.overlayButton(act, R.drawable.ic_play, "Watch trailer") { openUrl("https://www.youtube.com/watch?v=$yt") }
            f.addView(play, FrameLayout.LayoutParams(dp(act, 56f), dp(act, 56f), Gravity.CENTER))
        }
        heroSlot.addView(f, FrameLayout.LayoutParams(-1, -2))
    }

    private fun renderHead() {
        headSlot.removeAllViews()
        val row = UiKit.row(act)
        row.gravity = Gravity.BOTTOM
        row.setPadding(dp(act, 16f), 0, dp(act, 16f), 0)
        val w = dp(act, 104f)
        val poster = DiscoverUi.poster(act, preview.poster, w)
        poster.elevation = dp(act, 6f).toFloat()
        row.addView(poster, LinearLayout.LayoutParams(w, (w * 1.5f).toInt()))
        val info = UiKit.column(act)
        info.setPadding(dp(act, 14f), 0, 0, dp(act, 2f))
        val name = UiKit.text(act, preview.name, 21f, AppTheme.text(), UiKit.BOLD)
        name.maxLines = 3
        name.ellipsize = TextUtils.TruncateAt.END
        ViewCompat.setAccessibilityHeading(name, true)
        info.addView(name)
        val det = meta?.details
        val facts = listOfNotNull(
            (det?.releaseInfo ?: preview.year.takeIf { it > 0 }?.toString()),
            DiscoverUi.typeText(preview.type),
            det?.runtime,
        )
        info.addView(UiKit.caption(act, facts.joinToString(" · ")).apply { setPadding(0, dp(act, 4f), 0, 0) })
        val pills = UiKit.row(act)
        pills.setPadding(0, dp(act, 8f), 0, 0)
        preview.rating?.let {
            pills.addView(DiscoverUi.pill(act, "IMDb $it", AppTheme.text(), AppTheme.inner(), R.drawable.ic_star))
            pills.addView(View(act), LinearLayout.LayoutParams(dp(act, 6f), 1))
        }
        val state = d.repo.stateOf(preview.id)
        if (state != TitleState.NONE) pills.addView(UiKit.badge(act, DiscoverUi.stateText(state), DiscoverUi.stateColor(state)))
        info.addView(pills)
        row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        headSlot.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = -dp(act, 64f) })

        val genres = preview.genres
        if (genres.isNotEmpty()) {
            val chips = UiKit.row(act)
            chips.setPadding(dp(act, 16f), dp(act, 12f), dp(act, 16f), 0)
            for (g in genres.take(6)) chips.addView(DiscoverUi.pill(act, tr(g), AppTheme.textSecondary(), AppTheme.inner()), UiKit.chipLp(act))
            headSlot.addView(UiKit.chipScroller(act, chips))
        }
    }

    // ---- actions -----------------------------------------------------------------------------------------------------

    private fun renderActions() {
        actionsSlot.removeAllViews()
        actionsSlot.setPadding(dp(act, 16f), dp(act, 14f), dp(act, 16f), 0)
        val noSource = AddonStore.list(act, AddonRole.STREAM).isEmpty()
        val state = d.repo.stateOf(preview.id)
        if (isMovie) {
            when (state) {
                TitleState.NONE, TitleState.FAILED -> {
                    val main = UiKit.primary(act, tr(if (state == TitleState.FAILED) "Try again" else "Download")) { submitMovie() }
                    main.isEnabled = !noSource
                    main.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_download, 0, 0, 0)
                    main.compoundDrawablePadding = dp(act, 8f)
                    tint(main, AppTheme.onAccent())
                    actionsSlot.addView(UiKit.buttonRow(act, main, UiKit.tonal(act, tr("Pick a release")) { d.openReleases(preview, null) }))
                }
                TitleState.IN_LIBRARY -> actionsSlot.addView(UiKit.buttonRow(act,
                    UiKit.tonal(act, tr("Pick another release")) { d.openReleases(preview, null) }))
                else -> actionsSlot.addView(UiKit.buttonRow(act,
                    UiKit.primary(act, tr("See progress")) { d.goTo(DiscoverView.REQUESTS) },
                    UiKit.tonal(act, tr("Pick a release")) { d.openReleases(preview, null) }))
            }
            if (state == TitleState.NONE) actionsSlot.addView(hint(tr("Download picks the best release up to your quality limit; Pick a release lets you choose.")))
        } else {
            val follow = followRow()
            actionsSlot.addView(follow)
        }
        val links = UiKit.row(act)
        links.setPadding(0, dp(act, 6f), 0, 0)
        meta?.details?.trailer?.let { yt -> links.addView(linkChip(R.drawable.ic_play, tr("Trailer")) { openUrl("https://www.youtube.com/watch?v=$yt") }, UiKit.chipLp(act)) }
        if (preview.id.startsWith("tt")) links.addView(linkChip(R.drawable.ic_open_in_browser, "IMDb") { openUrl("https://www.imdb.com/title/${preview.id}/") }, UiKit.chipLp(act))
        if (links.childCount > 0) actionsSlot.addView(UiKit.chipScroller(act, links))
        if (noSource) {
            val card = UiKit.card(act)
            (card.layoutParams as ViewGroup.MarginLayoutParams).topMargin = dp(act, 10f)
            card.addView(UiKit.text(act, tr("No stream addon yet"), 14f, AppTheme.text(), UiKit.BOLD))
            card.addView(DiscoverUi.para(act, tr("Automatic downloads need a stream addon. You can still pick a release from the public indexes.")))
            card.addView(UiKit.tonal(act, tr("Add addon")) { d.host.openAddonSettings() }, LinearLayout.LayoutParams(-1, dp(act, 48f)).apply { topMargin = dp(act, 10f) })
            actionsSlot.addView(card)
        }
    }

    private fun tint(b: TextView, color: Int) {
        b.compoundDrawablesRelative.filterNotNull().forEach { it.mutate().setTint(color) }
    }

    private fun hint(s: String): TextView = UiKit.caption(act, s).apply { setPadding(dp(act, 2f), dp(act, 8f), dp(act, 2f), 0) }

    private fun linkChip(icon: Int, label: String, onClick: () -> Unit): View {
        val p = DiscoverUi.pill(act, label, AppTheme.text(), AppTheme.card(), icon)
        p.background = UiKit.pressable(act, AppTheme.card(), AppTheme.outline(), UiKit.R_PILL)
        p.minimumHeight = dp(act, 40f)
        p.setPadding(dp(act, 12f), 0, dp(act, 14f), 0)
        p.isClickable = true
        p.isFocusable = true
        p.contentDescription = label
        p.setOnClickListener { onClick() }
        return p
    }

    private fun openUrl(url: String) {
        try {
            act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(act, tr("No app can open this link."), Toast.LENGTH_SHORT).show()
        }
    }

    private fun followRow(): View {
        val card = UiKit.card(act)
        val r = UiKit.row(act)
        r.addView(DiscoverUi.icon(act, R.drawable.ic_bell_on, AppTheme.accent(), 22f))
        val c = UiKit.column(act)
        c.setPadding(dp(act, 12f), 0, dp(act, 8f), 0)
        c.addView(UiKit.text(act, tr("Follow new episodes"), 14f, AppTheme.text(), UiKit.MEDIUM))
        c.addView(UiKit.caption(act, tr("Each new episode is downloaded when it is released.")))
        r.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = Switch(act)
        sw.isChecked = AcquisitionPipeline.follows(act).isFollowed(preview.id)
        sw.contentDescription = tr("Follow new episodes")
        sw.isEnabled = meta != null && AddonStore.list(act, AddonRole.STREAM).isNotEmpty()
        sw.setOnCheckedChangeListener { _, on ->
            val m = meta ?: return@setOnCheckedChangeListener
            d.bg {
                if (on) AcquisitionPipeline.follow(act, m) else AcquisitionPipeline.unfollow(act, preview.id)
                d.ui { Toast.makeText(act, tr(if (on) "Following: new episodes will download on their own" else "No longer following"), Toast.LENGTH_SHORT).show() }
            }
        }
        r.addView(sw)
        r.setOnClickListener { if (sw.isEnabled) sw.toggle() }
        card.addView(r)
        return card
    }

    private fun submitMovie() {
        d.bg {
            val r = AcquisitionPipeline.request(act, preview, emptyList())
            d.ui {
                val fresh = r.createdAt == r.updatedAt
                Toast.makeText(act, tr(if (fresh) "Requested: it will download on its own" else "Already in your requests"), Toast.LENGTH_SHORT).show()
                renderActions()
                renderHead()
            }
        }
    }

    // ---- about -------------------------------------------------------------------------------------------------------

    private fun renderAbout() {
        aboutSlot.removeAllViews()
        aboutSlot.setPadding(0, dp(act, 8f), 0, 0)
        val m = meta
        val text = preview.description ?: m?.preview?.description
        if (text != null) {
            aboutSlot.addView(DiscoverUi.sectionHeader(act, tr("Overview")))
            val t = DiscoverUi.para(act, text)
            t.maxLines = 5
            t.ellipsize = TextUtils.TruncateAt.END
            t.setPadding(dp(act, 16f), 0, dp(act, 16f), 0)
            t.isClickable = true
            t.setOnClickListener { t.maxLines = if (t.maxLines == 5) Int.MAX_VALUE else 5 }
            aboutSlot.addView(t)
        }
        if (m == null) {
            if (text == null) aboutSlot.addView(UiKit.empty(act, tr("No details"), tr("The catalog addon did not describe this title.")))
            return
        }
        val det = m.details
        val facts = listOf(
            "Director" to det.director.joinToString(", "),
            "Writers" to det.writer.take(3).joinToString(", "),
            "Released" to (det.releaseInfo ?: ""),
            "Runtime" to (det.runtime ?: ""),
            "Status" to (det.status?.let { tr(it) } ?: ""),
            "Seasons" to (if (isMovie) "" else m.seasons.size.takeIf { it > 0 }?.toString() ?: ""),
            "Country" to (det.country ?: ""),
            "Language" to (det.language ?: ""),
            "Awards" to (det.awards ?: ""),
        ).filter { it.second.isNotEmpty() }
        if (facts.isNotEmpty()) {
            val card = UiKit.card(act)
            (card.layoutParams as ViewGroup.MarginLayoutParams).setMargins(dp(act, 16f), dp(act, 12f), dp(act, 16f), 0)
            for ((k, v) in facts) card.addView(UiKit.kv(act, tr(k), v))
            aboutSlot.addView(card)
        }
        if (det.cast.isNotEmpty()) {
            aboutSlot.addView(DiscoverUi.sectionHeader(act, tr("Cast")))
            val flow = FlowLayout(act, dp(act, 8f))
            flow.setPadding(dp(act, 16f), 0, dp(act, 16f), 0)
            for (p in det.cast.take(12)) flow.addView(DiscoverUi.pill(act, p, AppTheme.text(), AppTheme.inner()))
            aboutSlot.addView(flow)
        }
    }

    // ---- episodes ----------------------------------------------------------------------------------------------------

    /** Episodes already asked for (or brought in) by an earlier request. */
    private fun requestedEpisodes(): Map<EpisodeKey, TitleState> {
        val out = HashMap<EpisodeKey, TitleState>()
        for (r in AcquisitionPipeline.store(act).all().filter { it.imdbId == preview.id }) {
            val st = when (r.status) {
                RequestStatus.DONE -> TitleState.IN_LIBRARY
                RequestStatus.FAILED -> continue
                RequestStatus.SEARCHING -> TitleState.REQUESTED
                else -> TitleState.DOWNLOADING
            }
            for (e in r.wanted) if (out[e] != TitleState.IN_LIBRARY) out[e] = st
        }
        return out
    }

    private fun released(v: Video) = !RequestText.isFuture(v.released, today)

    private fun renderEpisodes() {
        episodesSlot.removeAllViews()
        val m = meta
        if (m == null || m.seasons.isEmpty()) {
            episodesSlot.addView(UiKit.error(act, tr("No episodes found"), tr("The catalog addon did not list episodes for this series."),
                tr("Try again")) { d.pop(); d.openTitle(preview) }.apply { (layoutParams as ViewGroup.MarginLayoutParams).setMargins(dp(act, 16f), dp(act, 8f), dp(act, 16f), 0) })
            return
        }
        if (season < 0) season = m.seasons.lastOrNull { s -> m.episodesOf(s).any { released(it) } } ?: m.seasons.first()
        episodesSlot.addView(DiscoverUi.sectionHeader(act, tr("Episodes"), R.drawable.ic_tv))

        val quick = UiKit.row(act)
        quick.setPadding(dp(act, 16f), 0, dp(act, 16f), dp(act, 4f))
        fun quickChip(label: String, pick: () -> Collection<EpisodeKey>) {
            val c = UiKit.chip(act, tr(label), false)
            c.setOnClickListener {
                selected.clear()
                selected.addAll(pick())
                renderEpisodeList()
            }
            quick.addView(c, UiKit.chipLp(act))
        }
        fun keys(vs: List<Video>) = vs.filter { released(it) }.map { EpisodeKey(it.season, it.episode) }
        quickChip("All released") { keys(m.videos.filter { it.season > 0 }) }
        quickChip("Latest season") { m.seasons.lastOrNull { s -> m.episodesOf(s).any { released(it) } }?.let { keys(m.episodesOf(it)) } ?: emptyList() }
        quickChip("First season") { keys(m.episodesOf(m.seasons.firstOrNull { it > 0 } ?: m.seasons.first())) }
        quickChip("Not requested yet") { val have = requestedEpisodes().keys; keys(m.videos.filter { it.season > 0 }).filter { it !in have } }
        quickChip("Clear") { emptyList() }
        episodesSlot.addView(hint(tr("Quick choices")).apply { setPadding(dp(act, 18f), 0, dp(act, 16f), dp(act, 4f)) })
        episodesSlot.addView(UiKit.chipScroller(act, quick))

        val seasons = UiKit.row(act)
        seasons.setPadding(dp(act, 16f), dp(act, 6f), dp(act, 16f), dp(act, 4f))
        val ordered = m.seasons.filter { it > 0 } + m.seasons.filter { it == 0 }
        val chipViews = HashMap<Int, TextView>()
        for (s in ordered) {
            val c = UiKit.chip(act, if (s == 0) tr("Specials") else trf("Season {0}", s), s == season)
            chipViews[s] = c
            c.setOnClickListener {
                season = s
                chipViews.forEach { (k, v) -> UiKit.styleChip(act, v, k == season) }
                renderEpisodeList()
            }
            seasons.addView(c, UiKit.chipLp(act))
        }
        episodesSlot.addView(UiKit.chipScroller(act, seasons))
        episodesSlot.addView(UiKit.column(act).apply { tag = "list" })
        renderEpisodeList()
    }

    private fun renderEpisodeList() {
        val m = meta ?: return
        val list = episodesSlot.findViewWithTag<LinearLayout>("list") ?: return
        list.removeAllViews()
        downloadButtons = ArrayList()
        list.setPadding(dp(act, 16f), 0, dp(act, 16f), 0)
        list.addView(selectionBar())

        val eps = m.episodesOf(season)
        val have = requestedEpisodes()
        val selectable = eps.filter { released(it) }.map { EpisodeKey(it.season, it.episode) }
        val seasonCard = UiKit.row(act)
        seasonCard.setPadding(0, dp(act, 8f), 0, dp(act, 4f))
        val all = CheckBox(act)
        all.text = trf("Whole season ({0} released)", selectable.size)
        all.setTextColor(AppTheme.text())
        all.buttonTintList = android.content.res.ColorStateList.valueOf(AppTheme.accent())
        all.minHeight = dp(act, 48f)
        all.isChecked = selectable.isNotEmpty() && selected.containsAll(selectable)
        all.isEnabled = selectable.isNotEmpty()
        all.setOnClickListener {
            if (all.isChecked) selected.addAll(selectable) else selected.removeAll(selectable.toSet())
            renderEpisodeList()
        }
        seasonCard.addView(all, LinearLayout.LayoutParams(0, -2, 1f))
        if (season > 0 && selectable.isNotEmpty()) {
            val pack = UiKit.outline(act, tr("Season pack")) { d.openReleases(preview, EpisodeKey(season, 0)) }
            pack.contentDescription = trf("Pick a release for season {0}", season)
            seasonCard.addView(pack, LinearLayout.LayoutParams(-2, dp(act, 44f)))
        }
        list.addView(seasonCard)

        for (e in eps) list.addView(episodeRow(e, have[EpisodeKey(e.season, e.episode)]))
        if (eps.size > 6) list.addView(selectionBar().apply { setPadding(0, dp(act, 12f), 0, 0) })
        updateSelection()
    }

    private fun selectionBar(): View {
        val bar = UiKit.column(act)
        val t = UiKit.caption(act, "")
        t.setPadding(dp(act, 2f), dp(act, 6f), 0, dp(act, 6f))
        selectionText = t
        bar.addView(t)
        val b = UiKit.primary(act, "") { submitEpisodes() }
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_download, 0, 0, 0)
        b.compoundDrawablePadding = dp(act, 8f)
        tint(b, AppTheme.onAccent())
        downloadButtons.add(b)
        bar.addView(b, LinearLayout.LayoutParams(-1, dp(act, 52f)))
        return bar
    }

    private fun updateSelection() {
        val noSource = AddonStore.list(act, AddonRole.STREAM).isEmpty()
        for (b in downloadButtons) {
            b.text = if (selected.isEmpty()) tr("Choose episodes") else trf("Download {0} episodes", selected.size)
            b.isEnabled = selected.isNotEmpty() && !noSource
        }
        selectionText?.text = if (selected.isEmpty()) tr("Tick episodes, a whole season, or use a quick choice.")
        else RequestText.summarize(selected.toList())
    }

    private fun episodeRow(e: Video, state: TitleState?): View {
        val key = EpisodeKey(e.season, e.episode)
        val out = released(e)
        val row = UiKit.row(act)
        row.gravity = Gravity.TOP
        row.setPadding(0, dp(act, 6f), 0, dp(act, 6f))
        row.minimumHeight = dp(act, 56f)
        val box = CheckBox(act)
        box.buttonTintList = android.content.res.ColorStateList.valueOf(AppTheme.accent())
        box.isChecked = key in selected
        box.isEnabled = out
        box.contentDescription = trf("Episode {0}", e.episode) + (e.title?.let { ", $it" } ?: "")
        row.addView(box, LinearLayout.LayoutParams(dp(act, 48f), dp(act, 48f)))
        val c = UiKit.column(act)
        c.setPadding(dp(act, 4f), dp(act, 4f), dp(act, 4f), 0)
        val title = UiKit.text(act, "${e.episode}. ${e.title ?: trf("Episode {0}", e.episode)}", 14f, if (out) AppTheme.text() else AppTheme.textMuted(), UiKit.MEDIUM)
        title.maxLines = 2
        c.addView(title)
        val sub = ArrayList<String>()
        e.released?.let { formatDate(it)?.let { s -> sub.add(s) } }
        if (!out) sub.add(tr("Not released yet"))
        if (sub.isNotEmpty()) c.addView(UiKit.caption(act, sub.joinToString(" · ")))
        if (state != null) c.addView(UiKit.badge(act, DiscoverUi.stateText(state), DiscoverUi.stateColor(state)), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(act, 4f) })
        e.overview?.let {
            val o = UiKit.caption(act, it)
            o.maxLines = 2
            o.ellipsize = TextUtils.TruncateAt.END
            o.setPadding(0, dp(act, 2f), 0, 0)
            c.addView(o)
        }
        row.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
        if (out) row.addView(DiscoverUi.iconButton(act, R.drawable.ic_search, trf("Pick a release for episode {0}", e.episode), AppTheme.textSecondary()) {
            d.openReleases(preview, key)
        })
        val toggle = {
            if (box.isChecked) selected.add(key) else selected.remove(key)
            updateSelection()
        }
        box.setOnClickListener { toggle() }
        if (out) {
            c.isClickable = true
            c.setOnClickListener { box.isChecked = !box.isChecked; toggle() }
        }
        return row
    }

    private fun formatDate(iso: String): String? = try {
        val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso.take(10)) ?: return null
        SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(d)
    } catch (_: Exception) { null }

    private fun submitEpisodes() {
        if (selected.isEmpty()) return
        val wanted = selected.toList().sortedWith(compareBy({ it.season }, { it.episode }))
        d.bg {
            val r = AcquisitionPipeline.request(act, preview, wanted)
            d.ui {
                val fresh = r.createdAt == r.updatedAt
                Toast.makeText(act, if (fresh) trf("Requested {0} episodes: they will download on their own", wanted.size) else tr("Already in your requests"), Toast.LENGTH_SHORT).show()
                selected.clear()
                renderHead()
                renderEpisodeList()
            }
        }
    }

    // ---- more like this ----------------------------------------------------------------------------------------------

    private fun loadSimilar() {
        val genre = preview.genres.firstOrNull() ?: return
        d.bg {
            val (shelf, options) = d.repo.genres(preview.type) ?: return@bg
            val g = options.firstOrNull { it.equals(genre, ignoreCase = true) } ?: return@bg
            val s = shelf.copy(genre = g)
            val rows = (d.repo.cachedRow(s)?.takeIf { d.repo.isFresh(s) } ?: d.repo.row(s)).filter { it.id != preview.id }.take(15)
            d.ui {
                if (closed || rows.isEmpty()) return@ui
                similarSlot.removeAllViews()
                similarSlot.addView(DiscoverUi.sectionHeader(act, tr("More like this")) { d.openBrowse(s, tr(g)) })
                val line = UiKit.row(act)
                line.gravity = Gravity.TOP
                line.setPadding(dp(act, 16f), dp(act, 4f), dp(act, 6f), 0)
                val w = dp(act, 108f)
                for (m in rows) line.addView(DiscoverUi.posterCard(act, m, d.repo.stateOf(m.id), w) { d.openTitle(m) },
                    LinearLayout.LayoutParams(w, -2).apply { marginEnd = dp(act, 10f) })
                similarSlot.addView(UiKit.chipScroller(act, line))
            }
        }
    }
}
