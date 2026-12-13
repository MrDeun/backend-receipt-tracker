package org.example.repo

import org.example.model.Coupon
import org.example.model.CouponStatus
import org.example.model.DiscountType
import org.example.model.Receipt
import org.example.model.ReceiptItem
import java.sql.ResultSet
import java.time.Instant

internal fun nowIso(): String = Instant.now().toString()

internal fun ResultSet.stringOrNull(column: String): String? =
    getString(column)?.takeIf { it.isNotEmpty() }

internal fun ResultSet.longOrNull(column: String): Long? {
    val value = getLong(column)
    return if (wasNull()) null else value
}

internal fun ResultSet.toReceipt(items: List<ReceiptItem> = emptyList()): Receipt = Receipt(
    id = getLong("id"),
    storeId = getLong("store_id"),
    merchantName = stringOrNull("merchant_name"),
    purchaseDate = stringOrNull("purchase_date"),
    totalCents = getLong("total_cents"),
    currency = getString("currency"),
    taxCents = longOrNull("tax_cents"),
    category = stringOrNull("category"),
    notes = stringOrNull("notes"),
    imagePath = stringOrNull("image_path"),
    rawOcrText = stringOrNull("raw_ocr_text"),
    items = items,
    createdAt = getString("created_at"),
    updatedAt = getString("updated_at"),
)

internal fun ResultSet.toReceiptItem(): ReceiptItem = ReceiptItem(
    id = getLong("id"),
    name = getString("name"),
    quantity = getDouble("quantity"),
    unitPriceCents = getLong("unit_price_cents"),
    totalPriceCents = getLong("total_price_cents"),
)

internal fun ResultSet.toCoupon(): Coupon = Coupon(
    id = getLong("id"),
    storeId = getLong("store_id"),
    title = getString("title"),
    code = stringOrNull("code"),
    description = stringOrNull("description"),
    discountType = DiscountType.valueOf(getString("discount_type")),
    discountPercent = longOrNull("discount_percent")?.toInt(),
    discountCents = longOrNull("discount_cents"),
    currency = stringOrNull("currency"),
    expiresAt = stringOrNull("expires_at"),
    status = CouponStatus.valueOf(getString("status")),
    imagePath = stringOrNull("image_path"),
    rawOcrText = stringOrNull("raw_ocr_text"),
    notes = stringOrNull("notes"),
    usedAt = stringOrNull("used_at"),
    createdAt = getString("created_at"),
    updatedAt = getString("updated_at"),
)
