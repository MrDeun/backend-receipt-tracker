package org.example.receipttracker.android

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.example.receipttracker.Coupon
import org.example.receipttracker.CouponRequest
import org.example.receipttracker.CouponStatus
import org.example.receipttracker.DiscountType
import org.example.receipttracker.Receipt
import org.example.receipttracker.ReceiptItem
import org.example.receipttracker.ReceiptItemInput
import org.example.receipttracker.ReceiptRequest
import org.example.receipttracker.ReceiptStorage
import org.example.receipttracker.Store
import org.example.receipttracker.StoreRequest

class SqliteReceiptStorage(
    context: Context,
    databaseName: String = DEFAULT_DATABASE_NAME,
) : ReceiptStorage {

    private val helper = ReceiptDatabase(context.applicationContext, databaseName)

    override suspend fun listStores(): List<Store> = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery(
            """
            SELECT s.*,
                   (SELECT COUNT(*) FROM receipts r WHERE r.store_id = s.id) AS receipt_count,
                   (SELECT COUNT(*) FROM coupons c WHERE c.store_id = s.id) AS coupon_count
            FROM stores s
            ORDER BY s.name COLLATE NOCASE
            """.trimIndent(),
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.toStore())
            }
        }
    }

    override suspend fun findStore(id: Long): Store? = withContext(Dispatchers.IO) {
        findStore(helper.readableDatabase, id)
    }

    override suspend fun storeExists(id: Long): Boolean = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery(
            "SELECT 1 FROM stores WHERE id = ?",
            arrayOf(id.toString()),
        ).use { it.moveToFirst() }
    }

    override suspend fun createStore(request: StoreRequest, now: String): Store =
        withContext(Dispatchers.IO) {
            val database = helper.writableDatabase
            val values = ContentValues().apply {
                put("name", request.name)
                put("category", request.category)
                put("address", request.address)
                put("notes", request.notes)
                put("created_at", now)
                put("updated_at", now)
            }
            val id = database.insertOrThrow("stores", null, values)
            checkNotNull(findStore(database, id)) { "Store $id not found after insert" }
        }

    override suspend fun updateStore(id: Long, request: StoreRequest, now: String): Store? =
        withContext(Dispatchers.IO) {
            val database = helper.writableDatabase
            val values = ContentValues().apply {
                put("name", request.name)
                put("category", request.category)
                put("address", request.address)
                put("notes", request.notes)
                put("updated_at", now)
            }
            val updated = database.update("stores", values, "id = ?", arrayOf(id.toString()))
            if (updated == 0) null else findStore(database, id)
        }

    override suspend fun deleteStore(id: Long): Boolean = withContext(Dispatchers.IO) {
        helper.writableDatabase.delete("stores", "id = ?", arrayOf(id.toString())) > 0
    }

    override suspend fun countReceipts(storeId: Long, from: String?, to: String?): Long =
        withContext(Dispatchers.IO) {
            val filter = dateFilter(from, to)
            helper.readableDatabase.rawQuery(
                "SELECT COUNT(*) FROM receipts WHERE store_id = ?${filter.sql}",
                arrayOf(storeId.toString(), *filter.values),
            ).use { cursor ->
                cursor.moveToFirst()
                cursor.getLong(0)
            }
        }

    override suspend fun listReceipts(
        storeId: Long,
        from: String?,
        to: String?,
        limit: Int,
        offset: Int,
    ): List<Receipt> = withContext(Dispatchers.IO) {
        val database = helper.readableDatabase
        val filter = dateFilter(from, to)
        val receipts = database.rawQuery(
            """
            SELECT * FROM receipts
            WHERE store_id = ?${filter.sql}
            ORDER BY COALESCE(purchase_date, created_at) DESC, id DESC
            LIMIT ? OFFSET ?
            """.trimIndent(),
            arrayOf(storeId.toString(), *filter.values, limit.toString(), offset.toString()),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.toReceipt())
            }
        }
        val items = loadItemsByReceipt(database, receipts.map { it.id })
        receipts.map { it.copy(items = items[it.id].orEmpty()) }
    }

    override suspend fun findReceipt(id: Long): Receipt? = withContext(Dispatchers.IO) {
        findReceipt(helper.readableDatabase, id)
    }

    override suspend fun createReceipt(
        storeId: Long,
        request: ReceiptRequest,
        now: String,
    ): Receipt = withContext(Dispatchers.IO) {
        val database = helper.writableDatabase
        database.inTransaction {
            val receiptId = insertReceipt(database, storeId, request, now)
            insertItems(database, receiptId, request.items)
            checkNotNull(findReceipt(database, receiptId)) {
                "Receipt $receiptId not found after insert"
            }
        }
    }

    override suspend fun updateReceipt(
        id: Long,
        request: ReceiptRequest,
        now: String,
    ): Receipt? = withContext(Dispatchers.IO) {
        val database = helper.writableDatabase
        if (!receiptExists(database, id)) return@withContext null
        database.inTransaction {
            val values = ContentValues().apply {
                put("merchant_name", request.merchantName)
                put("purchase_date", request.purchaseDate)
                put("total_cents", request.totalCents)
                put("currency", request.currency)
                put("tax_cents", request.taxCents)
                put("category", request.category)
                put("notes", request.notes)
                put("image_path", request.imagePath)
                put("raw_ocr_text", request.rawOcrText)
                put("updated_at", now)
            }
            database.update("receipts", values, "id = ?", arrayOf(id.toString()))
            database.delete("receipt_items", "receipt_id = ?", arrayOf(id.toString()))
            insertItems(database, id, request.items)
            findReceipt(database, id)
        }
    }

    override suspend fun deleteReceipt(id: Long): Boolean = withContext(Dispatchers.IO) {
        helper.writableDatabase.delete("receipts", "id = ?", arrayOf(id.toString())) > 0
    }

    override suspend fun countCoupons(storeId: Long, status: CouponStatus?): Long =
        withContext(Dispatchers.IO) {
            val filter = if (status == null) "" else " AND status = ?"
            val args = buildList {
                add(storeId.toString())
                status?.let { add(it.name) }
            }.toTypedArray()
            helper.readableDatabase.rawQuery(
                "SELECT COUNT(*) FROM coupons WHERE store_id = ?$filter",
                args,
            ).use { cursor ->
                cursor.moveToFirst()
                cursor.getLong(0)
            }
        }

    override suspend fun listCoupons(
        storeId: Long,
        status: CouponStatus?,
        limit: Int,
        offset: Int,
    ): List<Coupon> = withContext(Dispatchers.IO) {
        val filter = if (status == null) "" else " AND status = ?"
        val args = buildList {
            add(storeId.toString())
            status?.let { add(it.name) }
            add(limit.toString())
            add(offset.toString())
        }.toTypedArray()
        helper.readableDatabase.rawQuery(
            """
            SELECT * FROM coupons
            WHERE store_id = ?$filter
            ORDER BY CASE WHEN expires_at IS NULL THEN 1 ELSE 0 END, expires_at ASC, id DESC
            LIMIT ? OFFSET ?
            """.trimIndent(),
            args,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.toCoupon())
            }
        }
    }

    override suspend fun findCoupon(id: Long): Coupon? = withContext(Dispatchers.IO) {
        findCoupon(helper.readableDatabase, id)
    }

    override suspend fun createCoupon(
        storeId: Long,
        request: CouponRequest,
        now: String,
    ): Coupon = withContext(Dispatchers.IO) {
        val database = helper.writableDatabase
        database.inTransaction {
            val values = ContentValues().apply {
                put("store_id", storeId)
                put("title", request.title)
                put("code", request.code)
                put("description", request.description)
                put("discount_type", request.discountType.name)
                put("discount_percent", request.discountPercent)
                put("discount_cents", request.discountCents)
                put("currency", request.currency)
                put("expires_at", request.expiresAt)
                put("status", request.status.name)
                put("image_path", request.imagePath)
                put("raw_ocr_text", request.rawOcrText)
                put("notes", request.notes)
                put("used_at", if (request.status == CouponStatus.USED) now else null)
                put("created_at", now)
                put("updated_at", now)
            }
            val id = database.insertOrThrow("coupons", null, values)
            checkNotNull(findCoupon(database, id)) { "Coupon $id not found after insert" }
        }
    }

    override suspend fun updateCoupon(
        id: Long,
        request: CouponRequest,
        now: String,
    ): Coupon? = withContext(Dispatchers.IO) {
        val database = helper.writableDatabase
        database.inTransaction {
            val existing = findCoupon(database, id) ?: return@inTransaction null
            val usedAt = when {
                request.status != CouponStatus.USED -> null
                existing.status == CouponStatus.USED && existing.usedAt != null -> existing.usedAt
                else -> now
            }
            val values = ContentValues().apply {
                put("title", request.title)
                put("code", request.code)
                put("description", request.description)
                put("discount_type", request.discountType.name)
                put("discount_percent", request.discountPercent)
                put("discount_cents", request.discountCents)
                put("currency", request.currency)
                put("expires_at", request.expiresAt)
                put("status", request.status.name)
                put("image_path", request.imagePath)
                put("raw_ocr_text", request.rawOcrText)
                put("notes", request.notes)
                put("used_at", usedAt)
                put("updated_at", now)
            }
            database.update("coupons", values, "id = ?", arrayOf(id.toString()))
            findCoupon(database, id)
        }
    }

    override suspend fun markCouponUsed(id: Long, now: String): Coupon? =
        withContext(Dispatchers.IO) {
            val database = helper.writableDatabase
            database.inTransaction {
                val existing = findCoupon(database, id) ?: return@inTransaction null
                if (existing.status == CouponStatus.USED) return@inTransaction existing
                val values = ContentValues().apply {
                    put("status", CouponStatus.USED.name)
                    put("used_at", now)
                    put("updated_at", now)
                }
                database.update("coupons", values, "id = ?", arrayOf(id.toString()))
                findCoupon(database, id)
            }
        }

    override suspend fun deleteCoupon(id: Long): Boolean = withContext(Dispatchers.IO) {
        helper.writableDatabase.delete("coupons", "id = ?", arrayOf(id.toString())) > 0
    }

    override fun close() {
        helper.close()
    }

    private fun findStore(database: SQLiteDatabase, id: Long): Store? =
        database.rawQuery(
            """
            SELECT s.*,
                   (SELECT COUNT(*) FROM receipts r WHERE r.store_id = s.id) AS receipt_count,
                   (SELECT COUNT(*) FROM coupons c WHERE c.store_id = s.id) AS coupon_count
            FROM stores s
            WHERE s.id = ?
            """.trimIndent(),
            arrayOf(id.toString()),
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.toStore() else null
        }

    private fun findReceipt(database: SQLiteDatabase, id: Long): Receipt? {
        val receipt = database.rawQuery(
            "SELECT * FROM receipts WHERE id = ?",
            arrayOf(id.toString()),
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.toReceipt() else null
        } ?: return null
        return receipt.copy(items = loadItems(database, id))
    }

    private fun findCoupon(database: SQLiteDatabase, id: Long): Coupon? =
        database.rawQuery(
            "SELECT * FROM coupons WHERE id = ?",
            arrayOf(id.toString()),
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.toCoupon() else null
        }

    private fun receiptExists(database: SQLiteDatabase, id: Long): Boolean =
        database.rawQuery(
            "SELECT 1 FROM receipts WHERE id = ?",
            arrayOf(id.toString()),
        ).use { it.moveToFirst() }

    private fun insertReceipt(
        database: SQLiteDatabase,
        storeId: Long,
        request: ReceiptRequest,
        now: String,
    ): Long {
        val values = ContentValues().apply {
            put("store_id", storeId)
            put("merchant_name", request.merchantName)
            put("purchase_date", request.purchaseDate)
            put("total_cents", request.totalCents)
            put("currency", request.currency)
            put("tax_cents", request.taxCents)
            put("category", request.category)
            put("notes", request.notes)
            put("image_path", request.imagePath)
            put("raw_ocr_text", request.rawOcrText)
            put("created_at", now)
            put("updated_at", now)
        }
        return database.insertOrThrow("receipts", null, values)
    }

    private fun insertItems(
        database: SQLiteDatabase,
        receiptId: Long,
        items: List<ReceiptItemInput>,
    ) {
        items.forEach { item ->
            val values = ContentValues().apply {
                put("receipt_id", receiptId)
                put("name", item.name)
                put("quantity", item.quantity)
                put("unit_price_cents", item.unitPriceCents)
                put("total_price_cents", item.totalPriceCents)
            }
            database.insertOrThrow("receipt_items", null, values)
        }
    }

    private fun loadItems(database: SQLiteDatabase, receiptId: Long): List<ReceiptItem> =
        database.rawQuery(
            "SELECT * FROM receipt_items WHERE receipt_id = ? ORDER BY id",
            arrayOf(receiptId.toString()),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.toReceiptItem())
            }
        }

    private fun loadItemsByReceipt(
        database: SQLiteDatabase,
        receiptIds: List<Long>,
    ): Map<Long, List<ReceiptItem>> {
        if (receiptIds.isEmpty()) return emptyMap()
        val placeholders = receiptIds.joinToString(",") { "?" }
        val result = mutableMapOf<Long, MutableList<ReceiptItem>>()
        database.rawQuery(
            "SELECT * FROM receipt_items WHERE receipt_id IN ($placeholders) ORDER BY id",
            receiptIds.map { it.toString() }.toTypedArray(),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val receiptId = cursor.getLong(cursor.getColumnIndexOrThrow("receipt_id"))
                result.getOrPut(receiptId) { mutableListOf() }.add(cursor.toReceiptItem())
            }
        }
        return result
    }

    private fun Cursor.toStore(): Store = Store(
        id = getLong(getColumnIndexOrThrow("id")),
        name = getString(getColumnIndexOrThrow("name")),
        category = getStringOrNull("category"),
        address = getStringOrNull("address"),
        notes = getStringOrNull("notes"),
        receiptCount = getLong(getColumnIndexOrThrow("receipt_count")),
        couponCount = getLong(getColumnIndexOrThrow("coupon_count")),
        createdAt = getString(getColumnIndexOrThrow("created_at")),
        updatedAt = getString(getColumnIndexOrThrow("updated_at")),
    )

    private fun Cursor.toReceipt(): Receipt = Receipt(
        id = getLong(getColumnIndexOrThrow("id")),
        storeId = getLong(getColumnIndexOrThrow("store_id")),
        merchantName = getStringOrNull("merchant_name"),
        purchaseDate = getStringOrNull("purchase_date"),
        totalCents = getLong(getColumnIndexOrThrow("total_cents")),
        currency = getString(getColumnIndexOrThrow("currency")),
        taxCents = getLongOrNull("tax_cents"),
        category = getStringOrNull("category"),
        notes = getStringOrNull("notes"),
        imagePath = getStringOrNull("image_path"),
        rawOcrText = getStringOrNull("raw_ocr_text"),
        createdAt = getString(getColumnIndexOrThrow("created_at")),
        updatedAt = getString(getColumnIndexOrThrow("updated_at")),
    )

    private fun Cursor.toReceiptItem(): ReceiptItem = ReceiptItem(
        id = getLong(getColumnIndexOrThrow("id")),
        name = getString(getColumnIndexOrThrow("name")),
        quantity = getDouble(getColumnIndexOrThrow("quantity")),
        unitPriceCents = getLong(getColumnIndexOrThrow("unit_price_cents")),
        totalPriceCents = getLong(getColumnIndexOrThrow("total_price_cents")),
    )

    private fun Cursor.toCoupon(): Coupon = Coupon(
        id = getLong(getColumnIndexOrThrow("id")),
        storeId = getLong(getColumnIndexOrThrow("store_id")),
        title = getString(getColumnIndexOrThrow("title")),
        code = getStringOrNull("code"),
        description = getStringOrNull("description"),
        discountType = DiscountType.valueOf(getString(getColumnIndexOrThrow("discount_type"))),
        discountPercent = getLongOrNull("discount_percent")?.toInt(),
        discountCents = getLongOrNull("discount_cents"),
        currency = getStringOrNull("currency"),
        expiresAt = getStringOrNull("expires_at"),
        status = CouponStatus.valueOf(getString(getColumnIndexOrThrow("status"))),
        imagePath = getStringOrNull("image_path"),
        rawOcrText = getStringOrNull("raw_ocr_text"),
        notes = getStringOrNull("notes"),
        usedAt = getStringOrNull("used_at"),
        createdAt = getString(getColumnIndexOrThrow("created_at")),
        updatedAt = getString(getColumnIndexOrThrow("updated_at")),
    )

    private fun Cursor.getStringOrNull(column: String): String? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getString(index)
    }

    private fun Cursor.getLongOrNull(column: String): Long? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getLong(index)
    }

    private data class DateFilter(val sql: String, val values: Array<String>)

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
        val sql = conditions.joinToString(" ").let { if (it.isEmpty()) "" else " $it" }
        return DateFilter(sql, values.toTypedArray())
    }

    private inline fun <T> SQLiteDatabase.inTransaction(block: () -> T): T {
        beginTransaction()
        return try {
            val result = block()
            setTransactionSuccessful()
            result
        } finally {
            endTransaction()
        }
    }

    companion object {
        const val DEFAULT_DATABASE_NAME = "receipt_tracker.db"
    }
}

