package com.aurel.server.runtime

import org.json.JSONObject
import java.io.File

/** Pure builders for the native process command lines and environments. */
object LaunchSpecs {
    const val JELLYFIN_PORT = 8096
    const val TRANSMISSION_RPC_PORT = 9091
    const val TRANSMISSION_PEER_PORT = 51413

    fun jellyfin(l: RuntimeLayout): LaunchSpec {
        val prefix = l.prefix
        val libPath = listOf(File(prefix, "lib"), File(prefix, "opt/jellyfin/lib")).joinToString(":") { it.path }
        val env = linkedMapOf(
            "HOME" to l.home.path,
            "TMPDIR" to File(l.home, "tmp").path,
            "DOTNET_ROOT" to File(prefix, "lib/dotnet").path,
            "PATH" to listOf(File(prefix, "lib/dotnet"), File(prefix, "opt/jellyfin/bin")).joinToString(":") { it.path } + ":/system/bin",
            "LD_LIBRARY_PATH" to libPath,
            "OPENSSL_CONF" to File(prefix, "etc/tls/openssl.cnf").takeIf { it.exists() }?.path.orEmpty().ifEmpty { "/dev/null" },
            "DOTNET_SYSTEM_NET_HTTP_USESOCKETSHTTPHANDLER" to "1",
            "DOTNET_gcServer" to "0",
            "DOTNET_gcConcurrent" to "1",
            "DOTNET_GCHighMemPercent" to "80",
            "DOTNET_ThreadPool_MinThreads" to "4",
            "DOTNET_ThreadPool_MaxThreads" to "48",
            "DOTNET_DefaultStackSize" to "2097152",
            "COMPlus_DefaultStackSize" to "2097152",
            "DOTNET_EnableWriteXorExecute" to "0",
            "DOTNET_TieredPGO" to "0",
        )
        File(prefix, "etc/tls/cert.pem").takeIf { it.exists() }?.let {
            env["SSL_CERT_FILE"] = it.path
            env["SSL_CERT_DIR"] = it.parent!!
        }
        val cmd = listOf(
            l.dotnet.path, l.jellyfinDll.path, "--nonetchange",
            "--ffmpeg", l.ffmpeg.path,
            "--datadir", l.jellyfinData.path,
            "--configdir", l.jellyfinConfig.path,
            "--cachedir", l.jellyfinCache.path,
            "--logdir", l.jellyfinLog.path,
        )
        return LaunchSpec(cmd, env, l.home)
    }

    fun transmission(l: RuntimeLayout): LaunchSpec {
        val env = mapOf(
            "HOME" to l.home.path,
            "TMPDIR" to File(l.home, "tmp").path,
            "LD_LIBRARY_PATH" to File(l.txPrefix, "lib").path,
            "PATH" to File(l.txPrefix, "bin").path + ":/system/bin",
            "SSL_CERT_FILE" to File(l.txPrefix, "etc/tls/cert.pem").path,
        )
        val cmd = listOf(l.transmissionDaemon.path, "-f", "-g", l.transmissionConfig.path)
        return LaunchSpec(cmd, env, l.home)
    }

    /**
     * settings.json for the daemon: RPC only on loopback, our download folders. Existing keys the
     * user set elsewhere are preserved; ours are always enforced. Written before every start
     * because the daemon rewrites the file on exit.
     */
    fun transmissionSettings(existing: String?, l: RuntimeLayout): String {
        val json = try { if (existing.isNullOrBlank()) JSONObject() else JSONObject(existing) } catch (e: Exception) { JSONObject() }
        json.put("rpc-enabled", true)
        json.put("rpc-bind-address", "127.0.0.1")
        json.put("rpc-port", TRANSMISSION_RPC_PORT)
        json.put("rpc-authentication-required", false)
        json.put("rpc-whitelist-enabled", true)
        json.put("rpc-whitelist", "127.0.0.1")
        json.put("rpc-host-whitelist-enabled", false)
        json.put("download-dir", l.downloads.path)
        json.put("incomplete-dir", l.incomplete.path)
        json.put("incomplete-dir-enabled", true)
        json.put("peer-port", TRANSMISSION_PEER_PORT)
        json.put("watch-dir-enabled", false)
        json.put("lpd-enabled", false)
        return json.toString(2)
    }
}
