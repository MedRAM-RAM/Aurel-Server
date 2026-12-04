package com.aurel.server.runtime

import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Keeps the last N log lines of a process. */
class LogBuffer(private val capacity: Int = 500) {
    private val lines = ArrayDeque<String>()
    @Synchronized fun add(line: String) { if (lines.size == capacity) lines.removeFirst(); lines.addLast(line) }
    @Synchronized fun last(n: Int): List<String> = lines.toList().takeLast(n)
    @Synchronized fun lastLine(): String? = lines.lastOrNull()
}

/**
 * Owns the lifecycle of one [ManagedService]: install -> launch -> health wait -> run -> stop,
 * with bounded automatic restart when the process dies unexpectedly.
 */
class ServiceRunner(
    private val service: ManagedService,
    private val onChange: () -> Unit,
    private val launcher: (LaunchSpec) -> Process = ::launchProcess,
    private val pollMs: Long = 1_000,
    private val restartDelaysMs: List<Long> = listOf(5_000, 15_000, 45_000),
) {
    val log = LogBuffer()
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "svc-${service.id}").apply { isDaemon = true } }

    @Volatile private var state = if (service.installed()) ServiceState.STOPPED else ServiceState.NOT_INSTALLED
    @Volatile private var detail: String? = null
    @Volatile private var progress: Int? = null
    @Volatile private var process: Process? = null
    @Volatile private var stopRequested = false
    @Volatile private var generation = 0

    fun status() = ServiceStatus(service.id, service.name, state, detail, progress, service.port)

    @Synchronized fun start() {
        if (state == ServiceState.INSTALLING || state == ServiceState.STARTING || state == ServiceState.RUNNING) return
        stopRequested = false
        val gen = ++generation
        set(if (service.installed()) ServiceState.STARTING else ServiceState.INSTALLING, null, null)
        worker.execute { runLifecycle(gen) }
    }

    fun stop() {
        synchronized(this) {
            stopRequested = true
            generation++
        }
        process?.let { p ->
            p.destroy()
            if (!p.waitFor(10, TimeUnit.SECONDS)) p.destroyForcibly()
        }
        process = null
        if (state != ServiceState.NOT_INSTALLED) set(if (service.installed()) ServiceState.STOPPED else ServiceState.NOT_INSTALLED, null, null)
    }

    private fun runLifecycle(gen: Int) {
        try {
            if (!service.installed()) {
                log.add("Installing ${service.name}…")
                service.install { done, total ->
                    if (gen == generation) { progress = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else null; onChange() }
                }
                if (gen != generation) return
                log.add("${service.name} installed")
            }
            var restarts = 0
            while (gen == generation) {
                set(ServiceState.STARTING, null, null)
                val spec = service.prepare()
                val p = launcher(spec)
                process = p
                pump(p)
                val reached = waitHealthy(p, gen)
                if (gen != generation) return
                if (reached) set(ServiceState.RUNNING, null, null) else {
                    val stillAlive = p.isAlive
                    val why = if (stillAlive) "Did not become ready in time" else "Exited during start-up: ${exitText(p)}"
                    if (stillAlive) p.destroyForcibly()
                    fail(why)
                    return
                }
                val code = p.waitFor()
                if (gen != generation || stopRequested) return
                log.add("Process exited with code $code")
                if (restarts >= restartDelaysMs.size) { fail("Stopped unexpectedly (exit code $code)"); return }
                set(ServiceState.STARTING, "Restarting after exit code $code", null)
                Thread.sleep(restartDelaysMs[restarts++])
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (e: Exception) {
            log.add("ERROR: ${e.javaClass.simpleName}: ${e.message}")
            if (gen == generation) fail(e.message ?: e.javaClass.simpleName, withLastLog = false)
        }
    }

    private fun waitHealthy(p: Process, gen: Int): Boolean {
        val deadline = System.currentTimeMillis() + service.startupTimeoutMs
        while (System.currentTimeMillis() < deadline && gen == generation) {
            if (!p.isAlive) return false
            if (service.healthy()) return true
            Thread.sleep(pollMs)
        }
        return false
    }

    private fun pump(p: Process) {
        Thread({
            try {
                BufferedReader(InputStreamReader(p.inputStream, Charsets.UTF_8)).forEachLine { log.add(it.take(500)) }
            } catch (_: Exception) { /* process ended */ }
        }, "log-${service.id}").apply { isDaemon = true }.start()
    }

    private fun exitText(p: Process) = try { "code ${p.exitValue()}" } catch (e: IllegalThreadStateException) { "running" }

    private fun fail(message: String, withLastLog: Boolean = true) {
        val last = if (withLastLog) log.lastLine()?.takeIf { it.isNotBlank() } else null
        set(ServiceState.FAILED, if (last != null) "$message — $last".take(300) else message, null)
    }

    @Synchronized private fun set(s: ServiceState, d: String?, pr: Int?) {
        state = s; detail = d; progress = pr; onChange()
    }

    fun shutdown() { stop(); worker.shutdownNow() }

    companion object {
        fun launchProcess(spec: LaunchSpec): Process {
            val pb = ProcessBuilder(spec.command).directory(spec.workDir).redirectErrorStream(true)
            pb.environment().putAll(spec.env)
            return pb.start()
        }
    }
}

class RuntimeSupervisor(private val services: List<ManagedService>, runnerFactory: ((ManagedService, () -> Unit) -> ServiceRunner)? = null) : ServiceSupervisor {
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    private val runners: Map<String, ServiceRunner> = services.associate { s ->
        s.id to (runnerFactory?.invoke(s, ::fireChanged) ?: ServiceRunner(s, ::fireChanged))
    }

    private fun fireChanged() = listeners.forEach { runCatching { it() } }

    override fun list() = services.map { runners.getValue(it.id).status() }
    override fun status(id: String) = runners[id]?.status()
    override fun start(id: String) { runners[id]?.start() }
    override fun stop(id: String) { runners[id]?.stop() }
    override fun logs(id: String, maxLines: Int) = runners[id]?.log?.last(maxLines).orEmpty()
    override fun addListener(listener: () -> Unit): () -> Unit { listeners += listener; return { listeners -= listener } }
    override fun stopAll() { runners.values.forEach { it.stop() } }
}
