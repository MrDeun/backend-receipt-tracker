package org.example.repo

import org.example.db.Database
import org.example.model.Store
import org.example.model.StoreRequest
import org.example.support.normalizeName
import org.example.support.normalizeOptional
import java.sql.ResultSet

class StoreRepository(private val db: Database) {

    fun list(): List<Store> = db.withConnection { connection ->
        connection.prepareStatement(
            """
            SELECT s.*,
                   (SELECT COUNT(*) FROM receipts r WHERE r.store_id = s.id) AS receipt_count,
                   (SELECT COUNT(*) FROM coupons c WHERE c.store_id = s.id) AS coupon_count
            FROM stores s
            ORDER BY s.name COLLATE NOCASE
            """.trimIndent(),
        ).use { statement ->
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(rows.toStore())
                }
            }
        }
    }

    fun find(id: Long): Store? = db.withConnection { connection ->
        connection.prepareStatement(
            """
            SELECT s.*,
                   (SELECT COUNT(*) FROM receipts r WHERE r.store_id = s.id) AS receipt_count,
                   (SELECT COUNT(*) FROM coupons c WHERE c.store_id = s.id) AS coupon_count
            FROM stores s
            WHERE s.id = ?
            """.trimIndent(),
        ).use { statement ->
            statement.setLong(1, id)
            statement.executeQuery().use { rows ->
                if (rows.next()) rows.toStore() else null
            }
        }
    }

    fun exists(id: Long): Boolean = db.withConnection { connection ->
        connection.prepareStatement("SELECT 1 FROM stores WHERE id = ?").use { statement ->
            statement.setLong(1, id)
            statement.executeQuery().use { it.next() }
        }
    }

    fun create(request: StoreRequest): Store {
        val name = normalizeName(request.name, "name")
        val category = normalizeOptional(request.category, 120)
        val address = normalizeOptional(request.address, 500)
        val notes = normalizeOptional(request.notes)
        val now = nowIso()

        val id = db.withConnection { connection ->
            connection.prepareStatement(
                """
                INSERT INTO stores (name, category, address, notes, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                java.sql.Statement.RETURN_GENERATED_KEYS,
            ).use { statement ->
                statement.setString(1, name)
                statement.setString(2, category)
                statement.setString(3, address)
                statement.setString(4, notes)
                statement.setString(5, now)
                statement.setString(6, now)
                statement.executeUpdate()
                statement.generatedKeys.use { keys ->
                    check(keys.next()) { "Failed to obtain generated store id" }
                    keys.getLong(1)
                }
            }
        }
        return checkNotNull(find(id)) { "Store $id not found after insert" }
    }

    fun update(id: Long, request: StoreRequest): Store? {
        if (!exists(id)) return null
        val name = normalizeName(request.name, "name")
        val category = normalizeOptional(request.category, 120)
        val address = normalizeOptional(request.address, 500)
        val notes = normalizeOptional(request.notes)

        db.withConnection { connection ->
            connection.prepareStatement(
                """
                UPDATE stores
                SET name = ?, category = ?, address = ?, notes = ?, updated_at = ?
                WHERE id = ?
                """.trimIndent(),
            ).use { statement ->
                statement.setString(1, name)
                statement.setString(2, category)
                statement.setString(3, address)
                statement.setString(4, notes)
                statement.setString(5, nowIso())
                statement.setLong(6, id)
                statement.executeUpdate()
            }
        }
        return find(id)
    }

    fun delete(id: Long): Boolean = db.withConnection { connection ->
        connection.prepareStatement("DELETE FROM stores WHERE id = ?").use { statement ->
            statement.setLong(1, id)
            statement.executeUpdate() > 0
        }
    }

    private fun ResultSet.toStore(): Store = Store(
        id = getLong("id"),
        name = getString("name"),
        category = stringOrNull("category"),
        address = stringOrNull("address"),
        notes = stringOrNull("notes"),
        receiptCount = getLong("receipt_count"),
        couponCount = getLong("coupon_count"),
        createdAt = getString("created_at"),
        updatedAt = getString("updated_at"),
    )
}
