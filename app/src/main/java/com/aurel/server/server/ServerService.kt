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

class ServerService : Service() {
    private var api: ApiServer? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        startForeground(8787, NotificationCompat.Builder(this, "aurel_server")
            .setContentTitle("Aurel Server")
            .setContentText("Server runtime is active")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true).build())
        if (api == null) {
            val settings = ServerSettings(this)
            api = ApiServer(settings.port, settings.token, AtomicMediaRequestStore(filesDir)).also { it.start() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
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
