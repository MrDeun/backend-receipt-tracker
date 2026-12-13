package org.example.plugins

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.request.path
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.defaultheaders.DefaultHeaders
import org.example.support.ApiException
import org.slf4j.event.Level

fun Application.configureMonitoring() {
    install(CallLogging) {
        level = Level.INFO
    }
    install(DefaultHeaders)
    install(CORS) {
        anyHost()
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Authorization)
        allowHeader("X-API-Key")
        allowMethod(HttpMethod.Get)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Delete)
        allowMethod(HttpMethod.Options)
    }
}

fun Application.configureApiKey(apiKey: String?) {
    if (apiKey.isNullOrBlank()) return

    val apiKeyAuth = createApplicationPlugin("ApiKeyAuth") {
        onCall { call ->
            val path = call.request.path()
            val protected = path.startsWith("/api") || path.startsWith("/uploads")
            if (protected && call.request.headers["X-API-Key"] != apiKey) {
                throw ApiException(
                    HttpStatusCode.Unauthorized,
                    "unauthorized",
                    "Provide a valid X-API-Key header",
                )
            }
        }
    }
    install(apiKeyAuth)
    log.info("API key protection is enabled")
}
