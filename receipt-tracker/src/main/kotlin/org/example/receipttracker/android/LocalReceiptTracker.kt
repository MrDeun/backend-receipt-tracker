package org.example.receipttracker.android

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import org.example.receipttracker.Coupon
import org.example.receipttracker.CouponPage
import org.example.receipttracker.CouponRequest
import org.example.receipttracker.CouponStatus
import org.example.receipttracker.Receipt
import org.example.receipttracker.ReceiptPage
import org.example.receipttracker.ReceiptRequest
import org.example.receipttracker.ReceiptTracker
import org.example.receipttracker.ScanResult
import org.example.receipttracker.Store
import org.example.receipttracker.StoreRequest

class LocalReceiptTracker private constructor(
    private val tracker: ReceiptTracker,
    private val images: ScannedImageStore,
    private val mlKit: MlKitOcrEngine,
) : AutoCloseable {

    suspend fun listStores(): List<Store> = tracker.listStores()

    suspend fun getStore(id: Long): Store = tracker.getStore(id)

    suspend fun createStore(request: StoreRequest): Store = tracker.createStore(request)

    suspend fun updateStore(id: Long, request: StoreRequest): Store =
        tracker.updateStore(id, request)

    suspend fun deleteStore(id: Long) = tracker.deleteStore(id)

    suspend fun listReceipts(
        storeId: Long,
        from: String? = null,
        to: String? = null,
        limit: Int? = null,
        offset: Int? = null,
    ): ReceiptPage = tracker.listReceipts(storeId, from, to, limit, offset)

    suspend fun getReceipt(id: Long): Receipt = tracker.getReceipt(id)

    suspend fun createReceipt(storeId: Long, request: ReceiptRequest): Receipt =
        tracker.createReceipt(storeId, request)

    suspend fun updateReceipt(id: Long, request: ReceiptRequest): Receipt =
        tracker.updateReceipt(id, request)

    suspend fun deleteReceipt(id: Long) = tracker.deleteReceipt(id)

    suspend fun listCoupons(
        storeId: Long,
        status: CouponStatus? = null,
        limit: Int? = null,
        offset: Int? = null,
    ): CouponPage = tracker.listCoupons(storeId, status, limit, offset)

    suspend fun getCoupon(id: Long): Coupon = tracker.getCoupon(id)

    suspend fun createCoupon(storeId: Long, request: CouponRequest): Coupon =
        tracker.createCoupon(storeId, request)

    suspend fun updateCoupon(id: Long, request: CouponRequest): Coupon =
        tracker.updateCoupon(id, request)

    suspend fun markCouponUsed(id: Long): Coupon = tracker.markCouponUsed(id)

    suspend fun deleteCoupon(id: Long) = tracker.deleteCoupon(id)

    suspend fun scanReceipt(image: ByteArray): ScanResult {
        val path = images.save(image)
        return tracker.scanReceipt(image, path)
    }

    suspend fun scanReceipt(bitmap: Bitmap): ScanResult = scanReceipt(images.encode(bitmap))

    suspend fun scanReceipt(uri: Uri): ScanResult = scanReceipt(images.read(uri))

    suspend fun scanReceipt(image: InputImage): ScanResult =
        tracker.scanReceiptText(mlKit.extractText(image))

    suspend fun scanCoupon(image: ByteArray): ScanResult {
        val path = images.save(image)
        return tracker.scanCoupon(image, path)
    }

    suspend fun scanCoupon(bitmap: Bitmap): ScanResult = scanCoupon(images.encode(bitmap))

    suspend fun scanCoupon(uri: Uri): ScanResult = scanCoupon(images.read(uri))

    suspend fun scanCoupon(image: InputImage): ScanResult =
        tracker.scanCouponText(mlKit.extractText(image))

    override fun close() {
        tracker.close()
    }

    companion object {
        fun create(
            context: Context,
            config: LocalReceiptTrackerConfig = LocalReceiptTrackerConfig(),
        ): LocalReceiptTracker {
            val storage = SqliteReceiptStorage(context, config.databaseName)
            val ocr = MlKitOcrEngine()
            val tracker = ReceiptTracker(storage, ocr, config.toTrackerConfig())
            val images = ScannedImageStore(context, config.imageDirectory, config.maxImageBytes)
            return LocalReceiptTracker(tracker, images, ocr)
        }
    }
}
