package com.aurel.server.ui

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import com.aurel.server.runtime.ServiceIds
import com.aurel.server.runtime.ServiceState
import com.aurel.server.runtime.ServiceStatus

/** Pure presentation rules, kept separate so they can be unit-tested. */
object ServiceCardModel {
    data class Action(val label: String, val primary: Boolean, val kind: Kind)
    enum class Kind { START, STOP, OPEN, LOGS }

    fun chip(state: ServiceState): Pair<String, Int> = when (state) {
        ServiceState.NOT_INSTALLED -> "Not installed" to Palette.MUTED
        ServiceState.INSTALLING -> "Installing" to Palette.WARN
        ServiceState.STOPPED -> "Stopped" to Palette.MUTED
        ServiceState.STARTING -> "Starting" to Palette.WARN
        ServiceState.RUNNING -> "Running" to Palette.OK
        ServiceState.FAILED -> "Failed" to Palette.ERR
    }

    fun actions(s: ServiceStatus): List<Action> = buildList {
        when (s.state) {
            ServiceState.NOT_INSTALLED -> add(Action("Install & start", true, Kind.START))
            ServiceState.STOPPED, ServiceState.FAILED -> add(Action(if (s.state == ServiceState.FAILED) "Retry" else "Start", true, Kind.START))
            ServiceState.INSTALLING, ServiceState.STARTING, ServiceState.RUNNING -> add(Action("Stop", false, Kind.STOP))
        }
        if (s.state == ServiceState.RUNNING) add(Action("Open", true, Kind.OPEN))
        add(Action("Logs", false, Kind.LOGS))
    }

    fun subtitle(id: String, port: Int?) = when (id) {
        ServiceIds.JELLYFIN -> "Media server · port ${port ?: 8096}"
        ServiceIds.TRANSMISSION -> "Torrent downloads · port ${port ?: 9091} (this device only)"
        else -> ""
    }

    fun progressText(s: ServiceStatus): String? =
        if (s.state == ServiceState.INSTALLING) "Downloading runtime… ${s.progressPercent ?: 0}%" else null

    /** Where the Open button goes (always the device itself; the LAN address is shown separately). */
    fun openUrl(id: String, port: Int?): String = when (id) {
        ServiceIds.TRANSMISSION -> "http://127.0.0.1:${port ?: 9091}/transmission/web/"
        else -> "http://127.0.0.1:${port ?: 8096}/"
    }
}

class ServiceCard(
    private val ctx: Context,
    private val ui: Ui,
    private val onAction: (ServiceStatus, ServiceCardModel.Kind) -> Unit,
) {
    fun build(s: ServiceStatus, lanUrl: String?): LinearLayout {
        val card = ui.card()
        val accent = if (s.id == ServiceIds.JELLYFIN) 0xFFAA5CC3.toInt() else 0xFFD2403B.toInt()
        val header = ui.horizontal()
        header.addView(ui.badge(s.name.take(1), accent))
        val titles = ui.vertical()
        titles.addView(ui.text(s.name, 18f, bold = true))
        titles.addView(ui.text(ServiceCardModel.subtitle(s.id, s.port), 12f, Palette.MUTED))
        header.addView(titles, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val (label, color) = ServiceCardModel.chip(s.state)
        header.addView(ui.chip(label, color))
        card.addView(header)

        ServiceCardModel.progressText(s)?.let { t ->
            card.addView(ui.spacer(12))
            card.addView(ui.text(t, 13f, Palette.TEXT))
            card.addView(ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100; progress = s.progressPercent ?: 0; isIndeterminate = s.progressPercent == null
                progressDrawable.setTint(Palette.ACCENT)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ui.dp(8)).apply { topMargin = ui.dp(6) }
            })
        }
        s.detail?.let {
            card.addView(ui.spacer(8))
            card.addView(ui.text(it, 12f, if (s.state == ServiceState.FAILED) Palette.ERR else Palette.MUTED))
        }
        if (s.state == ServiceState.RUNNING && lanUrl != null && s.id == ServiceIds.JELLYFIN) {
            card.addView(ui.spacer(8))
            card.addView(ui.text("On your network: $lanUrl", 13f, Palette.ACCENT, mono = true))
        }
        card.addView(ui.spacer(14))
        val row = ui.horizontal()
        ServiceCardModel.actions(s).forEach { a ->
            row.addView(ui.button(a.label, a.primary) { onAction(s, a.kind) })
        }
        card.addView(row)
        card.visibility = View.VISIBLE
        return card
    }
}
