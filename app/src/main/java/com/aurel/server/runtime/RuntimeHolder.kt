package com.aurel.server.runtime

import android.content.Context

/** Process-wide access to the supervisor, shared by the dashboard and the foreground service. */
object RuntimeHolder {
    @Volatile private var supervisor: ServiceSupervisor? = null
    @Volatile private var layout: RuntimeLayout? = null

    fun layout(context: Context): RuntimeLayout = layout ?: synchronized(this) {
        layout ?: RuntimeLayout(context.applicationContext.filesDir).also { layout = it }
    }

    fun get(context: Context): ServiceSupervisor = supervisor ?: synchronized(this) {
        supervisor ?: create(context.applicationContext).also { supervisor = it }
    }

    private fun create(app: Context): ServiceSupervisor {
        val l = layout(app)
        val keepLibs: () -> Set<String> = {
            app.assets.open("jellyfin-runtime-libs.txt").bufferedReader().readLines().filter { it.isNotBlank() }.toSet()
        }
        val abi = { android.os.Build.SUPPORTED_ABIS.contains("arm64-v8a") }
        return RuntimeSupervisor(listOf(
            JellyfinService(l, RuntimeInstaller(l), keepLibs, abi),
            TransmissionService(l, TermuxInstaller(), abi),
        ))
    }

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("aurel_runtime", Context.MODE_PRIVATE)

    fun isEnabled(c: Context, id: String) = prefs(c).getBoolean("enabled.$id", false)

    /** Remembers the user's choice so the service comes back after the app/service restarts. */
    fun setEnabled(c: Context, id: String, enabled: Boolean) {
        prefs(c).edit().putBoolean("enabled.$id", enabled).apply()
        if (enabled) get(c).start(id) else get(c).stop(id)
    }

    fun restoreAutostart(c: Context) {
        val s = get(c)
        s.list().filter { isEnabled(c, it.id) }.forEach { s.start(it.id) }
    }
}
