package com.aurel.server.server

import com.aurel.server.media.MediaRequest
import com.aurel.server.media.MediaType
import com.aurel.server.storage.MediaRequestStore
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.cio.CIO
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.application.call
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

class ApiServer(
    private val port: Int,
    private val token: String,
    private val mediaRequests: MediaRequestStore
) {
    private var engine: EmbeddedServer<*, *>? = null

    fun start() {
        if (engine != null) return
        engine = embeddedServer(CIO, host = "0.0.0.0", port = port) {
            configureAurelApi(token, mediaRequests)
        }.start(wait = false)
    }

    fun stop() {
        engine?.stop(gracePeriodMillis = 500, timeoutMillis = 1500)
        engine = null
    }
}

/** Shared route configuration keeps production and test behavior identical. */
internal fun Application.configureAurelApi(token: String, mediaRequests: MediaRequestStore) {
    routing {
        get("/api/v1/health") {
            call.respondText(
                """{"status":"ok","service":"aurel-server","apiVersion":1}""",
                ContentType.Application.Json
            )
        }
        get("/api/v1/status") {
            if (call.request.headers["Authorization"] != "Bearer $token") {
                call.respondText(
                    """{"error":"unauthorized"}""",
                    ContentType.Application.Json,
                    HttpStatusCode.Unauthorized
                )
            } else {
                call.respondText(
                    """{"status":"running","service":"aurel-server","apiVersion":1,"capabilities":["health","status","media-requests"]}""",
                    ContentType.Application.Json
                )
            }
        }
        get("/api/v1/media/requests") {
            if (!call.hasValidBearer(token)) {
                call.respondText("""{"error":"unauthorized"}""", ContentType.Application.Json, HttpStatusCode.Unauthorized)
            } else {
                val requests = withContext(Dispatchers.IO) { mediaRequests.list() }
                call.respondText(
                    JSONObject().put("items", org.json.JSONArray().also { rows ->
                        requests.forEach { rows.put(it.toJson()) }
                    }).toString(),
                    ContentType.Application.Json
                )
            }
        }
        post("/api/v1/media/requests") {
            if (!call.hasValidBearer(token)) {
                call.respondText("""{"error":"unauthorized"}""", ContentType.Application.Json, HttpStatusCode.Unauthorized)
            } else {
                try {
                    val payload = JSONObject(call.receiveText())
                    val title = payload.optString("title", "")
                    val type = MediaType.fromWireValue(payload.optString("type", ""))
                        ?: throw IllegalArgumentException("type must be movie or series")
                    val request = withContext(Dispatchers.IO) { mediaRequests.create(title, type) }
                    call.respondText(request.toJson().toString(), ContentType.Application.Json, HttpStatusCode.Created)
                } catch (error: JSONException) {
                    call.respondText("""{"error":"invalid_json"}""", ContentType.Application.Json, HttpStatusCode.BadRequest)
                } catch (error: IllegalArgumentException) {
                    call.respondText(
                        JSONObject().put("error", "invalid_request").put("message", error.message).toString(),
                        ContentType.Application.Json,
                        HttpStatusCode.BadRequest
                    )
                }
            }
        }
    }
}

private fun io.ktor.server.application.ApplicationCall.hasValidBearer(token: String): Boolean =
    request.headers["Authorization"] == "Bearer $token"

private fun MediaRequest.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("title", title)
    .put("type", type.wireValue)
    .put("status", status.wireValue)
    .put("createdAt", createdAtEpochMs)
    .put("updatedAt", updatedAtEpochMs)
