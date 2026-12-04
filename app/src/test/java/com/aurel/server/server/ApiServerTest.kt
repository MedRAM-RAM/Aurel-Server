package com.aurel.server.server

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import org.junit.Assert.assertEquals
import org.junit.Test

class ApiServerTest {
    @Test
    fun healthEndpointIsPublic() = testApplication {
        application { configureAurelApi("test-token") }

        val response = client.get("/api/v1/health")

        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun statusEndpointRejectsMissingToken() = testApplication {
        application { configureAurelApi("test-token") }

        val response = client.get("/api/v1/status")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun statusEndpointAcceptsValidBearerToken() = testApplication {
        application { configureAurelApi("test-token") }

        val response = client.get("/api/v1/status") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }

        assertEquals(HttpStatusCode.OK, response.status)
    }
}
