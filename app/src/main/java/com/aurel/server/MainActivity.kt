package com.aurel.server

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.aurel.server.server.ServerService
import com.aurel.server.server.ServerSettings

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }
        val settings = ServerSettings(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 32)
        }
        root.addView(TextView(this).apply { text = "Aurel Server"; textSize = 28f })
        root.addView(TextView(this).apply { text = "Kotlin server runtime · local-first media management"; textSize = 14f })
        root.addView(TextView(this).apply {
            text = "API: http://<device-ip>:" + settings.port + "/api/v1\nAccess token: " + settings.token + "\nKeep this token private."
            textSize = 13f
        })
        root.addView(Button(this).apply {
            text = "Start server"
            setOnClickListener {
                ContextCompat.startForegroundService(this@MainActivity, Intent(this@MainActivity, ServerService::class.java))
            }
        })
        root.addView(Button(this).apply {
            text = "Stop server"
            setOnClickListener { stopService(Intent(this@MainActivity, ServerService::class.java)) }
        })
        setContentView(root)
    }
}
