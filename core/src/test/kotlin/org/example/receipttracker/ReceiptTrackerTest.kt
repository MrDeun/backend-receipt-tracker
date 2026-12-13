package org.example.receipttracker

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReceiptTrackerTest {

    private fun tracker(
        config: ReceiptTrackerConfig = ReceiptTrackerConfig(),
        ocr: OcrEngine? = null,
    ): ReceiptTracker = ReceiptTracker(InMemoryReceiptStorage(), ocr, config)

    @Test
    fun `store receipt and coupon lifecycle with cascade delete`() = runTest {
        val tracker = tracker()

        val store = tracker.createStore(
            StoreRequest(name = "REWE", category = "grocery", address = "Main Street 1"),
        )
        assertEquals("REWE", store.name)
        assertEquals(0L, store.receiptCount)

        val stores = tracker.listStores()
        assertEquals(1, stores.size)
        assertEquals("grocery", tracker.getStore(store.id).category)

        val receipt = tracker.createReceipt(
            store.id,
            ReceiptRequest(
                merchantName = "REWE",
                purchaseDate = "2024-05-14",
                totalCents = 457,
                currency = "EUR",
                taxCents = 73,
                items = listOf(
                    ReceiptItemInput("Milk", 2.0, 129, 258),
                    ReceiptItemInput("Bread", 1.0, 199, 199),
                ),
            ),
        )
        assertEquals(457L, receipt.totalCents)
        assertEquals(2, receipt.items.size)

        val receiptDetail = tracker.getReceipt(receipt.id)
        assertEquals("2024-05-14", receiptDetail.purchaseDate)
        assertEquals(258L, receiptDetail.items.first { it.name == "Milk" }.totalPriceCents)

        val page = tracker.listReceipts(store.id, from = "2024-01-01", to = "2024-12-31")
        assertEquals(1L, page.total)
        assertEquals(1, page.items.size)
        assertEquals(0L, tracker.listReceipts(store.id, from = "2025-01-01").total)

        val coupon = tracker.createCoupon(
            store.id,
            CouponRequest(
                title = "20% off everything",
                code = "SAVE20",
                discountType = DiscountType.PERCENTAGE,
                discountPercent = 20,
                expiresAt = "2025-12-31",
            ),
        )
        assertEquals(CouponStatus.ACTIVE, coupon.status)

        val used = tracker.markCouponUsed(coupon.id)
        assertEquals(CouponStatus.USED, used.status)
        assertNotNull(used.usedAt)

        val usedCoupons = tracker.listCoupons(store.id, status = CouponStatus.USED)
        assertEquals(1L, usedCoupons.total)

        val storeWithCounts = tracker.getStore(store.id)
        assertEquals(1L, storeWithCounts.receiptCount)
        assertEquals(1L, storeWithCounts.couponCount)

        tracker.deleteStore(store.id)

        expectError("receipt_not_found") { tracker.getReceipt(receipt.id) }
        expectError("coupon_not_found") { tracker.getCoupon(coupon.id) }
        expectError("store_not_found") { tracker.getStore(store.id) }
    }

    @Test
    fun `receipt update replaces items and delete removes receipt`() = runTest {
        val tracker = tracker()
        val store = tracker.createStore(StoreRequest(name = "Shop"))
        val receipt = tracker.createReceipt(
            store.id,
            ReceiptRequest(
                totalCents = 100,
                items = listOf(ReceiptItemInput("Old", 1.0, 100, 100)),
            ),
        )

        val updated = tracker.updateReceipt(
            receipt.id,
            ReceiptRequest(
                merchantName = "Updated",
                totalCents = 250,
                items = listOf(ReceiptItemInput("New", 1.0, 250, 250)),
            ),
        )
        assertEquals("Updated", updated.merchantName)
        assertEquals(1, updated.items.size)
        assertEquals("New", updated.items.single().name)
        assertEquals(receipt.createdAt, updated.createdAt)

        tracker.deleteReceipt(receipt.id)
        expectError("receipt_not_found") { tracker.getReceipt(receipt.id) }
    }

    @Test
    fun `validation and missing resources expose error codes`() = runTest {
        val tracker = tracker()

        expectError("invalid_name") {
            tracker.createStore(StoreRequest(name = " "))
        }

        val store = tracker.createStore(StoreRequest(name = "Test Store"))

        expectError("invalid_totalCents") {
            tracker.createReceipt(store.id, ReceiptRequest(totalCents = -1))
        }
        expectError("invalid_currency") {
            tracker.createReceipt(store.id, ReceiptRequest(totalCents = 100, currency = "EURO"))
        }
        expectError("invalid_discount") {
            tracker.createCoupon(
                store.id,
                CouponRequest(title = "Bad", discountType = DiscountType.PERCENTAGE),
            )
        }
        expectError("store_not_found") {
            tracker.createReceipt(999999, ReceiptRequest(totalCents = 100))
        }
        expectError("receipt_not_found") { tracker.getReceipt(999999) }
        expectError("coupon_not_found") { tracker.markCouponUsed(999999) }
    }

    @Test
    fun `pagination honors default and maximum page sizes`() = runTest {
        val tracker = tracker(ReceiptTrackerConfig(defaultPageSize = 2, maxPageSize = 3))
        val store = tracker.createStore(StoreRequest(name = "Paginated"))
        repeat(5) { index ->
            tracker.createReceipt(
                store.id,
                ReceiptRequest(totalCents = (index + 1) * 100L),
            )
        }

        val defaults = tracker.listReceipts(store.id)
        assertEquals(5L, defaults.total)
        assertEquals(2, defaults.limit)
        assertEquals(2, defaults.items.size)
        assertEquals(0, defaults.offset)

        val clamped = tracker.listReceipts(store.id, limit = 100, offset = -4)
        assertEquals(3, clamped.limit)
        assertEquals(0, clamped.offset)
        assertEquals(3, clamped.items.size)

        val secondPage = tracker.listReceipts(store.id, limit = 2, offset = 2)
        assertEquals(2, secondPage.items.size)
    }

    @Test
    fun `scan text parses receipts and coupons`() {
        val tracker = tracker()

        val receiptScan = tracker.scanReceiptText(
            """
            REWE Markt GmbH
            2024-05-14
            Milk 2 x 1,29 2,58
            Bread 1,99
            TOTAL 4,57
            """.trimIndent(),
        )
        assertEquals("receipt", receiptScan.kind)
        assertEquals(457L, receiptScan.receipt?.totalCents)
        assertEquals("REWE Markt GmbH", receiptScan.receipt?.merchantName)

        val couponScan = tracker.scanCouponText(
            """
            SAVE 20% OFF
            Code: SAVE2024
            Valid until 2025-12-31
            """.trimIndent(),
        )
        assertEquals("coupon", couponScan.kind)
        assertEquals(20, couponScan.coupon?.discountPercent)
        assertEquals("SAVE2024", couponScan.coupon?.code)
    }

    @Test
    fun `scan image uses configured OCR engine`() = runTest {
        val ocr = FakeOcrEngine("Corner Shop\n01.02.2025\nCoffee 8,50")
        val tracker = tracker(ocr = ocr)

        val result = tracker.scanReceipt(byteArrayOf(1, 2, 3), imagePath = "/tmp/scan.png")

        assertEquals("/tmp/scan.png", result.imagePath)
        assertEquals(850L, result.receipt?.totalCents)
        assertEquals(1, ocr.calls)
    }

    @Test
    fun `scan image rejects missing engine and oversized images`() = runTest {
        val tracker = tracker()
        expectError("ocr_unavailable") { tracker.scanReceipt(byteArrayOf(1)) }

        val tiny = tracker(ReceiptTrackerConfig(maxImageBytes = 2), FakeOcrEngine("text"))
        expectError("image_too_large") { tiny.scanReceipt(byteArrayOf(1, 2, 3)) }
    }

    @Test
    fun `removing a status filter keeps all coupons`() = runTest {
        val tracker = tracker()
        val store = tracker.createStore(StoreRequest(name = "Coupons"))
        val active = tracker.createCoupon(
            store.id,
            CouponRequest(title = "Active", discountType = DiscountType.OTHER),
        )
        tracker.markCouponUsed(active.id)

        val all = tracker.listCoupons(store.id)
        assertEquals(1L, all.total)
        assertNull(all.items.single().expiresAt)
        assertTrue(all.items.single().status == CouponStatus.USED)
    }

    private class FakeOcrEngine(private val text: String) : OcrEngine {
        override val name: String = "fake"
        var calls: Int = 0
            private set

        override suspend fun extractText(image: ByteArray): String {
            calls++
            return text
        }
    }

    private inline fun expectError(expectedCode: String, block: () -> Unit) {
        val error = try {
            block()
            null
        } catch (exception: ReceiptTrackerException) {
            exception
        }
        assertNotNull(error, "Expected ReceiptTrackerException with code $expectedCode")
        assertEquals(expectedCode, error.code)
    }
}
