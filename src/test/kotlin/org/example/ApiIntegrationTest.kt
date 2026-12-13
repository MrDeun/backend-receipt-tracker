package org.example

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import org.example.config.AppConfig
import org.example.model.ApiError
import org.example.model.Coupon
import org.example.model.CouponPage
import org.example.model.CouponRequest
import org.example.model.CouponStatus
import org.example.model.DiscountType
import org.example.model.ParseTextRequest
import org.example.model.Receipt
import org.example.model.ReceiptItemInput
import org.example.model.ReceiptPage
import org.example.model.ReceiptRequest
import org.example.model.ScanResult
import org.example.model.Store
import org.example.model.StoreList
import org.example.model.StoreRequest
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ApiIntegrationTest {

    private lateinit var dataDir: Path
    private lateinit var config: AppConfig

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    @BeforeTest
    fun setUp() {
        dataDir = Files.createTempDirectory("receipt-tracker-test-")
        config = AppConfig(
            host = "127.0.0.1",
            port = 0,
            dataDir = dataDir,
            ocrEnabled = false,
        )
    }

    @AfterTest
    fun tearDown() {
        dataDir.toFile().deleteRecursively()
    }

    @Test
    fun `store receipt and coupon lifecycle`() = apiTest { client ->
        val storeResponse = client.post("/api/stores") {
            contentType(ContentType.Application.Json)
            setBody(StoreRequest(name = "REWE", category = "grocery", address = "Main Street 1"))
        }
        assertEquals(HttpStatusCode.Created, storeResponse.status)
        val store = storeResponse.body<Store>()
        assertEquals("REWE", store.name)

        val list = client.get("/api/stores").body<StoreList>()
        assertEquals(1, list.items.size)
        assertEquals(0L, list.items.single().receiptCount)

        val storeDetail = client.get("/api/stores/${store.id}").body<Store>()
        assertEquals("grocery", storeDetail.category)

        val receiptResponse = client.post("/api/stores/${store.id}/receipts") {
            contentType(ContentType.Application.Json)
            setBody(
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
        }
        assertEquals(HttpStatusCode.Created, receiptResponse.status)
        val receipt = receiptResponse.body<Receipt>()
        assertEquals(457L, receipt.totalCents)
        assertEquals(2, receipt.items.size)

        val receiptDetail = client.get("/api/receipts/${receipt.id}").body<Receipt>()
        assertEquals("2024-05-14", receiptDetail.purchaseDate)
        assertEquals(258L, receiptDetail.items.first { it.name == "Milk" }.totalPriceCents)

        val receiptPage = client.get("/api/stores/${store.id}/receipts?from=2024-01-01&to=2024-12-31")
            .body<ReceiptPage>()
        assertEquals(1L, receiptPage.total)
        assertEquals(1, receiptPage.items.size)

        val filtered = client.get("/api/stores/${store.id}/receipts?from=2025-01-01")
            .body<ReceiptPage>()
        assertEquals(0L, filtered.total)

        val couponResponse = client.post("/api/stores/${store.id}/coupons") {
            contentType(ContentType.Application.Json)
            setBody(
                CouponRequest(
                    title = "20% off everything",
                    code = "SAVE20",
                    discountType = DiscountType.PERCENTAGE,
                    discountPercent = 20,
                    expiresAt = "2025-12-31",
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, couponResponse.status)
        val coupon = couponResponse.body<Coupon>()
        assertEquals(CouponStatus.ACTIVE, coupon.status)

        val used = client.post("/api/coupons/${coupon.id}/use").body<Coupon>()
        assertEquals(CouponStatus.USED, used.status)
        assertNotNull(used.usedAt)

        val couponPage = client.get("/api/stores/${store.id}/coupons?status=USED")
            .body<CouponPage>()
        assertEquals(1L, couponPage.total)

        val storeWithCounts = client.get("/api/stores/${store.id}").body<Store>()
        assertEquals(1L, storeWithCounts.receiptCount)
        assertEquals(1L, storeWithCounts.couponCount)

        val deleteResponse = client.delete("/api/stores/${store.id}")
        assertEquals(HttpStatusCode.NoContent, deleteResponse.status)

        assertEquals(HttpStatusCode.NotFound, client.get("/api/receipts/${receipt.id}").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/coupons/${coupon.id}").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/stores/${store.id}").status)
    }

    @Test
    fun `scan endpoints parse text without OCR`() = apiTest { client ->
        val receiptScan = client.post("/api/scan/receipt/text") {
            contentType(ContentType.Application.Json)
            setBody(
                ParseTextRequest(
                    """
                    REWE Markt GmbH
                    2024-05-14
                    Milk 2 x 1,29 2,58
                    Bread 1,99
                    TOTAL 4,57
                    """.trimIndent(),
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, receiptScan.status)
        val receiptResult = receiptScan.body<ScanResult>()
        assertEquals("receipt", receiptResult.kind)
        assertEquals(457L, receiptResult.receipt?.totalCents)
        assertEquals("REWE Markt GmbH", receiptResult.receipt?.merchantName)

        val couponScan = client.post("/api/scan/coupon/text") {
            contentType(ContentType.Application.Json)
            setBody(
                ParseTextRequest(
                    """
                    SAVE 20% OFF
                    Code: SAVE2024
                    Valid until 2025-12-31
                    """.trimIndent(),
                ),
            )
        }
        val couponResult = couponScan.body<ScanResult>()
        assertEquals("coupon", couponResult.kind)
        assertEquals(20, couponResult.coupon?.discountPercent)
        assertEquals("SAVE2024", couponResult.coupon?.code)
    }

    @Test
    fun `validation and missing resources return structured errors`() = apiTest { client ->
        val invalidStore = client.post("/api/stores") {
            contentType(ContentType.Application.Json)
            setBody(StoreRequest(name = " "))
        }
        assertEquals(HttpStatusCode.BadRequest, invalidStore.status)
        assertEquals("invalid_name", invalidStore.body<ApiError>().error)

        val store = client.post("/api/stores") {
            contentType(ContentType.Application.Json)
            setBody(StoreRequest(name = "Test Store"))
        }.body<Store>()

        val invalidReceipt = client.post("/api/stores/${store.id}/receipts") {
            contentType(ContentType.Application.Json)
            setBody(ReceiptRequest(totalCents = -1))
        }
        assertEquals(HttpStatusCode.BadRequest, invalidReceipt.status)
        assertEquals("invalid_totalCents", invalidReceipt.body<ApiError>().error)

        val missingStore = client.post("/api/stores/999999/receipts") {
            contentType(ContentType.Application.Json)
            setBody(ReceiptRequest(totalCents = 100))
        }
        assertEquals(HttpStatusCode.NotFound, missingStore.status)

        val missingReceipt = client.get("/api/receipts/999999")
        assertEquals(HttpStatusCode.NotFound, missingReceipt.status)

        val malformedId = client.get("/api/stores/not-a-number")
        assertEquals(HttpStatusCode.BadRequest, malformedId.status)
    }

    @Test
    fun `api key protects api and uploads`() {
        val securedConfig = config.copy(apiKey = "top-secret")
        testApplication {
            application { module(securedConfig) }
            val client = createClient {
                install(ContentNegotiation) { json(json) }
            }

            val unauthorized = client.get("/api/stores")
            assertEquals(HttpStatusCode.Unauthorized, unauthorized.status)
            assertEquals("unauthorized", unauthorized.body<ApiError>().error)

            val authorized = client.get("/api/stores") {
                header("X-API-Key", "top-secret")
            }
            assertEquals(HttpStatusCode.OK, authorized.status)

            val health = client.get("/health")
            assertEquals(HttpStatusCode.OK, health.status)
        }
    }

    private fun apiTest(block: suspend ApplicationTestBuilder.(HttpClient) -> Unit) = testApplication {
        application { module(config) }
        val client = createClient {
            install(ContentNegotiation) { json(json) }
        }
        block(client)
    }
}
