package org.example.plugins

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.ContentTransformationException
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.path
import io.ktor.server.response.respond
import org.example.model.ApiError
import org.example.support.ApiException

fun Application.configureStatusPages() {
    install(StatusPages) {
        exception<ApiException> { call, cause ->
            call.respond(cause.status, ApiError(cause.code, cause.message))
        }
        exception<BadRequestException> { call, cause ->
            call.respond(
                HttpStatusCode.BadRequest,
                ApiError("bad_request", cause.message ?: "Invalid request"),
            )
        }
        exception<ContentTransformationException> { call, cause ->
            call.respond(
                HttpStatusCode.BadRequest,
                ApiError("invalid_body", cause.message ?: "Invalid request body"),
            )
        }
        exception<Throwable> { call, cause ->
            call.application.log.error("Unhandled exception for ${call.request.path()}", cause)
            call.respond(
                HttpStatusCode.InternalServerError,
                ApiError("internal_error", "Unexpected server error"),
            )
        }
    }
}
