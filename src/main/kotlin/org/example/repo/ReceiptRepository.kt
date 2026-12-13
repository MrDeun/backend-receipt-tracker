package org.example.repo

import org.example.db.Database
import org.example.model.Receipt
import org.example.model.ReceiptItem
import org.example.model.ReceiptItemInput
import org.example.model.ReceiptRequest
import org.example.support.badRequest
import org.example.support.normalizeCurrency
import org.example.support.normalizeDate
import org.example.support.normalizeName
import org.example.support.normalizeOptional
import org.example.support.notFound
import org.example.support.requireNonNegative
import java.sql.Connection
import java.sql.ResultSet
import java.sql.Statement

class ReceiptRepository(private val db: Database) {

    fun count(storeId: Long, from: String? = null, to: String? = null): Long =
        db.withConnection { connection ->
            val filter = dateFilter(from, to)
            connection.prepareStatement(
                "SELECT COUNT(*) FROM receipts WHERE store_id = ?${filter.sql}",
            ).use { statement ->
                var index = 1
                statement.setLong(index++, storeId)
                filter.values.forEach { statement.setString(index++, it) }
                statement.executeQuery().use { rows ->
                    rows.next()
                    rows.getLong(1)
                }
            }
        }

    fun list(
        storeId: Long,
        from: String? = null,
        to: String? = null,
        limit: Int,
        offset: Int,
    ): List<Receipt> = db.withConnection { connection ->
        val filter = dateFilter(from, to)
        val receipts = connection.prepareStatement(
            """
            SELECT * FROM receipts
            WHERE store_id = ?${filter.sql}
            ORDER BY COALESCE(purchase_date, created_at) DESC, id DESC
            LIMIT ? OFFSET ?
            """.trimIndent(),
        ).use { statement ->
            var index = 1
            statement.setLong(index++, storeId)
            filter.values.forEach { statement.setString(index++, it) }
            statement.setInt(index++, limit)
            statement.setInt(index, offset)
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(rows.toReceipt())
                }
            }
        }
        val items = loadItemsByReceipt(connection, receipts.map { it.id })
        receipts.map { it.copy(items = items[it.id].orEmpty()) }
    }

    fun find(id: Long): Receipt? = db.withConnection { connection ->
        val receipt = connection.prepareStatement("SELECT * FROM receipts WHERE id = ?").use { statement ->
            statement.setLong(1, id)
            statement.executeQuery().use { rows ->
                if (rows.next()) rows.toReceipt() else null
            }
        } ?: return@withConnection null

        receipt.copy(items = loadItems(connection, id))
    }

    fun create(storeId: Long, request: ReceiptRequest): Receipt {
        ensureStore(storeId)
        val validated = validate(request)
        val now = nowIso()

        val id = db.withConnection { connection ->
            connection.autoCommit = false
            try {
                val receiptId = insertReceipt(connection, storeId, validated, now)
                insertItems(connection, receiptId, validated.items)
                connection.commit()
                receiptId
            } catch (exception: Throwable) {
                connection.rollback()
                throw exception
            }
        }
        return checkNotNull(find(id)) { "Receipt $id not found after insert" }
    }

    fun update(id: Long, request: ReceiptRequest): Receipt? {
        if (find(id) == null) return null
        val validated = validate(request)
        val now = nowIso()

        db.withConnection { connection ->
            connection.autoCommit = false
            try {
                connection.prepareStatement(
                    """
                    UPDATE receipts
                    SET merchant_name = ?, purchase_date = ?, total_cents = ?, currency = ?,
                        tax_cents = ?, category = ?, notes = ?, image_path = ?, raw_ocr_text = ?,
                        updated_at = ?
                    WHERE id = ?
                    """.trimIndent(),
                ).use { statement ->
                    statement.setString(1, validated.merchantName)
                    statement.setString(2, validated.purchaseDate)
                    statement.setLong(3, validated.totalCents)
                    statement.setString(4, validated.currency)
                    statement.setNullableLong(5, validated.taxCents)
                    statement.setString(6, validated.category)
                    statement.setString(7, validated.notes)
                    statement.setString(8, validated.imagePath)
                    statement.setString(9, validated.rawOcrText)
                    statement.setString(10, now)
                    statement.setLong(11, id)
                    statement.executeUpdate()
                }
                connection.prepareStatement("DELETE FROM receipt_items WHERE receipt_id = ?").use { statement ->
                    statement.setLong(1, id)
                    statement.executeUpdate()
                }
                insertItems(connection, id, validated.items)
                connection.commit()
            } catch (exception: Throwable) {
                connection.rollback()
                throw exception
            }
        }
        return find(id)
    }

    fun delete(id: Long): Boolean = db.withConnection { connection ->
        connection.prepareStatement("DELETE FROM receipts WHERE id = ?").use { statement ->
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

    private fun insertReceipt(
        connection: Connection,
        storeId: Long,
        request: ReceiptRequest,
        now: String,
    ): Long {
        connection.prepareStatement(
            """
            INSERT INTO receipts (
                store_id, merchant_name, purchase_date, total_cents, currency, tax_cents,
                category, notes, image_path, raw_ocr_text, created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            Statement.RETURN_GENERATED_KEYS,
        ).use { statement ->
            statement.setLong(1, storeId)
            statement.setString(2, request.merchantName)
            statement.setString(3, request.purchaseDate)
            statement.setLong(4, request.totalCents)
            statement.setString(5, request.currency)
            statement.setNullableLong(6, request.taxCents)
            statement.setString(7, request.category)
            statement.setString(8, request.notes)
            statement.setString(9, request.imagePath)
            statement.setString(10, request.rawOcrText)
            statement.setString(11, now)
            statement.setString(12, now)
            statement.executeUpdate()
            statement.generatedKeys.use { keys ->
                check(keys.next()) { "Failed to obtain generated receipt id" }
                return keys.getLong(1)
            }
        }
    }

    private fun insertItems(connection: Connection, receiptId: Long, items: List<ReceiptItemInput>) {
        if (items.isEmpty()) return
        connection.prepareStatement(
            """
            INSERT INTO receipt_items (receipt_id, name, quantity, unit_price_cents, total_price_cents)
            VALUES (?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { statement ->
            items.forEach { item ->
                statement.setLong(1, receiptId)
                statement.setString(2, item.name)
                statement.setDouble(3, item.quantity)
                statement.setLong(4, item.unitPriceCents)
                statement.setLong(5, item.totalPriceCents)
                statement.addBatch()
            }
            statement.executeBatch()
        }
    }

    private fun loadItems(connection: Connection, receiptId: Long): List<ReceiptItem> =
        connection.prepareStatement(
            "SELECT * FROM receipt_items WHERE receipt_id = ? ORDER BY id",
        ).use { statement ->
            statement.setLong(1, receiptId)
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(rows.toReceiptItem())
                }
            }
        }

    private fun loadItemsByReceipt(
        connection: Connection,
        receiptIds: List<Long>,
    ): Map<Long, List<ReceiptItem>> {
        if (receiptIds.isEmpty()) return emptyMap()
        val placeholders = receiptIds.joinToString(",") { "?" }
        val result = mutableMapOf<Long, MutableList<ReceiptItem>>()
        connection.prepareStatement(
            "SELECT * FROM receipt_items WHERE receipt_id IN ($placeholders) ORDER BY id",
        ).use { statement ->
            receiptIds.forEachIndexed { index, id -> statement.setLong(index + 1, id) }
            statement.executeQuery().use { rows ->
                while (rows.next()) {
                    val receiptId = rows.getLong("receipt_id")
                    result.getOrPut(receiptId) { mutableListOf() }.add(rows.toReceiptItem())
                }
            }
        }
        return result
    }

    private fun validate(request: ReceiptRequest): ReceiptRequest {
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

    private data class DateFilter(val sql: String, val values: List<String>)

    private fun dateFilter(from: String?, to: String?): DateFilter {
        val conditions = mutableListOf<String>()
        val values = mutableListOf<String>()
        if (!from.isNullOrBlank()) {
            conditions += "AND purchase_date >= ?"
            values += from
        }
        if (!to.isNullOrBlank()) {
            conditions += "AND purchase_date <= ?"
            values += to
        }
        return DateFilter(conditions.joinToString(" ").let { if (it.isEmpty()) "" else " $it" }, values)
    }

    private fun ResultSet.toReceipt(): Receipt = toReceipt(emptyList())
}
