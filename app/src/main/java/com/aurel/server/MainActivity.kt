package com.aurel.server

import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.aurel.server.runtime.RuntimeHolder
import com.aurel.server.runtime.ServiceState
import com.aurel.server.server.ServerService
import com.aurel.server.server.ServerSettings
import com.aurel.server.ui.Palette
import com.aurel.server.ui.ServiceCard
import com.aurel.server.ui.ServiceCardModel
import com.aurel.server.ui.Ui
import java.net.Inet4Address
import java.net.NetworkInterface

/** Dashboard: one card per managed service plus the API/token and storage cards. */
class MainActivity : ComponentActivity() {
    private lateinit var ui: Ui
    private lateinit var content: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private var renderQueued = false
    private var unregister: (() -> Unit)? = null
    private var tokenVisible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }
        ui = Ui(this)
        window.statusBarColor = Palette.BG
        window.navigationBarColor = Palette.BG
        content = ui.vertical(16)
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Palette.BG); isFillViewport = true
            addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
        ContextCompat.startForegroundService(this, Intent(this, ServerService::class.java))
        render()
    }

    override fun onStart() {
        super.onStart()
        unregister = RuntimeHolder.get(this).addListener { scheduleRender() }
        render()
    }

    override fun onStop() {
        unregister?.invoke(); unregister = null
        super.onStop()
    }

    /** Progress callbacks are frequent: coalesce into at most ~4 redraws per second. */
    private fun scheduleRender() {
        if (renderQueued) return
        renderQueued = true
        handler.postDelayed({ renderQueued = false; render() }, 250)
    }

    private fun render() {
        content.removeAllViews()
        val head = ui.vertical()
        head.addView(ui.text("Aurel Server", 28f, bold = true))
        head.addView(ui.text("Jellyfin, torrents and downloads — running on this device", 13f, Palette.MUTED))
        content.addView(head)
        content.addView(ui.spacer(16))

        val lan = lanAddress()
        val supervisor = RuntimeHolder.get(this)
        val cards = ServiceCard(this, ui) { status, kind ->
            when (kind) {
                ServiceCardModel.Kind.START -> {
                    ContextCompat.startForegroundService(this, Intent(this, ServerService::class.java))
                    RuntimeHolder.setEnabled(this, status.id, true)
                }
                ServiceCardModel.Kind.STOP -> RuntimeHolder.setEnabled(this, status.id, false)
                ServiceCardModel.Kind.OPEN -> openUrl(ServiceCardModel.openUrl(status.id, status.port))
                ServiceCardModel.Kind.LOGS -> showLogs(status.name, status.id)
            }
        }
        supervisor.list().forEach { s ->
            content.addView(cards.build(s, lan?.let { "http://$it:${s.port}" }))
        }
        content.addView(apiCard(lan))
        content.addView(storageCard())
        content.addView(ui.text("Debug build · services are downloaded on first start", 11f, Palette.MUTED).apply { gravity = Gravity.CENTER })
    }

    private fun apiCard(lan: String?): LinearLayout {
        val settings = ServerSettings(this)
        val card = ui.card()
        val head = ui.horizontal()
        head.addView(ui.text("Server API", 18f, bold = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(ui.chip("Active", Palette.OK))
        card.addView(head)
        card.addView(ui.spacer(8))
        card.addView(ui.text("http://${lan ?: "<device-ip>"}:${settings.port}/api/v1", 13f, Palette.ACCENT, mono = true))
        card.addView(ui.spacer(8))
        card.addView(ui.text("Access token", 12f, Palette.MUTED))
        card.addView(ui.text(if (tokenVisible) settings.token else "•".repeat(24), 12f, Palette.TEXT, mono = true))
        card.addView(ui.spacer(10))
        val row = ui.horizontal()
        row.addView(ui.button(if (tokenVisible) "Hide" else "Show", false) { tokenVisible = !tokenVisible; render() })
        row.addView(ui.button("Copy", false) {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Aurel token", settings.token))
            Toast.makeText(this, "Token copied", Toast.LENGTH_SHORT).show()
        })
        card.addView(row)
        if (Build.VERSION.SDK_INT >= 23 && !getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) {
            card.addView(ui.spacer(12))
            card.addView(ui.text("Android may stop the server when the screen is off. Allow it to run in the background:", 12f, Palette.WARN))
            card.addView(ui.spacer(8))
            card.addView(ui.button("Allow background activity", true) {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            })
        }
        return card
    }

    private fun storageCard(): LinearLayout {
        val layout = RuntimeHolder.layout(this)
        val card = ui.card()
        card.addView(ui.text("Storage", 18f, bold = true))
        card.addView(ui.spacer(8))
        val freeGb = layout.root.usableSpace / 1_000_000_000.0
        card.addView(ui.text("Free space: %.1f GB".format(freeGb), 13f, if (freeGb < 1.0) Palette.WARN else Palette.TEXT))
        card.addView(ui.text("Downloads: ${layout.downloads.path}", 11f, Palette.MUTED, mono = true))
        return card
    }

    private fun showLogs(name: String, id: String) {
        val lines = RuntimeHolder.get(this).logs(id, 200)
        val tv = ui.text(if (lines.isEmpty()) "No log lines yet." else lines.joinToString("\n"), 11f, Palette.TEXT, mono = true).apply {
            setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8)); setTextIsSelectable(true)
        }
        AlertDialog.Builder(this).setTitle("$name log").setView(ScrollView(this).apply { addView(tv) })
            .setPositiveButton("Close", null).show()
    }

    private fun openUrl(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (e: Exception) { Toast.makeText(this, "No browser found", Toast.LENGTH_SHORT).show() }
    }

    private fun lanAddress(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    } catch (e: Exception) { null }
}
