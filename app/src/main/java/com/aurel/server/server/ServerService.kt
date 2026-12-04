package com.aurel.server.server

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.aurel.server.R
import com.aurel.server.storage.AtomicMediaRequestStore
import com.aurel.server.MainActivity
import com.aurel.server.runtime.RuntimeHolder
import com.aurel.server.runtime.ServiceState
import android.app.PendingIntent
import android.os.PowerManager

class ServerService : Service() {
    private var api: ApiServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var unregister: (() -> Unit)? = null

    private fun notification(text: String) = NotificationCompat.Builder(this, "aurel_server")
        .setContentTitle("Aurel Server")
        .setContentText(text)
        .setSmallIcon(android.R.drawable.stat_notify_sync)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)))
        .setOngoing(true).build()

    private fun summary(): String {
        val running = RuntimeHolder.get(this).list().filter { it.state == ServiceState.RUNNING }.map { it.name }
        return if (running.isEmpty()) "Server API active" else running.joinToString(" · ") + " running"
    }

    private fun refreshNotification() {
        getSystemService(NotificationManager::class.java).notify(8787, notification(summary()))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        startForeground(8787, notification(summary()))
        if (wakeLock == null) {
            // Keeps the CPU awake so Jellyfin and downloads continue with the screen off.
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aurel:server").apply { setReferenceCounted(false); acquire() }
        }
        if (unregister == null) unregister = RuntimeHolder.get(this).addListener { refreshNotification() }
        if (api == null) {
            val settings = ServerSettings(this)
            api = ApiServer(settings.port, settings.token, AtomicMediaRequestStore(filesDir)).also { it.start() }
        }
        RuntimeHolder.restoreAutostart(this)
        return START_STICKY
    }

    override fun onDestroy() {
        unregister?.invoke(); unregister = null
        RuntimeHolder.get(this).stopAll()
        wakeLock?.let { if (it.isHeld) it.release() }; wakeLock = null
        api?.stop()
        api = null
        super.onDestroy()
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