internal class ReceiptDatabase(context: Context, name: String) :
    SQLiteOpenHelper(context, name, null, DATABASE_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        SCHEMA.forEach(db::execSQL)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
    }

    companion object {
        private const val DATABASE_VERSION = 1

        private val SCHEMA = listOf(
            """
            CREATE TABLE IF NOT EXISTS stores (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                category TEXT,
                address TEXT,
                notes TEXT,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS receipts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                store_id INTEGER NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
                merchant_name TEXT,
                purchase_date TEXT,
                total_cents INTEGER NOT NULL,
                currency TEXT NOT NULL DEFAULT 'EUR',
                tax_cents INTEGER,
                category TEXT,
                notes TEXT,
                image_path TEXT,
                raw_ocr_text TEXT,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS idx_receipts_store ON receipts(store_id)",
            "CREATE INDEX IF NOT EXISTS idx_receipts_date ON receipts(purchase_date)",
            """
            CREATE TABLE IF NOT EXISTS receipt_items (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                receipt_id INTEGER NOT NULL REFERENCES receipts(id) ON DELETE CASCADE,
                name TEXT NOT NULL,
                quantity REAL NOT NULL DEFAULT 1,
                unit_price_cents INTEGER NOT NULL DEFAULT 0,
                total_price_cents INTEGER NOT NULL
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS idx_receipt_items_receipt ON receipt_items(receipt_id)",
            """
            CREATE TABLE IF NOT EXISTS coupons (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                store_id INTEGER NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
                title TEXT NOT NULL,
                code TEXT,
                description TEXT,
                discount_type TEXT NOT NULL DEFAULT 'OTHER',
                discount_percent INTEGER,
                discount_cents INTEGER,
                currency TEXT,
                expires_at TEXT,
                status TEXT NOT NULL DEFAULT 'ACTIVE',
                image_path TEXT,
                raw_ocr_text TEXT,
                notes TEXT,
                used_at TEXT,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS idx_coupons_store ON coupons(store_id)",
            "CREATE INDEX IF NOT EXISTS idx_coupons_status ON coupons(status)",
        )
    }
}
