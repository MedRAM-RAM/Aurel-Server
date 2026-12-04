package com.aurel.server.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private class FakeProcess(private val output: String = "") : Process() {
    private val done = CountDownLatch(1)
    @Volatile var code = 0
    fun die(c: Int) { if (done.count > 0) { code = c; done.countDown() } }
    override fun getInputStream(): InputStream = ByteArrayInputStream(output.toByteArray())
    override fun getOutputStream() = java.io.OutputStream.nullOutputStream()
    override fun getErrorStream(): InputStream = ByteArrayInputStream(ByteArray(0))
    override fun waitFor(): Int { done.await(); return code }
    override fun waitFor(t: Long, u: TimeUnit) = done.await(t, u)
    override fun exitValue(): Int { if (done.count > 0) throw IllegalThreadStateException(); return code }
    override fun destroy() = die(143)
    override fun destroyForcibly(): Process { die(137); return this }
    override fun isAlive() = done.count > 0
}

private class FakeService(var isInstalled: Boolean = false, var ok: () -> Boolean = { true }) : ManagedService {
    override val id = "fake"; override val name = "Fake"; override val port = 1
    override val startupTimeoutMs = 2_000L
    var installs = 0
    override fun installed() = isInstalled
    override fun install(progress: ProgressListener) { installs++; progress.onProgress(50, 100); progress.onProgress(100, 100); isInstalled = true }
    override fun prepare() = LaunchSpec(listOf("x"), emptyMap(), File("."))
    override fun healthy() = ok()
}

class ServiceRunnerTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitFor(runner: ServiceRunner, vararg states: ServiceState, ms: Long = 5_000) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (runner.status().state in states) return; Thread.sleep(10) }
        throw AssertionError("Expected $states but was ${runner.status()}")
    }

    @Test fun installsStartsRunsAndStops() {
        val svc = FakeService()
        val procs = mutableListOf<FakeProcess>()
        val changes = java.util.concurrent.atomic.AtomicInteger()
        val r = ServiceRunner(svc, { changes.incrementAndGet() }, { FakeProcess("hello\nworld\n").also { procs += it } }, pollMs = 5)
        assertEquals(ServiceState.NOT_INSTALLED, r.status().state)
        r.start()
        waitFor(r, ServiceState.RUNNING)
        assertEquals(1, svc.installs)
        assertTrue(changes.get() > 2)
        Thread.sleep(100)
        assertEquals(listOf("hello", "world"), r.log.last(10).filter { it == "hello" || it == "world" })
        r.stop()
        assertEquals(ServiceState.STOPPED, r.status().state)
        assertTrue(!procs[0].isAlive)
        r.shutdown()
    }

    @Test fun startingTwiceDoesNotLaunchTwoProcesses() {
        val svc = FakeService(isInstalled = true)
        val count = java.util.concurrent.atomic.AtomicInteger()
        val r = ServiceRunner(svc, {}, { count.incrementAndGet(); FakeProcess() }, pollMs = 5)
        r.start(); r.start(); waitFor(r, ServiceState.RUNNING); r.start()
        assertEquals(1, count.get()); r.shutdown()
    }

    @Test fun exitDuringStartupFailsWithLastLogLine() {
        val svc = FakeService(isInstalled = true, ok = { false })
        val r = ServiceRunner(svc, {}, { FakeProcess("boom: missing library\n").also { it.die(127) } }, pollMs = 5)
        r.start(); waitFor(r, ServiceState.FAILED)
        assertTrue(r.status().detail!!.contains("code 127"))
        r.shutdown()
    }

    @Test fun neverHealthyTimesOut() {
        val svc = object : ManagedService by FakeService(isInstalled = true, ok = { false }) { override val startupTimeoutMs = 150L }
        val r = ServiceRunner(svc, {}, { FakeProcess() }, pollMs = 5)
        r.start(); waitFor(r, ServiceState.FAILED)
        assertTrue(r.status().detail!!.contains("ready"))
        r.shutdown()
    }

    @Test fun unexpectedExitRestartsThenGivesUp() {
        val svc = FakeService(isInstalled = true)
        val procs = java.util.Collections.synchronizedList(mutableListOf<FakeProcess>())
        val r = ServiceRunner(svc, {}, { FakeProcess().also { procs += it } }, pollMs = 5, restartDelaysMs = listOf(5, 5))
        r.start()
        repeat(3) { i ->
            val end = System.currentTimeMillis() + 3_000
            while (procs.size <= i && System.currentTimeMillis() < end) Thread.sleep(5)
            Thread.sleep(40)
            procs[i].die(1)
        }
        waitFor(r, ServiceState.FAILED)
        assertEquals(3, procs.size)
        assertTrue(r.status().detail!!.contains("unexpectedly"))
        r.shutdown()
    }

    @Test fun installFailureIsReportedAndRetryable() {
        var offline = true
        var installedFlag = false
        val svc = object : ManagedService by FakeService() {
            override fun installed() = installedFlag
            override fun install(progress: ProgressListener) { if (offline) throw java.io.IOException("offline"); installedFlag = true }
        }
        val r = ServiceRunner(svc, {}, { FakeProcess() }, pollMs = 5)
        r.start(); waitFor(r, ServiceState.FAILED)
        assertEquals("offline", r.status().detail)
        offline = false
        r.start(); waitFor(r, ServiceState.RUNNING)
        r.shutdown()
    }

    @Test fun supervisorListsAndRoutesById() {
        val a = FakeService(isInstalled = true)
        val sup = RuntimeSupervisor(listOf(a)) { s, cb -> ServiceRunner(s, cb, { FakeProcess() }, pollMs = 5) }
        assertEquals(listOf("fake"), sup.list().map { it.id })
        sup.start("fake")
        val end = System.currentTimeMillis() + 3000
        while (sup.status("fake")!!.state != ServiceState.RUNNING && System.currentTimeMillis() < end) Thread.sleep(10)
        assertEquals(ServiceState.RUNNING, sup.status("fake")!!.state)
        sup.stopAll(); assertEquals(ServiceState.STOPPED, sup.status("fake")!!.state)
    }

    @Test fun launchSpecsAreSelfContained() {
        val l = RuntimeLayout(tmp.newFolder("r"))
        val j = LaunchSpecs.jellyfin(l)
        assertEquals(l.dotnet.path, j.command[0]); assertTrue(j.command.contains("--datadir"))
        assertTrue(j.env.getValue("LD_LIBRARY_PATH").contains(l.prefix.path + "/lib"))
        assertTrue(j.env.getValue("DOTNET_ROOT").endsWith("lib/dotnet"))
        val t = LaunchSpecs.transmission(l)
        assertEquals(listOf(l.transmissionDaemon.path, "-f", "-g", l.transmissionConfig.path), t.command)
        assertEquals(File(l.txPrefix, "lib").path, t.env.getValue("LD_LIBRARY_PATH"))
    }

    @Test fun transmissionSettingsAreLoopbackOnlyAndKeepUserKeys() {
        val l = RuntimeLayout(tmp.newFolder("r"))
        val out = org.json.JSONObject(LaunchSpecs.transmissionSettings("""{"speed-limit-down":500,"rpc-bind-address":"0.0.0.0"}""", l))
        assertEquals("127.0.0.1", out.getString("rpc-bind-address"))
        assertEquals(500, out.getInt("speed-limit-down"))
        assertEquals(l.downloads.path, out.getString("download-dir"))
        assertEquals(9091, out.getInt("rpc-port"))
        assertTrue(org.json.JSONObject(LaunchSpecs.transmissionSettings("not json", l)).has("peer-port"))
    }
}
