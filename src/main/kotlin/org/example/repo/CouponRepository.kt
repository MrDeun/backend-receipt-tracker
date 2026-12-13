package org.example.repo

import org.example.db.Database
import org.example.model.Coupon
import org.example.model.CouponRequest
import org.example.model.CouponStatus
import org.example.model.DiscountType
import org.example.support.badRequest
import org.example.support.normalizeCurrency
import org.example.support.normalizeDate
import org.example.support.normalizeName
import org.example.support.normalizeOptional
import org.example.support.notFound
import org.example.support.requireNonNegative
import java.sql.Statement

class CouponRepository(private val db: Database) {

    fun count(storeId: Long, status: CouponStatus? = null): Long =
        db.withConnection { connection ->
            val filter = if (status == null) "" else " AND status = ?"
            connection.prepareStatement(
                "SELECT COUNT(*) FROM coupons WHERE store_id = ?$filter",
            ).use { statement ->
                statement.setLong(1, storeId)
                status?.let { statement.setString(2, it.name) }
                statement.executeQuery().use { rows ->
                    rows.next()
                    rows.getLong(1)
                }
            }
        }

    fun list(
        storeId: Long,
        status: CouponStatus? = null,
        limit: Int,
        offset: Int,
    ): List<Coupon> = db.withConnection { connection ->
        val filter = if (status == null) "" else " AND status = ?"
        connection.prepareStatement(
            """
            SELECT * FROM coupons
            WHERE store_id = ?$filter
            ORDER BY CASE WHEN expires_at IS NULL THEN 1 ELSE 0 END, expires_at ASC, id DESC
            LIMIT ? OFFSET ?
            """.trimIndent(),
        ).use { statement ->
            var index = 1
            statement.setLong(index++, storeId)
            status?.let { statement.setString(index++, it.name) }
            statement.setInt(index++, limit)
            statement.setInt(index, offset)
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(rows.toCoupon())
                }
            }
        }
    }

    fun find(id: Long): Coupon? = db.withConnection { connection ->
        connection.prepareStatement("SELECT * FROM coupons WHERE id = ?").use { statement ->
            statement.setLong(1, id)
            statement.executeQuery().use { rows ->
                if (rows.next()) rows.toCoupon() else null
            }
        }
    }

    fun create(storeId: Long, request: CouponRequest): Coupon {
        ensureStore(storeId)
        val validated = validate(request)
        val now = nowIso()
        val usedAt = if (validated.status == CouponStatus.USED) now else null

        val id = db.withConnection { connection ->
            connection.prepareStatement(
                """
                INSERT INTO coupons (
                    store_id, title, code, description, discount_type, discount_percent,
                    discount_cents, currency, expires_at, status, image_path, raw_ocr_text,
                    notes, used_at, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                Statement.RETURN_GENERATED_KEYS,
            ).use { statement ->
                statement.setLong(1, storeId)
                statement.setString(2, validated.title)
                statement.setNullableString(3, validated.code)
                statement.setNullableString(4, validated.description)
                statement.setString(5, validated.discountType.name)
                statement.setNullableInt(6, validated.discountPercent)
                statement.setNullableLong(7, validated.discountCents)
                statement.setNullableString(8, validated.currency)
                statement.setNullableString(9, validated.expiresAt)
                statement.setString(10, validated.status.name)
                statement.setNullableString(11, validated.imagePath)
                statement.setNullableString(12, validated.rawOcrText)
                statement.setNullableString(13, validated.notes)
                statement.setNullableString(14, usedAt)
                statement.setString(15, now)
                statement.setString(16, now)
                statement.executeUpdate()
                statement.generatedKeys.use { keys ->
                    check(keys.next()) { "Failed to obtain generated coupon id" }
                    keys.getLong(1)
                }
            }
        }
        return checkNotNull(find(id)) { "Coupon $id not found after insert" }
    }

    fun update(id: Long, request: CouponRequest): Coupon? {
        val existing = find(id) ?: return null
        val validated = validate(request)
        val now = nowIso()
        val usedAt = when {
            validated.status != CouponStatus.USED -> null
            existing.status == CouponStatus.USED && existing.usedAt != null -> existing.usedAt
            else -> now
        }

        db.withConnection { connection ->
            connection.prepareStatement(
                """
                UPDATE coupons
                SET title = ?, code = ?, description = ?, discount_type = ?, discount_percent = ?,
                    discount_cents = ?, currency = ?, expires_at = ?, status = ?, image_path = ?,
                    raw_ocr_text = ?, notes = ?, used_at = ?, updated_at = ?
                WHERE id = ?
                """.trimIndent(),
            ).use { statement ->
                statement.setString(1, validated.title)
                statement.setNullableString(2, validated.code)
                statement.setNullableString(3, validated.description)
                statement.setString(4, validated.discountType.name)
                statement.setNullableInt(5, validated.discountPercent)
                statement.setNullableLong(6, validated.discountCents)
                statement.setNullableString(7, validated.currency)
                statement.setNullableString(8, validated.expiresAt)
                statement.setString(9, validated.status.name)
                statement.setNullableString(10, validated.imagePath)
                statement.setNullableString(11, validated.rawOcrText)
                statement.setNullableString(12, validated.notes)
                statement.setNullableString(13, usedAt)
                statement.setString(14, now)
                statement.setLong(15, id)
                statement.executeUpdate()
            }
        }
        return find(id)
    }

    fun markUsed(id: Long): Coupon? {
        val existing = find(id) ?: return null
        if (existing.status == CouponStatus.USED) return existing
        val now = nowIso()
        db.withConnection { connection ->
            connection.prepareStatement(
                "UPDATE coupons SET status = ?, used_at = ?, updated_at = ? WHERE id = ?",
            ).use { statement ->
                statement.setString(1, CouponStatus.USED.name)
                statement.setString(2, now)
                statement.setString(3, now)
                statement.setLong(4, id)
                statement.executeUpdate()
            }
        }
        return find(id)
    }

    fun delete(id: Long): Boolean = db.withConnection { connection ->
        connection.prepareStatement("DELETE FROM coupons WHERE id = ?").use { statement ->
            statement.setLong(1, id)
            statement.executeUpdate() > 0
        }
    }

    private fun ensureStore(storeId: Long) {
        val exists = db.withConnection { connection ->
            connection.prepareStatement("SELECT 1 FROM stores WHERE id = ?").use { statement ->
                statement.setLong(1, storeId)
                statement.executeQuery().use { it.next() }
            }
        }
        if (!exists) notFound("store_not_found", "Store $storeId does not exist")
    }

    private fun validate(request: CouponRequest): CouponRequest {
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
}
