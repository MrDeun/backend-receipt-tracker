package org.example.receipttracker

class InMemoryReceiptStorage : ReceiptStorage {
    private val lock = Any()

    private val stores = LinkedHashMap<Long, Store>()
    private val receipts = LinkedHashMap<Long, Receipt>()
    private val coupons = LinkedHashMap<Long, Coupon>()

    private var storeSequence = 0L
    private var receiptSequence = 0L
    private var couponSequence = 0L
    private var itemSequence = 0L

    override suspend fun listStores(): List<Store> = synchronized(lock) {
        stores.values
            .map { it.withCounts() }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    override suspend fun findStore(id: Long): Store? = synchronized(lock) {
        stores[id]?.withCounts()
    }

    override suspend fun storeExists(id: Long): Boolean = synchronized(lock) {
        stores.containsKey(id)
    }

    override suspend fun createStore(request: StoreRequest, now: String): Store = synchronized(lock) {
        val id = ++storeSequence
        val store = Store(
            id = id,
            name = request.name,
            category = request.category,
            address = request.address,
            notes = request.notes,
            createdAt = now,
            updatedAt = now,
        )
        stores[id] = store
        store
    }

    override suspend fun updateStore(id: Long, request: StoreRequest, now: String): Store? = synchronized(lock) {
        val existing = stores[id] ?: return@synchronized null
        val updated = existing.copy(
            name = request.name,
            category = request.category,
            address = request.address,
            notes = request.notes,
            updatedAt = now,
        )
        stores[id] = updated
        updated.withCounts()
    }

    override suspend fun deleteStore(id: Long): Boolean = synchronized(lock) {
        if (stores.remove(id) == null) return@synchronized false
        receipts.entries.removeAll { it.value.storeId == id }
        coupons.entries.removeAll { it.value.storeId == id }
        true
    }

    override suspend fun countReceipts(storeId: Long, from: String?, to: String?): Long = synchronized(lock) {
        receipts.values.count { it.storeId == storeId && it.matches(from, to) }.toLong()
    }

    override suspend fun listReceipts(
        storeId: Long,
        from: String?,
        to: String?,
        limit: Int,
        offset: Int,
    ): List<Receipt> = synchronized(lock) {
        receipts.values
            .filter { it.storeId == storeId && it.matches(from, to) }
            .sortedWith(
                compareByDescending<Receipt> { it.purchaseDate ?: it.createdAt }
                    .thenByDescending { it.id },
            )
            .drop(offset)
            .take(limit)
    }

    override suspend fun findReceipt(id: Long): Receipt? = synchronized(lock) {
        receipts[id]
    }

    override suspend fun createReceipt(storeId: Long, request: ReceiptRequest, now: String): Receipt =
        synchronized(lock) {
            val id = ++receiptSequence
            val receipt = Receipt(
                id = id,
                storeId = storeId,
                merchantName = request.merchantName,
                purchaseDate = request.purchaseDate,
                totalCents = request.totalCents,
                currency = request.currency,
                taxCents = request.taxCents,
                category = request.category,
                notes = request.notes,
                imagePath = request.imagePath,
                rawOcrText = request.rawOcrText,
                items = request.items.toReceiptItems(),
                createdAt = now,
                updatedAt = now,
            )
            receipts[id] = receipt
            receipt
        }

    override suspend fun updateReceipt(id: Long, request: ReceiptRequest, now: String): Receipt? =
        synchronized(lock) {
            val existing = receipts[id] ?: return@synchronized null
            val updated = existing.copy(
                merchantName = request.merchantName,
                purchaseDate = request.purchaseDate,
                totalCents = request.totalCents,
                currency = request.currency,
                taxCents = request.taxCents,
                category = request.category,
                notes = request.notes,
                imagePath = request.imagePath,
                rawOcrText = request.rawOcrText,
                items = request.items.toReceiptItems(),
                updatedAt = now,
            )
            receipts[id] = updated
            updated
        }

    override suspend fun deleteReceipt(id: Long): Boolean = synchronized(lock) {
        receipts.remove(id) != null
    }

    override suspend fun countCoupons(storeId: Long, status: CouponStatus?): Long = synchronized(lock) {
        coupons.values.count { it.storeId == storeId && (status == null || it.status == status) }.toLong()
    }

    override suspend fun listCoupons(
        storeId: Long,
        status: CouponStatus?,
        limit: Int,
        offset: Int,
    ): List<Coupon> = synchronized(lock) {
        coupons.values
            .filter { it.storeId == storeId && (status == null || it.status == status) }
            .sortedWith(
                compareBy<Coupon> { it.expiresAt == null }
                    .thenBy { it.expiresAt ?: "" }
                    .thenByDescending { it.id },
            )
            .drop(offset)
            .take(limit)
    }

    override suspend fun findCoupon(id: Long): Coupon? = synchronized(lock) {
        coupons[id]
    }

    override suspend fun createCoupon(storeId: Long, request: CouponRequest, now: String): Coupon =
        synchronized(lock) {
            val id = ++couponSequence
            val coupon = Coupon(
                id = id,
                storeId = storeId,
                title = request.title,
                code = request.code,
                description = request.description,
                discountType = request.discountType,
                discountPercent = request.discountPercent,
                discountCents = request.discountCents,
                currency = request.currency,
                expiresAt = request.expiresAt,
                status = request.status,
                imagePath = request.imagePath,
                rawOcrText = request.rawOcrText,
                notes = request.notes,
                usedAt = if (request.status == CouponStatus.USED) now else null,
                createdAt = now,
                updatedAt = now,
            )
            coupons[id] = coupon
            coupon
        }

    override suspend fun updateCoupon(id: Long, request: CouponRequest, now: String): Coupon? =
        synchronized(lock) {
            val existing = coupons[id] ?: return@synchronized null
            val usedAt = when {
                request.status != CouponStatus.USED -> null
                existing.status == CouponStatus.USED && existing.usedAt != null -> existing.usedAt
                else -> now
            }
            val updated = existing.copy(
                title = request.title,
                code = request.code,
                description = request.description,
                discountType = request.discountType,
                discountPercent = request.discountPercent,
                discountCents = request.discountCents,
                currency = request.currency,
                expiresAt = request.expiresAt,
                status = request.status,
                imagePath = request.imagePath,
                rawOcrText = request.rawOcrText,
                notes = request.notes,
                usedAt = usedAt,
                updatedAt = now,
            )
            coupons[id] = updated
            updated
        }

    override suspend fun markCouponUsed(id: Long, now: String): Coupon? = synchronized(lock) {
        val existing = coupons[id] ?: return@synchronized null
        if (existing.status == CouponStatus.USED) return@synchronized existing
        val updated = existing.copy(
            status = CouponStatus.USED,
            usedAt = now,
            updatedAt = now,
        )
        coupons[id] = updated
        updated
    }

    override suspend fun deleteCoupon(id: Long): Boolean = synchronized(lock) {
        coupons.remove(id) != null
    }

    private fun Store.withCounts(): Store = copy(
        receiptCount = receipts.values.count { it.storeId == id }.toLong(),
        couponCount = coupons.values.count { it.storeId == id }.toLong(),
    )

    private fun Receipt.matches(from: String?, to: String?): Boolean {
        val date = purchaseDate ?: return from == null && to == null
        if (from != null && date < from) return false
        if (to != null && date > to) return false
        return true
    }

    private fun List<ReceiptItemInput>.toReceiptItems(): List<ReceiptItem> = map { item ->
        ReceiptItem(
            id = ++itemSequence,
            name = item.name,
            quantity = item.quantity,
            unitPriceCents = item.unitPriceCents,
            totalPriceCents = item.totalPriceCents,
        )
    }
}
