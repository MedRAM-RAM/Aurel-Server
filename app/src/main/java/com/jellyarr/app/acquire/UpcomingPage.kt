package com.jellyarr.app.acquire

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import com.jellyarr.app.AppTheme
import com.jellyarr.app.UiKit
import com.jellyarr.app.acquire.DiscoverUi.dp
import com.jellyarr.app.acquire.DiscoverUi.tr
import com.termux.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** One episode on the calendar. */
data class CalendarEntry(val series: MetaPreview, val video: Video, val date: String, val requested: Boolean, val followed: Boolean)

/** Episodes of followed and requested series: what aired in the last two weeks and what airs in the next three months. */
class UpcomingPage(private val d: DiscoverView) {
    private val act = d.activity
    val view: LinearLayout = UiKit.column(act)
    private val list = UiKit.column(act)
    private var generation = 0
    private var loadedAt = 0L

    init {
        val scroll = ScrollView(act)
        list.setPadding(dp(act, 16f), dp(act, 4f), dp(act, 16f), dp(act, 120f))
        scroll.addView(list, ViewGroup.LayoutParams(-1, -2))
        view.addView(scroll, LinearLayout.LayoutParams(-1, -1))
    }

    fun load() {
        if (System.currentTimeMillis() - loadedAt < 60_000 && list.childCount > 0) return
        val gen = ++generation
        list.removeAllViews()
        list.addView(UiKit.loading(act, tr("Reading episode dates…")))
        d.bg {
            val entries = collect()
            d.ui {
                if (gen != generation) return@ui
                loadedAt = System.currentTimeMillis()
                render(entries)
            }
        }
    }

    private fun day(offset: Int): String {
        val c = Calendar.getInstance()
        c.add(Calendar.DAY_OF_YEAR, offset)
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.time)
    }

    private fun collect(): List<CalendarEntry> {
        val follows = AcquisitionPipeline.follows(act).all()
        val reqs = AcquisitionPipeline.store(act).all().filter { !it.isMovie && it.status != RequestStatus.FAILED }
        val series = LinkedHashMap<String, MetaPreview>()
        for (f in follows) series[f.imdbId] = MetaPreview(f.imdbId, "series", f.title, f.year, f.poster, null, null)
        for (r in reqs) series.putIfAbsent(r.imdbId, MetaPreview(r.imdbId, "series", r.title, r.year, r.poster, null, null))
        val wanted = reqs.groupBy { it.imdbId }.mapValues { (_, v) -> v.flatMap { it.wanted }.toSet() }
        val from = day(-14)
        val to = day(90)
        val out = ArrayList<CalendarEntry>()
        for ((id, p) in series) {
            val meta = d.repo.meta("series", id) ?: continue
            for (v in meta.videos) {
                val date = v.released?.take(10) ?: continue
                if (v.season <= 0 || date < from || date > to) continue
                out.add(CalendarEntry(p.copy(poster = p.poster ?: meta.preview.poster), v, date,
                    wanted[id]?.contains(EpisodeKey(v.season, v.episode)) == true, follows.any { it.imdbId == id }))
            }
        }
        return out.sortedWith(compareBy({ it.date }, { it.series.name }, { it.video.season }, { it.video.episode }))
    }

    private fun render(entries: List<CalendarEntry>) {
        list.removeAllViews()
        if (entries.isEmpty()) {
            list.addView(UiKit.empty(act, tr("Nothing on the calendar"),
                tr("Follow a series or request its episodes, and its air dates show up here.")))
            list.addView(UiKit.primary(act, tr("Browse series")) { d.browse("series") }, LinearLayout.LayoutParams(-1, dp(act, 48f)))
            return
        }
        val today = day(0)
        val aired = entries.filter { it.date < today }.reversed()
        val coming = entries.filter { it.date >= today }
        if (coming.isNotEmpty()) {
            list.addView(DiscoverUi.sectionHeader(act, tr("Coming up"), R.drawable.ic_calendar).apply { setPadding(0, dp(act, 4f), 0, 0) })
            var last = ""
            for (e in coming) {
                if (e.date != last) {
                    last = e.date
                    list.addView(UiKit.overline(act, dateLabel(e.date, today)).apply { setPadding(dp(act, 2f), dp(act, 12f), 0, dp(act, 6f)) })
                }
                list.addView(row(e, false))
            }
        }
        if (aired.isNotEmpty()) {
            list.addView(DiscoverUi.sectionHeader(act, tr("Recently aired"), R.drawable.ic_schedule).apply { setPadding(0, dp(act, 16f), 0, 0) })
            for (e in aired) list.addView(row(e, true))
        }
    }

    private fun dateLabel(date: String, today: String): String {
        if (date == today) return tr("Today")
        if (date == day(1)) return tr("Tomorrow")
        return try {
            val d0 = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date) ?: return date
            SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(d0)
        } catch (_: Exception) { date }
    }

    private fun row(e: CalendarEntry, aired: Boolean): View {
        val card = UiKit.card(act)
        card.setPadding(dp(act, 12f), dp(act, 10f), dp(act, 12f), dp(act, 10f))
        val r = UiKit.row(act)
        r.isClickable = true
        r.background = UiKit.rowRipple(act)
        r.addView(DiscoverUi.poster(act, e.series.poster, dp(act, 60f)), LinearLayout.LayoutParams(dp(act, 44f), dp(act, 66f)))
        val c = UiKit.column(act)
        c.setPadding(dp(act, 12f), 0, dp(act, 4f), 0)
        c.addView(UiKit.text(act, e.series.name, 14f, AppTheme.text(), UiKit.BOLD).apply { maxLines = 1 })
        val ep = EpisodeKey(e.video.season, e.video.episode).tag()
        c.addView(UiKit.caption(act, e.video.title?.let { "$ep · $it" } ?: ep).apply { maxLines = 2 })
        if (aired) c.addView(UiKit.caption(act, dateLabel(e.date, day(0))).apply { setTextColor(AppTheme.textMuted()) })
        r.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
        if (e.requested) r.addView(UiKit.badge(act, tr("Requested"), AppTheme.warning()))
        else if (e.followed) r.addView(DiscoverUi.icon(act, R.drawable.ic_bell_on, AppTheme.accent(), 18f).apply { contentDescription = tr("Following") })
        r.contentDescription = "${e.series.name}, $ep, ${dateLabel(e.date, day(0))}"
        r.setOnClickListener { d.openTitle(e.series) }
        card.addView(r)
        return card
    }
}
