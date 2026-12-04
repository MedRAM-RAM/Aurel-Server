package com.aurel.server.server

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.cio.CIO
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.application.call

class ApiServer(private val port: Int, private val token: String) {
    private var engine: EmbeddedServer<*, *>? = null

    fun start() {
        if (engine != null) return
        engine = embeddedServer(CIO, host = "0.0.0.0", port = port) {
            configureAurelApi(token)
        }.start(wait = false)
    }

    fun stop() {
        engine?.stop(gracePeriodMillis = 500, timeoutMillis = 1500)
        engine = null
    }
}

/** Shared route configuration keeps production and test behavior identical. */
internal fun Application.configureAurelApi(token: String) {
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
                    """{"status":"running","service":"aurel-server","apiVersion":1,"capabilities":["health","status"]}""",
                    ContentType.Application.Json
                )
            }
        }
    }
}
