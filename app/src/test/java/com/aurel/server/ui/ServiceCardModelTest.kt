package com.aurel.server.ui

import com.aurel.server.runtime.ServiceState
import com.aurel.server.runtime.ServiceStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ServiceCardModelTest {
    private fun s(state: ServiceState, p: Int? = null) = ServiceStatus("jellyfin", "Jellyfin", state, null, p, 8096)
    private fun labels(state: ServiceState) = ServiceCardModel.actions(s(state)).map { it.label }

    @Test fun actionsFollowState() {
        assertEquals(listOf("Install & start", "Logs"), labels(ServiceState.NOT_INSTALLED))
        assertEquals(listOf("Start", "Logs"), labels(ServiceState.STOPPED))
        assertEquals(listOf("Retry", "Logs"), labels(ServiceState.FAILED))
        assertEquals(listOf("Stop", "Logs"), labels(ServiceState.STARTING))
        assertEquals(listOf("Stop", "Open", "Logs"), labels(ServiceState.RUNNING))
    }

    @Test fun progressTextOnlyWhileInstalling() {
        assertEquals("Downloading runtime… 42%", ServiceCardModel.progressText(s(ServiceState.INSTALLING, 42)))
        assertEquals(null, ServiceCardModel.progressText(s(ServiceState.RUNNING)))
    }

    @Test fun openUrlsPointAtThisDevice() {
        assertEquals("http://127.0.0.1:8096/", ServiceCardModel.openUrl("jellyfin", 8096))
        assertEquals("http://127.0.0.1:9091/transmission/web/", ServiceCardModel.openUrl("transmission", 9091))
    }
}
