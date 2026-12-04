package com.aurel.server.server

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.aurel.server.R
import com.aurel.server.storage.AtomicMediaRequestStore
import com.aurel.server.download.DownloadEngine

class ServerService : Service() {
    private var api: ApiServer? = null
    private var downloads: DownloadEngine? = null
    @Volatile private var latestStartId: Int = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        createChannel()
        startForeground(8787, NotificationCompat.Builder(this, "aurel_server")
            .setContentTitle("Aurel Server")
            .setContentText("Aurel background service is active")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true).build())
        val action = intent?.action
        val servicePrefs = getSharedPreferences("aurel_service_state", MODE_PRIVATE)
        val stoppingApi = action == ACTION_STOP_API
        if (action == ACTION_START_API) servicePrefs.edit().putBoolean("api_enabled", true).apply()
        if (stoppingApi) servicePrefs.edit().putBoolean("api_enabled", false).apply()
        val shouldRunApi = servicePrefs.getBoolean("api_enabled", false)
        if (downloads == null) downloads = DownloadEngine(filesDir) {
            val completedStartId = latestStartId
            Handler(Looper.getMainLooper()).post {
                if (latestStartId == completedStartId && api == null && downloads?.hasPendingWork() != true) {
                    stopSelfResult(completedStartId)
                }
            }
        }
        if (!stoppingApi && shouldRunApi && api == null) {
            runCatching {
                val settings = ServerSettings(this)
                ApiServer(settings.port, settings.token, AtomicMediaRequestStore(filesDir)).also { it.start() }
            }.onSuccess { api = it }
                .onFailure { error -> Toast.makeText(this, "Control API could not start: " + (error.message ?: "unknown error"), Toast.LENGTH_LONG).show() }
        }
        if (stoppingApi) {
            api?.stop()
            api = null
            if (downloads?.hasPendingWork() != true) {
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }
        val engine = downloads
        when (action) {
            ACTION_DOWNLOAD_ENQUEUE -> {
                val url = intent.getStringExtra(EXTRA_DOWNLOAD_URL).orEmpty()
                val name = intent.getStringExtra(EXTRA_DOWNLOAD_NAME).orEmpty()
                runCatching { engine?.enqueue(url, name) }.onFailure { error ->
                    Toast.makeText(this, error.message ?: "Download could not be queued", Toast.LENGTH_LONG).show()
                }
            }
            ACTION_DOWNLOAD_START -> intent.getStringExtra(EXTRA_DOWNLOAD_ID)?.let { engine?.start(it) }
            ACTION_DOWNLOAD_PAUSE -> intent.getStringExtra(EXTRA_DOWNLOAD_ID)?.let { engine?.pause(it) }
            ACTION_DOWNLOAD_RETRY -> intent.getStringExtra(EXTRA_DOWNLOAD_ID)?.let { engine?.retry(it) }
        }
        engine?.resumeQueued()
        return START_STICKY
    }

    /** Android 15+ enforces a six-hour daily limit for target-35 dataSync FGS. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        getSharedPreferences("aurel_service_state", MODE_PRIVATE)
            .edit().putBoolean("api_enabled", false).apply()
        downloads?.close()
        api?.stop()
        api = null
        stopSelf(startId)
    }

    override fun onDestroy() {
        downloads?.close()
        downloads = null
        api?.stop()
        api = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_API = "com.aurel.server.action.START_API"
        const val ACTION_STOP_API = "com.aurel.server.action.STOP_API"
        const val ACTION_DOWNLOAD_ENQUEUE = "com.aurel.server.action.DOWNLOAD_ENQUEUE"
        const val ACTION_DOWNLOAD_START = "com.aurel.server.action.DOWNLOAD_START"
        const val ACTION_DOWNLOAD_PAUSE = "com.aurel.server.action.DOWNLOAD_PAUSE"
        const val ACTION_DOWNLOAD_RETRY = "com.aurel.server.action.DOWNLOAD_RETRY"
        const val EXTRA_DOWNLOAD_URL = "download_url"
        const val EXTRA_DOWNLOAD_NAME = "download_name"
        const val EXTRA_DOWNLOAD_ID = "download_id"
    }
    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel("aurel_server", "Aurel Server", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }
}
