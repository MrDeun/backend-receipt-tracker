package org.example.db

import org.example.config.AppConfig
import org.sqlite.SQLiteDataSource
import java.nio.file.Files
import java.sql.Connection

class Database(config: AppConfig) {
    private val dataSource: SQLiteDataSource

    init {
        Files.createDirectories(config.dataDir)
        dataSource = SQLiteDataSource().apply {
            url = "jdbc:sqlite:${config.dbFile.toAbsolutePath()}"
        }
        migrate()
    }

    fun <T> withConnection(block: (Connection) -> T): T =
        dataSource.connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.execute("PRAGMA foreign_keys = ON")
                statement.execute("PRAGMA busy_timeout = 5000")
            }
            block(connection)
        }

    private fun migrate() {
        withConnection { connection ->
            connection.createStatement().use { statement ->
                statement.execute("PRAGMA journal_mode = WAL")
                SCHEMA.forEach(statement::executeUpdate)
            }
        }
    }

    companion object {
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
