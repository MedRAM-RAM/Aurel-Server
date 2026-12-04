package com.aurel.server.server

import com.aurel.server.media.MediaRequest
import com.aurel.server.media.MediaType
import com.aurel.server.storage.MediaRequestStore
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiServerTest {
    private class FakeMediaRequestStore : MediaRequestStore {
        private val rows = mutableListOf<MediaRequest>()

        override fun list(): List<MediaRequest> = rows.toList()

        override fun create(title: String, type: MediaType): MediaRequest =
            MediaRequest.create(title, type).also(rows::add)
    }

    @Test
    fun healthEndpointIsPublic() = testApplication {
        application { configureAurelApi("test-token", FakeMediaRequestStore()) }

        val response = client.get("/api/v1/health")

        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun statusEndpointRejectsMissingToken() = testApplication {
        application { configureAurelApi("test-token", FakeMediaRequestStore()) }

        val response = client.get("/api/v1/status")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun statusEndpointAcceptsValidBearerToken() = testApplication {
        application { configureAurelApi("test-token", FakeMediaRequestStore()) }

        val response = client.get("/api/v1/status") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }

        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun mediaRequestsRequireAuthentication() = testApplication {
        application { configureAurelApi("test-token", FakeMediaRequestStore()) }

        val response = client.get("/api/v1/media/requests")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun mediaRequestCanBeCreatedAndListed() = testApplication {
        application { configureAurelApi("test-token", FakeMediaRequestStore()) }

        val created = client.post("/api/v1/media/requests") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody("""{"title":"  Arrival  ","type":"movie"}""")
        }
        assertEquals("Create response: ${created.status} ${created.bodyAsText()}", HttpStatusCode.Created, created.status)
        assertTrue(created.bodyAsText().contains("\"title\":\"Arrival\""))

        val listed = client.get("/api/v1/media/requests") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }
        assertEquals(HttpStatusCode.OK, listed.status)
        assertTrue(listed.bodyAsText().contains("\"type\":\"movie\""))
    }

    @Test
    fun invalidMediaRequestIsRejected() = testApplication {
        application { configureAurelApi("test-token", FakeMediaRequestStore()) }

        val response = client.post("/api/v1/media/requests") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody("""{"title":"Arrival","type":"book"}""")
        }

        assertEquals("Invalid request response: ${response.status} ${response.bodyAsText()}", HttpStatusCode.BadRequest, response.status)
    }
}
