package org.example.model

import kotlinx.serialization.Serializable

@Serializable
data class ApiError(
    val error: String,
    val message: String,
)

@Serializable
data class HealthResponse(
    val status: String,
    val service: String,
    val ocrEnabled: Boolean,
    val ocrEngine: String,
)

@Serializable
data class Store(
    val id: Long,
    val name: String,
    val category: String? = null,
    val address: String? = null,
    val notes: String? = null,
    val receiptCount: Long = 0,
    val couponCount: Long = 0,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class StoreRequest(
    val name: String,
    val category: String? = null,
    val address: String? = null,
    val notes: String? = null,
)

@Serializable
data class StoreList(
    val items: List<Store>,
)

@Serializable
data class ReceiptItem(
    val id: Long = 0,
    val name: String,
    val quantity: Double = 1.0,
    val unitPriceCents: Long = 0,
    val totalPriceCents: Long,
)

@Serializable
data class ReceiptItemInput(
    val name: String,
    val quantity: Double = 1.0,
    val unitPriceCents: Long = 0,
    val totalPriceCents: Long,
)

@Serializable
data class Receipt(
    val id: Long,
    val storeId: Long,
    val merchantName: String? = null,
    val purchaseDate: String? = null,
    val totalCents: Long,
    val currency: String = "EUR",
    val taxCents: Long? = null,
    val category: String? = null,
    val notes: String? = null,
    val imagePath: String? = null,
    val rawOcrText: String? = null,
    val items: List<ReceiptItem> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class ReceiptRequest(
    val merchantName: String? = null,
    val purchaseDate: String? = null,
    val totalCents: Long,
    val currency: String = "EUR",
    val taxCents: Long? = null,
    val category: String? = null,
    val notes: String? = null,
    val imagePath: String? = null,
    val rawOcrText: String? = null,
    val items: List<ReceiptItemInput> = emptyList(),
)

@Serializable
data class ReceiptPage(
    val items: List<Receipt>,
    val total: Long,
    val limit: Int,
    val offset: Int,
)

@Serializable
enum class DiscountType {
    PERCENTAGE,
    FIXED_AMOUNT,
    OTHER,
}

@Serializable
enum class CouponStatus {
    ACTIVE,
    USED,
    EXPIRED,
}

@Serializable
data class Coupon(
    val id: Long,
    val storeId: Long,
    val title: String,
    val code: String? = null,
    val description: String? = null,
    val discountType: DiscountType = DiscountType.OTHER,
    val discountPercent: Int? = null,
    val discountCents: Long? = null,
    val currency: String? = null,
    val expiresAt: String? = null,
    val status: CouponStatus = CouponStatus.ACTIVE,
    val imagePath: String? = null,
    val rawOcrText: String? = null,
    val notes: String? = null,
    val usedAt: String? = null,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class CouponRequest(
    val title: String,
    val code: String? = null,
    val description: String? = null,
    val discountType: DiscountType = DiscountType.OTHER,
    val discountPercent: Int? = null,
    val discountCents: Long? = null,
    val currency: String? = null,
    val expiresAt: String? = null,
    val status: CouponStatus = CouponStatus.ACTIVE,
    val imagePath: String? = null,
    val rawOcrText: String? = null,
    val notes: String? = null,
)

@Serializable
data class CouponPage(
    val items: List<Coupon>,
    val total: Long,
    val limit: Int,
    val offset: Int,
)

@Serializable
data class ReceiptDraft(
    val merchantName: String? = null,
    val purchaseDate: String? = null,
    val totalCents: Long? = null,
    val currency: String = "EUR",
    val taxCents: Long? = null,
    val items: List<ReceiptItem> = emptyList(),
)

@Serializable
data class CouponDraft(
    val title: String? = null,
    val code: String? = null,
    val description: String? = null,
    val discountType: DiscountType = DiscountType.OTHER,
    val discountPercent: Int? = null,
    val discountCents: Long? = null,
    val currency: String? = null,
    val expiresAt: String? = null,
)

@Serializable
data class ScanResult(
    val kind: String,
    val imagePath: String? = null,
    val rawText: String,
    val receipt: ReceiptDraft? = null,
    val coupon: CouponDraft? = null,
    val warnings: List<String> = emptyList(),
)

@Serializable
data class ParseTextRequest(
    val text: String,
    val imagePath: String? = null,
)
