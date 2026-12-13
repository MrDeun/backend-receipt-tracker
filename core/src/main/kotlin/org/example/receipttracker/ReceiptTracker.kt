package org.example.receipttracker

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant

class ReceiptTracker(
    private val storage: ReceiptStorage,
    private val ocr: OcrEngine? = null,
    val config: ReceiptTrackerConfig = ReceiptTrackerConfig(),
) : AutoCloseable {

    suspend fun listStores(): List<Store> = withContext(Dispatchers.IO) {
        storage.listStores()
    }

    suspend fun getStore(id: Long): Store = withContext(Dispatchers.IO) {
        requirePositiveId(id, "storeId")
        storage.findStore(id) ?: notFound("store_not_found", "Store $id does not exist")
    }

    suspend fun createStore(request: StoreRequest): Store = withContext(Dispatchers.IO) {
        val validated = validateStoreRequest(request)
        storage.createStore(validated, now())
    }

    suspend fun updateStore(id: Long, request: StoreRequest): Store = withContext(Dispatchers.IO) {
        requirePositiveId(id, "storeId")
        val validated = validateStoreRequest(request)
        storage.updateStore(id, validated, now())
            ?: notFound("store_not_found", "Store $id does not exist")
    }

    suspend fun deleteStore(id: Long) = withContext(Dispatchers.IO) {
        requirePositiveId(id, "storeId")
        if (!storage.deleteStore(id)) {
            notFound("store_not_found", "Store $id does not exist")
        }
    }

    suspend fun listReceipts(
        storeId: Long,
        from: String? = null,
        to: String? = null,
        limit: Int? = null,
        offset: Int? = null,
    ): ReceiptPage = withContext(Dispatchers.IO) {
        requirePositiveId(storeId, "storeId")
        if (!storage.storeExists(storeId)) {
            notFound("store_not_found", "Store $storeId does not exist")
        }
        val fromDate = normalizeDate(from, "from")
        val toDate = normalizeDate(to, "to")
        val (resolvedLimit, resolvedOffset) = config.resolvePage(limit, offset)
        val total = storage.countReceipts(storeId, fromDate, toDate)
        val items = storage.listReceipts(storeId, fromDate, toDate, resolvedLimit, resolvedOffset)
        ReceiptPage(items = items, total = total, limit = resolvedLimit, offset = resolvedOffset)
    }

    suspend fun getReceipt(id: Long): Receipt = withContext(Dispatchers.IO) {
        requirePositiveId(id, "receiptId")
        storage.findReceipt(id)
            ?: notFound("receipt_not_found", "Receipt $id does not exist")
    }

    suspend fun createReceipt(storeId: Long, request: ReceiptRequest): Receipt =
        withContext(Dispatchers.IO) {
            requirePositiveId(storeId, "storeId")
            if (!storage.storeExists(storeId)) {
                notFound("store_not_found", "Store $storeId does not exist")
            }
            val validated = validateReceiptRequest(request)
            storage.createReceipt(storeId, validated, now())
        }

    suspend fun updateReceipt(id: Long, request: ReceiptRequest): Receipt =
        withContext(Dispatchers.IO) {
            requirePositiveId(id, "receiptId")
            val validated = validateReceiptRequest(request)
            storage.updateReceipt(id, validated, now())
                ?: notFound("receipt_not_found", "Receipt $id does not exist")
        }

    suspend fun deleteReceipt(id: Long) = withContext(Dispatchers.IO) {
        requirePositiveId(id, "receiptId")
        if (!storage.deleteReceipt(id)) {
            notFound("receipt_not_found", "Receipt $id does not exist")
        }
    }

    suspend fun listCoupons(
        storeId: Long,
        status: CouponStatus? = null,
        limit: Int? = null,
        offset: Int? = null,
    ): CouponPage = withContext(Dispatchers.IO) {
        requirePositiveId(storeId, "storeId")
        if (!storage.storeExists(storeId)) {
            notFound("store_not_found", "Store $storeId does not exist")
        }
        val (resolvedLimit, resolvedOffset) = config.resolvePage(limit, offset)
        val total = storage.countCoupons(storeId, status)
        val items = storage.listCoupons(storeId, status, resolvedLimit, resolvedOffset)
        CouponPage(items = items, total = total, limit = resolvedLimit, offset = resolvedOffset)
    }

    suspend fun getCoupon(id: Long): Coupon = withContext(Dispatchers.IO) {
        requirePositiveId(id, "couponId")
        storage.findCoupon(id)
            ?: notFound("coupon_not_found", "Coupon $id does not exist")
    }

    suspend fun createCoupon(storeId: Long, request: CouponRequest): Coupon =
        withContext(Dispatchers.IO) {
            requirePositiveId(storeId, "storeId")
            if (!storage.storeExists(storeId)) {
                notFound("store_not_found", "Store $storeId does not exist")
            }
            val validated = validateCouponRequest(request)
            storage.createCoupon(storeId, validated, now())
        }

    suspend fun updateCoupon(id: Long, request: CouponRequest): Coupon =
        withContext(Dispatchers.IO) {
            requirePositiveId(id, "couponId")
            val validated = validateCouponRequest(request)
            storage.updateCoupon(id, validated, now())
                ?: notFound("coupon_not_found", "Coupon $id does not exist")
        }

    suspend fun markCouponUsed(id: Long): Coupon = withContext(Dispatchers.IO) {
        requirePositiveId(id, "couponId")
        storage.markCouponUsed(id, now())
            ?: notFound("coupon_not_found", "Coupon $id does not exist")
    }

    suspend fun deleteCoupon(id: Long) = withContext(Dispatchers.IO) {
        requirePositiveId(id, "couponId")
        if (!storage.deleteCoupon(id)) {
            notFound("coupon_not_found", "Coupon $id does not exist")
        }
    }

    fun scanReceiptText(text: String, imagePath: String? = null): ScanResult {
        val rawText = requireText(text)
        val parsed = ReceiptParser.parse(rawText)
        return ScanResult(
            kind = "receipt",
            imagePath = imagePath?.trim()?.takeIf { it.isNotEmpty() },
            rawText = rawText,
            receipt = parsed.draft,
            warnings = parsed.warnings,
        )
    }

    fun scanCouponText(text: String, imagePath: String? = null): ScanResult {
        val rawText = requireText(text)
        val parsed = CouponParser.parse(rawText)
        return ScanResult(
            kind = "coupon",
            imagePath = imagePath?.trim()?.takeIf { it.isNotEmpty() },
            rawText = rawText,
            coupon = parsed.draft,
            warnings = parsed.warnings,
        )
    }

    suspend fun scanReceipt(image: ByteArray, imagePath: String? = null): ScanResult =
        scanReceiptText(extractText(image), imagePath)

    suspend fun scanCoupon(image: ByteArray, imagePath: String? = null): ScanResult =
        scanCouponText(extractText(image), imagePath)

    override fun close() {
        ocr?.close()
        storage.close()
    }

    private suspend fun extractText(image: ByteArray): String {
        val engine = ocr
            ?: throw ReceiptTrackerException("ocr_unavailable", "No OCR engine is configured")
        if (image.isEmpty()) badRequest("empty_image", "Image must not be empty")
        if (image.size > config.maxImageBytes) {
            throw ReceiptTrackerException(
                "image_too_large",
                "Image exceeds ${config.maxImageBytes} bytes",
            )
        }
        val text = engine.extractText(image).trim()
        if (text.isEmpty()) throw ReceiptTrackerException("empty_text", "No OCR text was produced")
        return text
    }

    private fun requireText(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) badRequest("empty_text", "No text was provided")
        return trimmed
    }

    private fun validateStoreRequest(request: StoreRequest): StoreRequest = request.copy(
        name = normalizeName(request.name, "name"),
        category = normalizeOptional(request.category, 120),
        address = normalizeOptional(request.address, 500),
        notes = normalizeOptional(request.notes),
    )

    private fun validateReceiptRequest(request: ReceiptRequest): ReceiptRequest {
        requireNonNegative(request.totalCents, "totalCents")
        request.taxCents?.let { requireNonNegative(it, "taxCents") }
        if (request.items.size > 500) {
            badRequest("too_many_items", "A receipt may contain at most 500 items")
        }
        val items = request.items.map { item ->
            if (item.quantity <= 0) badRequest("invalid_quantity", "Item quantity must be positive")
            requireNonNegative(item.unitPriceCents, "unitPriceCents")
            requireNonNegative(item.totalPriceCents, "totalPriceCents")
            ReceiptItemInput(
                name = normalizeName(item.name, "itemName", 200),
                quantity = item.quantity,
                unitPriceCents = item.unitPriceCents,
                totalPriceCents = item.totalPriceCents,
            )
        }
        return request.copy(
            merchantName = normalizeOptional(request.merchantName, 200),
            purchaseDate = normalizeDate(request.purchaseDate, "purchaseDate"),
            currency = normalizeCurrency(request.currency),
            category = normalizeOptional(request.category, 120),
            notes = normalizeOptional(request.notes),
            imagePath = normalizeOptional(request.imagePath, 500),
            rawOcrText = normalizeOptional(request.rawOcrText, 100_000),
            items = items,
        )
    }

    private fun validateCouponRequest(request: CouponRequest): CouponRequest {
        val title = normalizeName(request.title, "title", 200)
        if (request.discountPercent != null && request.discountPercent !in 0..100) {
            badRequest("invalid_discount", "discountPercent must be between 0 and 100")
        }
        request.discountCents?.let { requireNonNegative(it, "discountCents") }
        when (request.discountType) {
            DiscountType.PERCENTAGE -> if (request.discountPercent == null) {
                badRequest("invalid_discount", "discountPercent is required for PERCENTAGE coupons")
            }
            DiscountType.FIXED_AMOUNT -> if (request.discountCents == null) {
                badRequest("invalid_discount", "discountCents is required for FIXED_AMOUNT coupons")
            }
            DiscountType.OTHER -> Unit
        }
        return request.copy(
            title = title,
            code = normalizeOptional(request.code, 120),
            description = normalizeOptional(request.description),
            currency = request.currency?.let { normalizeCurrency(it) },
            expiresAt = normalizeDate(request.expiresAt, "expiresAt"),
            imagePath = normalizeOptional(request.imagePath, 500),
            rawOcrText = normalizeOptional(request.rawOcrText, 100_000),
            notes = normalizeOptional(request.notes),
        )
    }

    private fun now(): String = Instant.now().toString()
}
