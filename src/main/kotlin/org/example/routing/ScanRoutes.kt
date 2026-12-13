package org.example.routing

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentType
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.utils.io.toByteArray
import org.example.model.ParseTextRequest
import org.example.model.ScanResult
import org.example.ocr.CouponParser
import org.example.ocr.ReceiptParser
import org.example.storage.FileStorage
import org.example.support.ApiException
import org.example.support.badRequest

private enum class ScanKind(val wireName: String) {
    RECEIPT("receipt"),
    COUPON("coupon"),
}

internal fun Route.scanRoutes(deps: AppDependencies) {
    route("/scan") {
        post("/receipt") {
            handleScan(call, deps, ScanKind.RECEIPT)
        }
        post("/coupon") {
            handleScan(call, deps, ScanKind.COUPON)
        }
        post("/receipt/text") {
            val request = call.receive<ParseTextRequest>()
            respondWithScan(call, ScanKind.RECEIPT, request.text, request.imagePath?.trim())
        }
        post("/coupon/text") {
            val request = call.receive<ParseTextRequest>()
            respondWithScan(call, ScanKind.COUPON, request.text, request.imagePath?.trim())
        }
    }
}

private suspend fun handleScan(
    call: ApplicationCall,
    deps: AppDependencies,
    kind: ScanKind,
) {
    val contentType = call.request.contentType()
    var image: ByteArray? = null
    var imageName: String? = null
    var imageContentType: String? = null
    var text: String? = null
    var language: String? = null

    when {
        contentType.match(ContentType.MultiPart.FormData) -> {
            call.receiveMultipart(formFieldLimit = deps.config.maxUploadBytes).forEachPart { part ->
                try {
                    when (part) {
                        is PartData.FormItem -> when (part.name) {
                            "text", "ocrText" -> text = part.value
                            "language", "lang" -> language = part.value
                        }
                        is PartData.FileItem -> {
                            if (image == null) {
                                val bytes = part.provider().toByteArray()
                                if (bytes.size > deps.config.maxUploadBytes) {
                                    throw ApiException(
                                        HttpStatusCode.PayloadTooLarge,
                                        "image_too_large",
                                        "Image exceeds ${deps.config.maxUploadBytes} bytes",
                                    )
                                }
                                image = bytes
                                imageName = part.originalFileName
                                imageContentType = part.contentType?.withoutParameters()?.toString()
                            }
                        }
                        else -> Unit
                    }
                } finally {
                    part.release()
                }
            }
        }
        contentType.match(ContentType.Image.Any) ||
            contentType == ContentType.Application.OctetStream -> {
            val bytes = call.receiveChannel().toByteArray()
            if (bytes.size > deps.config.maxUploadBytes) {
                throw ApiException(
                    HttpStatusCode.PayloadTooLarge,
                    "image_too_large",
                    "Image exceeds ${deps.config.maxUploadBytes} bytes",
                )
            }
            image = bytes
            imageContentType = contentType.withoutParameters().toString()
        }
        else -> badRequest(
            "invalid_content_type",
            "Send multipart/form-data with an image, a raw image body, or use the /text endpoint",
        )
    }

    if (imageContentType != null && imageContentType !in FileStorage.ALLOWED_CONTENT_TYPES) {
        throw ApiException(
            HttpStatusCode.UnsupportedMediaType,
            "unsupported_image_type",
            "Unsupported image content type: $imageContentType",
        )
    }
    if (image?.isEmpty() == true) {
        badRequest("empty_image", "Uploaded image is empty")
    }

    val storedPath = image?.let { deps.storage.save(it, imageName, imageContentType) }
    val rawText = text?.takeIf { it.isNotBlank() }
        ?: run {
            val bytes = image
                ?: badRequest("missing_input", "Provide an image file or recognized text")
            deps.ocr.extractText(bytes, language)
        }

    respondWithScan(call, kind, rawText, storedPath)
}

private suspend fun respondWithScan(
    call: ApplicationCall,
    kind: ScanKind,
    rawText: String,
    imagePath: String?,
) {
    val text = rawText.trim()
    if (text.isEmpty()) {
        badRequest("empty_text", "No OCR text was produced")
    }

    val result = when (kind) {
        ScanKind.RECEIPT -> {
            val parsed = ReceiptParser.parse(text)
            ScanResult(
                kind = kind.wireName,
                imagePath = imagePath,
                rawText = text,
                receipt = parsed.draft,
                warnings = parsed.warnings,
            )
        }
        ScanKind.COUPON -> {
            val parsed = CouponParser.parse(text)
            ScanResult(
                kind = kind.wireName,
                imagePath = imagePath,
                rawText = text,
                coupon = parsed.draft,
                warnings = parsed.warnings,
            )
        }
    }
    call.respond(result)
}
