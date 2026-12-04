package com.aurel.server

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.aurel.server.server.ServerService
import com.aurel.server.server.ServerSettings
import com.aurel.server.jellyfin.JellyfinConnector
import com.aurel.server.jellyfin.JellyfinResult
import com.aurel.server.jellyfin.JellyfinSettings
import com.aurel.server.jellyfin.JellyfinServerInfo
import com.aurel.server.jellyfin.JellyfinLibrary
import com.aurel.server.transmission.TransmissionRpcClient
import com.aurel.server.transmission.TransmissionResult
import com.aurel.server.transmission.TransmissionSettings
import com.aurel.server.transmission.TransmissionSession
import com.aurel.server.transmission.TransmissionTorrent
import com.aurel.server.download.AtomicJsonDownloadStore
import com.aurel.server.download.DownloadJob
import com.aurel.server.download.DownloadStatus
import java.net.HttpURLConnection
import java.net.URL
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale

/**
 * Redesigned native dashboard shell.
 * Runtime services remain clearly marked as integrating until real process
 * supervision is connected; the UI never fabricates service health.
 */
class MainActivity : ComponentActivity() {
    private val bg = Color.rgb(9, 15, 23)
    private val surface = Color.rgb(17, 27, 39)
    private val raised = Color.rgb(23, 36, 50)
    private val line = Color.rgb(39, 56, 72)
    private val ink = Color.rgb(241, 247, 251)
    private val muted = Color.rgb(148, 166, 181)
    private val cyan = Color.rgb(0, 207, 220)
    private val green = Color.rgb(64, 211, 153)
    private val amber = Color.rgb(245, 184, 89)

