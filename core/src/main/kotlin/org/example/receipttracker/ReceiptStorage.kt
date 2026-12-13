package org.example.receipttracker

interface ReceiptStorage : AutoCloseable {
    suspend fun listStores(): List<Store>

    suspend fun findStore(id: Long): Store?

    suspend fun storeExists(id: Long): Boolean

    suspend fun createStore(request: StoreRequest, now: String): Store

    suspend fun updateStore(id: Long, request: StoreRequest, now: String): Store?

    suspend fun deleteStore(id: Long): Boolean

    suspend fun countReceipts(storeId: Long, from: String?, to: String?): Long

    suspend fun listReceipts(
        storeId: Long,
        from: String?,
        to: String?,
        limit: Int,
        offset: Int,
    ): List<Receipt>

    suspend fun findReceipt(id: Long): Receipt?

    suspend fun createReceipt(storeId: Long, request: ReceiptRequest, now: String): Receipt

    suspend fun updateReceipt(id: Long, request: ReceiptRequest, now: String): Receipt?

    suspend fun deleteReceipt(id: Long): Boolean

    suspend fun countCoupons(storeId: Long, status: CouponStatus?): Long

    suspend fun listCoupons(
        storeId: Long,
        status: CouponStatus?,
        limit: Int,
        offset: Int,
    ): List<Coupon>

    suspend fun findCoupon(id: Long): Coupon?

    suspend fun createCoupon(storeId: Long, request: CouponRequest, now: String): Coupon

    suspend fun updateCoupon(id: Long, request: CouponRequest, now: String): Coupon?

    suspend fun markCouponUsed(id: Long, now: String): Coupon?

    suspend fun deleteCoupon(id: Long): Boolean

    override fun close() {}
}
