package org.example.routing

import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import org.example.config.AppConfig
import org.example.db.Database
import org.example.model.CouponStatus
import org.example.model.HealthResponse
import org.example.ocr.OcrService
import org.example.repo.CouponRepository
import org.example.repo.ReceiptRepository
import org.example.repo.StoreRepository
import org.example.storage.FileStorage
import org.example.support.badRequest
import org.example.support.notFound
import org.example.support.requireId

data class AppDependencies(
    val config: AppConfig,
    val stores: StoreRepository,
    val receipts: ReceiptRepository,
    val coupons: CouponRepository,
    val storage: FileStorage,
    val ocr: OcrService,
) {
    companion object {
        fun create(config: AppConfig): AppDependencies {
            val database = Database(config)
            return AppDependencies(
                config = config,
                stores = StoreRepository(database),
                receipts = ReceiptRepository(database),
                coupons = CouponRepository(database),
                storage = FileStorage(config.uploadsDir),
                ocr = OcrService(config),
            )
        }
    }
}

fun Application.configureRouting(deps: AppDependencies) {
    routing {
        get("/") {
            call.respondText("receipt-tracker-backend")
        }
        get("/health") {
            call.respond(
                HealthResponse(
                    status = "ok",
                    service = "receipt-tracker-backend",
                    ocrEnabled = deps.ocr.enabled,
                    ocrEngine = deps.ocr.engineName,
                ),
            )
        }
        route("/api") {
            storeRoutes(deps)
            receiptRoutes(deps)
            couponRoutes(deps)
            scanRoutes(deps)
        }
        imageRoutes(deps.storage)
    }
}

internal fun Route.imageRoutes(storage: FileStorage) {
    get("/uploads/{fileName}") {
        val fileName = call.parameters["fileName"]
            ?: notFound("file_not_found", "File not found")
        val path = storage.resolve(fileName)
            ?: notFound("file_not_found", "File not found")
        call.respondFile(path.toFile())
    }
}

internal fun ApplicationCall.storeIdParam(): Long = requireId(parameters["storeId"], "storeId")

internal fun ApplicationCall.receiptIdParam(): Long = requireId(parameters["receiptId"], "receiptId")

internal fun ApplicationCall.couponIdParam(): Long = requireId(parameters["couponId"], "couponId")

internal fun ApplicationCall.pagination(config: AppConfig): Pair<Int, Int> {
    val limit = request.queryParameters["limit"]?.toIntOrNull()
        ?.coerceIn(1, config.maxListLimit)
        ?: config.defaultListLimit
    val offset = request.queryParameters["offset"]?.toIntOrNull()
        ?.coerceAtLeast(0)
        ?: 0
    return limit to offset
}

internal fun ApplicationCall.couponStatusParam(): CouponStatus? {
    val raw = request.queryParameters["status"] ?: return null
    if (raw.isBlank()) return null
    return runCatching { CouponStatus.valueOf(raw.trim().uppercase()) }
        .getOrElse {
            badRequest("invalid_status", "status must be one of ACTIVE, USED, EXPIRED")
        }
}