    private lateinit var settings: ServerSettings
    private val jellyfinSettings by lazy(LazyThreadSafetyMode.NONE) { JellyfinSettings(this) }
    private val transmissionSettings by lazy(LazyThreadSafetyMode.NONE) { TransmissionSettings(this) }
    private var transmissionBusy = false
    private var transmissionStatus = "Not configured"
    private var transmissionStatusColor = 0
    private var transmissionSession: TransmissionSession? = null
    private var transmissionTorrents: List<TransmissionTorrent> = emptyList()
    private var jellyfinBusy = false
    private var jellyfinStatus = "Not configured"
    private var jellyfinStatusColor = 0
    private var jellyfinServerInfo: JellyfinServerInfo? = null
    private var jellyfinLibraries: List<JellyfinLibrary> = emptyList()
    private val downloadStore by lazy(LazyThreadSafetyMode.NONE) { AtomicJsonDownloadStore(filesDir) }
    private lateinit var page: LinearLayout
    private lateinit var rootContainer: LinearLayout
    private lateinit var navigationBar: View
    private var tab = 0
    private var serverRequested = false
    private var apiReachable: Boolean? = null
    private var apiCheckInFlight = false
    private val statusRefreshHandler = Handler(Looper.getMainLooper())
    private val statusRefreshRunnable = object : Runnable {
        override fun run() {
            refreshApiStatus()
            statusRefreshHandler.postDelayed(this, 5_000L)
        }
    }
    private var revealToken = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = ServerSettings(this)
        serverRequested = getPreferences(MODE_PRIVATE).getBoolean("server_requested", false)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0

        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }
        rootContainer.addView(topBar(), LinearLayout.LayoutParams(-1, dp(68)))
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(0, 0, 0, dp(12))
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(20))
        }
        scroll.addView(page, ViewGroup.LayoutParams(-1, -2))
        rootContainer.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        navigationBar = bottomBar()
        rootContainer.addView(navigationBar, LinearLayout.LayoutParams(-1, dp(76)))
        setContentView(rootContainer)
        render()
    }

    override fun onResume() {
        super.onResume()
        if (::page.isInitialized) {
            render()
            refreshApiStatus()
            statusRefreshHandler.removeCallbacks(statusRefreshRunnable)
            statusRefreshHandler.postDelayed(statusRefreshRunnable, 5_000L)
        }
    }

    override fun onPause() {
        statusRefreshHandler.removeCallbacks(statusRefreshRunnable)
        super.onPause()
    }

    private fun topBar(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        row.addView(TextView(this).apply {
            text = "A"
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(5, 20, 28))
            background = shape(cyan, 14)
        }, LinearLayout.LayoutParams(dp(42), dp(42)))
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), 0, 0, 0)
            addView(txt("AUREL", 15f, ink, true))
            addView(txt("SERVER CONTROL", 9f, muted, true))
        }
        row.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(pill("LOCAL", cyan))
        return row
    }

    private fun bottomBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(8), dp(8), dp(10))
            background = shape(surface, 22)
        }
        listOf("⌂" to "Home", "⇩" to "Downloads", "▤" to "Library", "⚙" to "Settings")
            .forEachIndexed { index, item ->
                val active = tab == index
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    isClickable = true
                    isFocusable = true
                    background = if (active) shape(Color.rgb(25, 58, 67), 15) else null
                    setOnClickListener { tab = index; render(); refreshNavigation() }
                }
                cell.addView(txt(item.first, 21f, if (active) cyan else muted, true).apply { gravity = Gravity.CENTER })
                cell.addView(txt(item.second, 10f, if (active) ink else muted, active).apply { gravity = Gravity.CENTER })
                bar.addView(cell, LinearLayout.LayoutParams(0, dp(56), 1f))
            }
        return bar
    }

    private fun refreshNavigation() {
        rootContainer.removeView(navigationBar)
        navigationBar = bottomBar()
        rootContainer.addView(navigationBar, LinearLayout.LayoutParams(-1, dp(76)))
    }

    private fun render() {
        page.removeAllViews()
        when (tab) {
            0 -> overview()
            1 -> downloads()
            2 -> library()
            else -> settingsPage()
        }
    }

    private fun overview() {
        page.addView(txt("YOUR MEDIA, UNDER CONTROL.", 10f, cyan, true))
        page.addView(txt("Everything in one place.", 27f, ink, true, 3))
        page.addView(txt("A local-first media server built around your device.", 13f, muted, false, 16))

        val hero = panel(GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.rgb(13, 65, 77), Color.rgb(17, 39, 56), Color.rgb(20, 31, 47))
        ).apply { cornerRadius = dp(24).toFloat() })
        hero.addView(txt("AUREL SERVER", 10f, Color.rgb(146, 231, 235), true, 9))
        val apiLabel = when (apiReachable) { true -> "Control API online"; false -> "Control API offline"; null -> "Checking control API…" }
        val apiColor = if (apiReachable == true) green else amber
        hero.addView(txt(apiLabel, 22f, ink, true, 5))
        hero.addView(txt(
            when (apiReachable) {
                true -> "The local health endpoint responded successfully."
                false -> "No response from the local health endpoint. Start the server to make it available."
                null -> "Checking the local health endpoint before reporting server status."
            },
            12f, Color.rgb(190, 213, 222), false, 14
        ))
        hero.addView(statusLine("HTTP health check · 127.0.0.1:" + settings.port, if (apiReachable == true) "ONLINE" else if (apiReachable == false) "OFFLINE" else "CHECKING", apiColor))
        hero.addView(button(if (apiReachable == true) "Stop control API" else "Start control API", true) {
            if (apiReachable == true) stopServer() else startServer()
        })
        page.addView(hero, params(-1, -2, 0, 18))

        val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        stats.addView(metric("02", "Media components", "Jellyfin + Transmission"), LinearLayout.LayoutParams(0, dp(112), 1f))
        stats.addView(metric(loadDownloads()?.count { it.status == DownloadStatus.DOWNLOADING }?.toString() ?: "!", "Active downloads", "From local saved queue"), LinearLayout.LayoutParams(0, dp(112), 1f).apply { marginStart = dp(10) })
        page.addView(stats, params(-1, -2, 0, 18))

        heading("Services", "CONNECTED COMPONENTS")
        page.addView(service("Jellyfin", "External media server · HTTP API", "8096", "External connection integration in progress", "JF"))
        page.addView(service("Transmission", "Torrent transfers and RPC control", "9091", "Runtime integration in progress", "TR"), params(-1, -2, 0, 10))

        heading("System", "DEVICE SNAPSHOT")
        val info = panel()
        val free = filesDir.usableSpace.coerceAtLeast(0L)
        info.addView(infoRow("Storage", if (free > 0) String.format(Locale.US, "%.1f GB available", free / 1_000_000_000.0) else "Unavailable"))
        info.addView(separator())
        info.addView(infoRow("Platform", "Android · Kotlin"))
        info.addView(separator())
        info.addView(infoRow("Network", lanAddress() ?: "Local address unavailable"))
        page.addView(info)
        page.addView(txt("Built for local-first media management.", 11f, muted, false, 16).apply { gravity = Gravity.CENTER })
    }

    private fun downloads() {
        val jobs = loadDownloads()
        val active = jobs?.count { it.status == DownloadStatus.DOWNLOADING } ?: 0
        val completed = jobs?.count { it.status == DownloadStatus.COMPLETED } ?: 0
        page.addView(txt("TRANSFER CENTER", 10f, cyan, true))
        page.addView(txt("Downloads", 28f, ink, true, 5))
        page.addView(txt("Your persisted local queue. Transfer controls appear when the worker is connected.", 13f, muted, false, 18))
        val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        stats.addView(metric(if (jobs == null) "!" else active.toString(), "Active", "Saved queue state"), LinearLayout.LayoutParams(0, dp(104), 1f))
        stats.addView(metric(if (jobs == null) "!" else completed.toString(), "Completed", "Saved queue state"), LinearLayout.LayoutParams(0, dp(104), 1f).apply { marginStart = dp(10) })
        page.addView(stats, params(-1, -2, 0, 18))
        heading("Download engines", "LOCAL WORKERS")
        page.addView(engine("Direct HTTP", "Durable queue and resumable transfer worker", "Foreground service worker connected", green, "HTTP"))
        val direct = panel()
        direct.addView(txt("New direct HTTP download", 14f, ink, true, 8))
        val source = EditText(this).apply {
            setSingleLine(true); textSize = 13f; setTextColor(ink); setHintTextColor(muted)
            hint = "https://example.com/video.mp4"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            background = shape(raised, 12); setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        direct.addView(source, params(-1, dp(46), 0, 8))
        val fileName = EditText(this).apply {
            setSingleLine(true); textSize = 13f; setTextColor(ink); setHintTextColor(muted)
            hint = "Output file name, e.g. video.mp4"
            background = shape(raised, 12); setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        direct.addView(fileName, params(-1, dp(46), 0, 8))
        direct.addView(button("Add to download queue", true) {
            try {
                DownloadJob.create(source.text.toString(), fileName.text.toString())
                val intent = Intent(this, ServerService::class.java).apply {
                    action = ServerService.ACTION_DOWNLOAD_ENQUEUE
                    putExtra(ServerService.EXTRA_DOWNLOAD_URL, source.text.toString())
                    putExtra(ServerService.EXTRA_DOWNLOAD_NAME, fileName.text.toString())
                }
                ContextCompat.startForegroundService(this, intent)
                Toast.makeText(this, "Download added to the local queue", Toast.LENGTH_SHORT).show()
                source.text.clear(); fileName.text.clear()
            } catch (error: Exception) {
                Toast.makeText(this, error.message ?: "Invalid download request", Toast.LENGTH_LONG).show()
            }
        })
        page.addView(direct, params(-1, -2, 0, 18))
        page.addView(engine("Torrent", "Transmission RPC and infoHash routing", "Connection status is shown below", amber, "TOR"))
        heading("Transmission RPC", "EXTERNAL TORRENT ENGINE")
        val rpc = panel()
        rpc.addView(statusLine("RPC connection", if (transmissionBusy) "CHECKING" else transmissionStatus.uppercase(Locale.US), if (transmissionBusy) amber else if (transmissionStatusColor != 0) transmissionStatusColor else amber))
        val endpoint = EditText(this).apply {
            setSingleLine(true); textSize = 13f; setTextColor(ink); setHintTextColor(muted)
            hint = "http://127.0.0.1:9091/transmission/rpc"; setText(transmissionSettings.endpoint)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            background = shape(raised, 12); setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        rpc.addView(txt("RPC endpoint", 11f, muted, true, 5))
        rpc.addView(endpoint, params(-1, dp(46), 0, 8))
        val username = EditText(this).apply {
            setSingleLine(true); textSize = 13f; setTextColor(ink); setHintTextColor(muted)
            hint = "Username (optional)"; setText(transmissionSettings.username)
            background = shape(raised, 12); setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        rpc.addView(txt("Username", 11f, muted, true, 5))
        rpc.addView(username, params(-1, dp(46), 0, 8))
        val password = EditText(this).apply {
            setSingleLine(true); textSize = 13f; setTextColor(ink); setHintTextColor(muted)
            hint = if (transmissionSettings.hasPassword) "Password saved securely · enter to replace" else "Password (optional)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            background = shape(raised, 12); setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        rpc.addView(txt("Password", 11f, muted, true, 5))
        rpc.addView(password, params(-1, dp(46), 0, 10))
        rpc.addView(button(if (transmissionBusy) "Connecting…" else "Save and test RPC", true) {
            if (!transmissionBusy) connectTransmission(endpoint.text.toString(), username.text.toString(), password.text.toString())
        })
        if (endpoint.text.toString().startsWith("http://", true)) rpc.addView(txt("HTTP does not encrypt RPC traffic. Use HTTPS or a trusted local network, especially when authentication is enabled.", 10f, amber, false, 5))
        if (transmissionSettings.hasPassword) rpc.addView(button("Forget saved RPC password", false) {
            transmissionSettings.clearPassword(); transmissionStatus = "Password removed"; transmissionStatusColor = amber; render()
        })
        if (transmissionSession != null) {
            rpc.addView(separator())
            rpc.addView(infoRow("Transmission version", transmissionSession!!.version))
            rpc.addView(infoRow("Download directory", transmissionSession!!.downloadDirectory))
            rpc.addView(txt("Live torrents · " + transmissionTorrents.size, 13f, ink, true, 8))
            rpc.addView(button("Refresh torrent list", false) { refreshTransmissionTorrents() }, params(-1, dp(42), 0, 8))
            if (transmissionTorrents.isEmpty()) rpc.addView(txt("No torrents returned by Transmission.", 11f, muted, false))
            transmissionTorrents.forEach { torrent ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(7), dp(8), dp(7)) }
                details.addView(txt(torrent.name, 12f, ink, true, 3))
                details.addView(txt(String.format(Locale.US, "%.1f%% · ↓ %s/s · ↑ %s/s", torrent.percentDone * 100.0, formatBytes(torrent.rateDownload), formatBytes(torrent.rateUpload)), 10f, muted, false))
                row.addView(details, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(button(if (torrent.status == 0) "Start" else "Stop", false) {
                    if (!transmissionBusy) setTorrentRunning(torrent.id, torrent.status == 0)
                })
                rpc.addView(row)
                rpc.addView(separator())
            }
        }
        page.addView(rpc, params(-1, -2, 0, 18))
        heading("Queue", "PERSISTED ACTIVITY")
        page.addView(button("Refresh queue status", false) { render() }, params(-1, dp(42), 0, 8))
        when {
            jobs == null -> {
                val error = panel()
                error.addView(txt("Queue unavailable", 16f, ink, true, 6))
                error.addView(txt("The local queue could not be read. Existing data was not changed. Check app storage before retrying.", 12f, amber, false))
                page.addView(error)
            }
            jobs.isEmpty() -> {
                val empty = panel()
                empty.gravity = Gravity.CENTER
                empty.setPadding(dp(22), dp(28), dp(22), dp(28))
                empty.addView(txt("⇩", 34f, cyan, true, 8).apply { gravity = Gravity.CENTER })
                empty.addView(txt("Nothing in your queue yet", 17f, ink, true, 7).apply { gravity = Gravity.CENTER })
                empty.addView(txt("New direct HTTP jobs will appear here after the enqueue and worker flow is connected.", 12f, muted, false).apply {
                    gravity = Gravity.CENTER
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                })
                page.addView(empty)
            }
            else -> jobs.sortedByDescending { it.updatedAtEpochMs }.forEach { job ->
                page.addView(downloadCard(job), params(-1, -2, 0, 10))
            }
        }
        page.addView(txt("Queue records are read from app-private storage. A saved DOWNLOADING state is not proof of an active worker process.", 10f, muted, false, 14))
    }

    private fun connectTransmission(endpoint: String, username: String, enteredPassword: String) {
        if (endpoint.isBlank()) { Toast.makeText(this, "Enter a Transmission RPC address", Toast.LENGTH_SHORT).show(); return }
        transmissionBusy = true; transmissionStatus = "Connecting"; render()
        Thread {
            var session: TransmissionSession? = null
            var torrents: List<TransmissionTorrent> = emptyList()
            var failure: String? = null
            try {
                transmissionSettings.save(endpoint, username, enteredPassword)
                val secret = if (enteredPassword.isNotEmpty()) enteredPassword else transmissionSettings.password()
                val client = TransmissionRpcClient(endpoint, username, secret)
                when (val result = client.sessionGet()) {
                    is TransmissionResult.Ok -> { session = result.value; when (val list = client.torrents()) {
                        is TransmissionResult.Ok -> torrents = list.value
                        is TransmissionResult.Failure -> failure = list.message
                    } }
                    is TransmissionResult.Failure -> failure = result.message
                }
            } catch (_: Exception) { failure = "Could not save Transmission settings securely" }
            runOnUiThread {
                transmissionBusy = false; transmissionSession = session; transmissionTorrents = torrents
                if (session != null && failure == null) { transmissionStatus = "Connected"; transmissionStatusColor = green }
                else { transmissionStatus = failure ?: "Connection failed"; transmissionStatusColor = amber }
                render(); Toast.makeText(this, transmissionStatus, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun refreshTransmissionTorrents() {
        if (transmissionBusy) return
        transmissionBusy = true; render()
        Thread {
            val client = TransmissionRpcClient(transmissionSettings.endpoint, transmissionSettings.username, transmissionSettings.password())
            val result = client.torrents()
            runOnUiThread {
                transmissionBusy = false
                when (result) {
                    is TransmissionResult.Ok -> { transmissionTorrents = result.value; transmissionStatus = "Connected"; transmissionStatusColor = green }
                    is TransmissionResult.Failure -> { transmissionStatus = result.message; transmissionStatusColor = amber }
                }
                render()
            }
        }.start()
    }
    private fun setTorrentRunning(id: Int, start: Boolean) {
        if (transmissionBusy) return
        transmissionBusy = true; render()
        Thread {
            val client = TransmissionRpcClient(transmissionSettings.endpoint, transmissionSettings.username, transmissionSettings.password())
            val action = if (start) client.start(listOf(id)) else client.stop(listOf(id))
            val list = if (action is TransmissionResult.Ok) client.torrents() else null
            runOnUiThread {
                transmissionBusy = false
                if (list is TransmissionResult.Ok) { transmissionTorrents = list.value; transmissionStatus = "Connected"; transmissionStatusColor = green }
                else if (action is TransmissionResult.Failure) { transmissionStatus = action.message; transmissionStatusColor = amber }
                else if (list is TransmissionResult.Failure) { transmissionStatus = list.message; transmissionStatusColor = amber }
                render()
            }
        }.start()
    }
    private fun loadDownloads(): List<DownloadJob>? = try {
        downloadStore.list()
    } catch (_: Exception) {
        null
    }

    private fun downloadCard(job: DownloadJob): View {
        val card = panel()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(txt(job.fileName, 14f, ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        val stateColor = when (job.status) {
            DownloadStatus.COMPLETED -> green
            DownloadStatus.FAILED -> Color.rgb(255, 112, 112)
            DownloadStatus.DOWNLOADING -> cyan
            DownloadStatus.PAUSED, DownloadStatus.QUEUED -> amber
        }
        row.addView(pill(job.status.wireValue.uppercase(Locale.US), stateColor))
        card.addView(row)
        val progress = job.progressPercent?.let { "$it% · " } ?: ""
        val total = job.totalBytes?.let { formatBytes(it) } ?: "size unknown"
        card.addView(txt("$progress${formatBytes(job.bytesDownloaded)} of $total", 11f, muted, false, 7))
        when (job.status) {
            DownloadStatus.DOWNLOADING -> card.addView(button("Pause", false) { sendDownloadAction(ServerService.ACTION_DOWNLOAD_PAUSE, job.id) })
            DownloadStatus.QUEUED, DownloadStatus.PAUSED -> card.addView(button("Start", false) { sendDownloadAction(ServerService.ACTION_DOWNLOAD_START, job.id) })
            DownloadStatus.FAILED -> card.addView(button("Retry", false) { sendDownloadAction(ServerService.ACTION_DOWNLOAD_RETRY, job.id) })
            DownloadStatus.COMPLETED -> Unit
        }
        if (job.status == DownloadStatus.FAILED && !job.errorCode.isNullOrBlank()) {
            card.addView(txt("Error: ${job.errorCode}", 10f, Color.rgb(255, 145, 145), false, 4))
        }
        return card
    }

    private fun sendDownloadAction(action: String, id: String) {
        val intent = Intent(this, ServerService::class.java).apply {
            this.action = action
            putExtra(ServerService.EXTRA_DOWNLOAD_ID, id)
        }
        ContextCompat.startForegroundService(this, intent)
        Toast.makeText(this, if (action == ServerService.ACTION_DOWNLOAD_PAUSE) "Pausing download" else "Updating download", Toast.LENGTH_SHORT).show()
    }
    private fun formatBytes(value: Long): String {
        if (value < 1024L) return "$value B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var amount = value.toDouble()
        var index = -1
        do {
            amount /= 1024.0
            index++
        } while (amount >= 1024.0 && index < units.lastIndex)
        return String.format(Locale.US, "%.1f %s", amount, units[index])
    }

    private fun library() {
        page.addView(txt("MEDIA COLLECTION", 10f, cyan, true))
        page.addView(txt("Library", 28f, ink, true, 5))
        page.addView(txt("Connect to your existing Jellyfin server. Playback and transcoding remain managed by Jellyfin.", 13f, muted, false, 18))
        val hero = panel()
        hero.addView(txt("JELLYFIN · EXTERNAL SERVER", 10f, cyan, true, 8))
        hero.addView(txt(jellyfinServerInfo?.name ?: "Your personal media space.", 21f, ink, true, 6))
        hero.addView(txt("Enter the server address and API key. The key is encrypted with Android Keystore and is never shown again after saving.", 12f, muted, false, 12))
        hero.addView(statusLine("Connection", if (jellyfinBusy) "CHECKING" else jellyfinStatus.uppercase(Locale.US), if (jellyfinBusy) amber else if (jellyfinStatusColor != 0) jellyfinStatusColor else amber))
        val address = EditText(this).apply {
            setSingleLine(true); textSize = 13f; setTextColor(ink); setHintTextColor(muted)
            hint = "http://192.168.1.10:8096"; setText(jellyfinSettings.baseUrl)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            background = shape(raised, 12); setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        hero.addView(txt("Jellyfin server URL", 11f, muted, true, 5))
        hero.addView(address, params(-1, dp(48), 0, 10))
        val key = EditText(this).apply {
            setSingleLine(true); textSize = 13f; setTextColor(ink); setHintTextColor(muted)
            hint = if (jellyfinSettings.hasApiKey) "API key saved securely · enter to replace" else "Jellyfin API key"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            background = shape(raised, 12); setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        hero.addView(txt("API key", 11f, muted, true, 5))
        hero.addView(key, params(-1, dp(48), 0, 10))
        hero.addView(button(if (jellyfinBusy) "Connecting…" else "Save and test connection", true) {
            if (!jellyfinBusy) connectJellyfin(address.text.toString(), key.text.toString())
        })
        if (jellyfinSettings.baseUrl.startsWith("http://", true)) {
            hero.addView(txt("HTTP is not encrypted. Use HTTPS when connecting over an untrusted network; HTTP is intended for trusted local networks.", 10f, amber, false, 4))
        }
        if (jellyfinSettings.hasApiKey) {
            hero.addView(button("Forget saved API key", false) {
                jellyfinSettings.clear(); jellyfinStatus = "Credentials removed"; jellyfinStatusColor = amber
                jellyfinServerInfo = null; jellyfinLibraries = emptyList(); render()
            })
        }
        page.addView(hero, params(-1, -2, 0, 18))
        if (jellyfinServerInfo != null) {
            heading("Your libraries", "JELLYFIN COLLECTIONS")
            if (jellyfinLibraries.isEmpty()) {
                page.addView(panel().apply { addView(txt("No virtual folders were returned by Jellyfin.", 12f, muted, false)) })
            } else jellyfinLibraries.forEach { lib ->
                val card = panel()
                card.addView(txt(lib.name, 15f, ink, true, 4))
                card.addView(txt((lib.type ?: "Mixed collection") + " · " + lib.locations.size + " media paths", 11f, muted, false))
                page.addView(card, params(-1, -2, 0, 8))
            }
            page.addView(button("Request Jellyfin library scan", false) { refreshJellyfinLibraries() }, params(-1, dp(46), 0, 18))
        }
        heading("Organizer", "LIBRARY PIPELINE")
        val organizer = panel()
        organizer.addView(infoRow("Completed downloads", "Import stage pending"))
        organizer.addView(separator())
        organizer.addView(infoRow("File organization", "Rules and collision handling pending"))
        organizer.addView(separator())
        organizer.addView(infoRow("Library refresh", "Next integration step"))
        page.addView(organizer)
    }

    private fun refreshJellyfinLibraries() {
        if (jellyfinBusy) return
        val url = jellyfinSettings.baseUrl
        val key = jellyfinSettings.apiKey()
        if (url.isBlank() || key.isNullOrBlank()) return
        jellyfinBusy = true; jellyfinStatus = "Requesting library scan"; render()
        Thread {
            val connector = JellyfinConnector(url, key)
            var loaded: List<JellyfinLibrary>? = null
            var failure: String? = null
            when (val scan = connector.refresh()) {
                is JellyfinResult.Ok -> when (val folders = connector.libraries()) {
                    is JellyfinResult.Ok -> loaded = folders.value
                    is JellyfinResult.Failure -> failure = folders.message
                }
                is JellyfinResult.Failure -> failure = scan.message
            }
            runOnUiThread {
                jellyfinBusy = false
                if (loaded != null) { jellyfinLibraries = loaded!!; jellyfinStatus = "Scan requested"; jellyfinStatusColor = green }
                else { jellyfinStatus = failure ?: "Library refresh failed"; jellyfinStatusColor = amber }
                render(); Toast.makeText(this, jellyfinStatus, Toast.LENGTH_LONG).show()
            }
        }.start()
    }
    private fun connectJellyfin(url: String, enteredKey: String) {
        if (url.isBlank()) { Toast.makeText(this, "Enter a Jellyfin server address", Toast.LENGTH_SHORT).show(); return }
        jellyfinBusy = true; jellyfinStatus = "Connecting"; render()
        Thread {
            var info: JellyfinServerInfo? = null
            var libraries: List<JellyfinLibrary> = emptyList()
            var failure: String? = null
            try {
                if (enteredKey.isNotBlank()) jellyfinSettings.save(url, enteredKey) else jellyfinSettings.updateUrl(url)
                val storedKey = jellyfinSettings.apiKey()
                if (storedKey.isNullOrBlank()) {
                    val public = JellyfinConnector(url, "").serverInfo()
                    failure = when (public) {
                        is JellyfinResult.Ok -> "Server found (${public.value.name}); add an API key to authenticate"
                        is JellyfinResult.Failure -> public.message
                    }
                } else {
                    val connector = JellyfinConnector(url, storedKey)
                    when (val result = connector.validateConnection()) {
                        is JellyfinResult.Ok -> { info = result.value; when (val found = connector.libraries()) {
                            is JellyfinResult.Ok -> libraries = found.value
                            is JellyfinResult.Failure -> failure = found.message
                        } }
                        is JellyfinResult.Failure -> failure = result.message
                    }
                }
            } catch (_: Exception) { failure = "Could not save Jellyfin settings securely" }
            runOnUiThread {
                jellyfinBusy = false; jellyfinServerInfo = info; jellyfinLibraries = libraries
                if (info != null && failure == null) { jellyfinStatus = "Connected"; jellyfinStatusColor = green }
                else { jellyfinStatus = failure ?: "Connection failed"; jellyfinStatusColor = amber }
                render()
                Toast.makeText(this, jellyfinStatus, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun settingsPage() {
        page.addView(txt("PREFERENCES", 10f, cyan, true))
        page.addView(txt("Settings", 28f, ink, true, 5))
        page.addView(txt("Your server, network access and local data.", 13f, muted, false, 18))
        heading("Control API", "NETWORK")
        val api = panel()
        api.addView(infoRow("API version", "v1"))
        api.addView(separator())
        api.addView(infoRow("Port", settings.port.toString()))
        api.addView(separator())
        api.addView(txt("Base URL", 11f, muted, true, 5))
        api.addView(txt("http://" + (lanAddress() ?: "<device-ip>") + ":" + settings.port + "/api/v1", 12f, cyan, true, 10))
        api.addView(txt("Bearer token", 11f, muted, true, 5))
        api.addView(txt(if (revealToken) settings.token else "••••••••••••••••••••••••", 12f, ink, true, 10))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(button(if (revealToken) "Hide token" else "Reveal token", false) {
            revealToken = !revealToken
            render()
        }, LinearLayout.LayoutParams(0, dp(46), 1f))
        actions.addView(button("Copy token", false) {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Aurel Server API token", settings.token))
            Toast.makeText(this, "API token copied", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(8) })
        api.addView(actions)
        page.addView(api, params(-1, -2, 0, 8))
        page.addView(txt("Android 15+ limits data-sync foreground services to six hours per 24 hours. If the system stops Aurel in the background, reopen the app to start the control API again.", 10f, amber, false, 16))
        heading("Application", "ABOUT AUREL")
        val about = panel()
        about.addView(infoRow("Product", "Aurel-Server"))
        about.addView(separator())
        about.addView(infoRow("Platform", "Android · Kotlin-first"))
        about.addView(separator())
        about.addView(infoRow("Storage strategy", "Local-first"))
        about.addView(separator())
        about.addView(infoRow("Arr integrations", "Not included"))
        page.addView(about)
        page.addView(txt("Keep your API token private. Use the API only on a trusted network until secure remote transport is configured.", 11f, muted, false, 14))
    }

    private fun metric(value: String, title: String, detail: String): View {
        val card = panel()
        card.addView(txt(value, 25f, cyan, true, 2))
        card.addView(txt(title, 12f, ink, true, 4))
        card.addView(txt(detail, 10f, muted, false))
        return card
    }

    private fun service(name: String, description: String, port: String, state: String, code: String): View {
        val card = panel()
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(TextView(this).apply {
            text = code; textSize = 12f; typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER; setTextColor(cyan); background = shape(Color.rgb(23, 57, 67), 13)
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), 0, 0, 0)
            addView(txt(name, 16f, ink, true, 3))
            addView(txt(description, 10f, muted, false))
        }
        row.addView(block, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(pill("SETUP", amber))
        card.addView(row)
        card.addView(separator())
        card.addView(infoRow("Local port", port))
        card.addView(txt(state, 11f, amber, true, 12))
        card.addView(button("Runtime setup", false) {
            Toast.makeText(this, "$name integration is not connected yet.", Toast.LENGTH_LONG).show()
        })
        return card
    }

    private fun engine(name: String, detail: String, state: String, color: Int, code: String): View {
        val card = panel()
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(TextView(this).apply {
            text = code; textSize = 10f; typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER; setTextColor(cyan); background = shape(Color.rgb(23, 57, 67), 11)
        }, LinearLayout.LayoutParams(dp(48), dp(42)))
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), 0, 0, 0)
            addView(txt(name, 14f, ink, true, 3))
            addView(txt(detail, 10f, muted, false))
        }
        row.addView(block, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(row)
        card.addView(txt(state, 11f, color, true, 0).apply { setPadding(0, dp(12), 0, 0) })
        return card
    }

    private fun heading(title: String, eyebrow: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(9))
        }
        row.addView(txt(title, 17f, ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(txt(eyebrow, 9f, muted, true))
        page.addView(row, params(-1, -2, 0, 8))
    }

    private fun panel(background: android.graphics.drawable.Drawable? = shape(surface, 20)): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            this.background = background
        }

    private fun infoRow(title: String, value: String): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(txt(title, 12f, muted, false), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(txt(value, 12f, ink, true))
        return row
    }

    private fun statusLine(title: String, value: String, color: Int): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(txt(title, 12f, muted, false), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(pill(value, color))
        return row
    }

    private fun separator(): View = View(this).apply {
        setBackgroundColor(line)
        layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply {
            topMargin = dp(11); bottomMargin = dp(11)
        }
    }

    private fun txt(value: String, size: Float, color: Int, bold: Boolean, bottom: Int = 0): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
            includeFontPadding = true
            if (bottom > 0) setPadding(0, 0, 0, dp(bottom))
        }

    private fun pill(value: String, color: Int): TextView = TextView(this).apply {
        text = value
        textSize = 9f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(color)
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(6), dp(10), dp(6))
        background = shape(Color.argb(30, Color.red(color), Color.green(color), Color.blue(color)), 30)
    }

    private fun button(title: String, primary: Boolean, action: () -> Unit): TextView =
        TextView(this).apply {
            text = title
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minHeight = dp(46)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setTextColor(if (primary) Color.rgb(5, 22, 29) else ink)
            background = shape(if (primary) cyan else raised, 14)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    private fun shape(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    private fun params(width: Int, height: Int, top: Int, bottom: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(width, height).apply {
            if (top > 0) topMargin = dp(top)
            if (bottom > 0) bottomMargin = dp(bottom)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun startServer() {
        val intent = Intent(this, ServerService::class.java).setAction(ServerService.ACTION_START_API)
        ContextCompat.startForegroundService(this, intent)
        serverRequested = true
        apiReachable = null
        getPreferences(MODE_PRIVATE).edit().putBoolean("server_requested", true).apply()
        render()
        refreshApiStatus()
        Toast.makeText(this, "Starting Aurel control API", Toast.LENGTH_SHORT).show()
    }

    private fun stopServer() {
        val intent = Intent(this, ServerService::class.java).setAction(ServerService.ACTION_STOP_API)
        ContextCompat.startForegroundService(this, intent)
        serverRequested = false
        apiReachable = null
        getPreferences(MODE_PRIVATE).edit().putBoolean("server_requested", false).apply()
        render()
        refreshApiStatus()
        Toast.makeText(this, "Stopping Aurel control API", Toast.LENGTH_SHORT).show()
    }

    /** The UI reports the API as online only after the real local health route responds. */
    private fun refreshApiStatus() {
        if (apiCheckInFlight) return
        apiCheckInFlight = true
        Thread {
            try { Thread.sleep(if (serverRequested) 500L else 250L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
            val reachable = try {
                val connection = URL("http://127.0.0.1:" + settings.port + "/api/v1/health").openConnection() as HttpURLConnection
                connection.connectTimeout = 900
                connection.readTimeout = 900
                connection.requestMethod = "GET"
                try { connection.responseCode == 200 } finally { connection.disconnect() }
            } catch (_: Exception) {
                false
            }
            runOnUiThread {
                apiCheckInFlight = false
                apiReachable = reachable
                serverRequested = reachable
                getPreferences(MODE_PRIVATE).edit().putBoolean("server_requested", reachable).apply()
                if (tab == 0) render()
            }
        }.start()
    }

    private fun lanAddress(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
            ?.hostAddress
    } catch (_: Exception) { null }
}
