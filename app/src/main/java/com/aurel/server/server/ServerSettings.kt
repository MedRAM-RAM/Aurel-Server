package com.aurel.server.server

import android.content.Context
import java.security.SecureRandom

class ServerSettings(context: Context) {
    private val prefs = context.getSharedPreferences("aurel_server", Context.MODE_PRIVATE)
    val port: Int get() = prefs.getInt("port", 8787)
    val token: String
        get() = prefs.getString("token", null) ?: newToken().also {
            prefs.edit().putString("token", it).apply()
        }

    private fun newToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
