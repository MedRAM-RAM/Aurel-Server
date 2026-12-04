package com.aurel.server.runtime

import java.io.File

enum class ServiceState { NOT_INSTALLED, INSTALLING, STOPPED, STARTING, RUNNING, FAILED }

data class ServiceStatus(
    val id: String,
    val name: String,
    val state: ServiceState,
    /** Short human-readable detail (error, install step). Never contains secrets. */
    val detail: String? = null,
    val progressPercent: Int? = null,
    val port: Int? = null,
)

/** Everything needed to start one native process. */
data class LaunchSpec(val command: List<String>, val env: Map<String, String>, val workDir: File)

/** In-process control surface shared by the dashboard and (later) the HTTP API. */
interface ServiceSupervisor {
    fun list(): List<ServiceStatus>
    fun status(id: String): ServiceStatus?
    /** Installs the runtime if needed, then starts the service. Returns immediately. */
    fun start(id: String)
    fun stop(id: String)
    fun logs(id: String, maxLines: Int = 200): List<String>
    /** Registers a listener called on every state change; returns an unregister function. */
    fun addListener(listener: () -> Unit): () -> Unit
    fun stopAll()
}

object ServiceIds {
    const val JELLYFIN = "jellyfin"
    const val TRANSMISSION = "transmission"
}
