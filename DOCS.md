# Receipt Tracker Documentation

Detailed reference for the Receipt Tracker Android library.

## Table of contents

- [Architecture](#architecture)
- [Installation](#installation)
- [Quick start](#quick-start)
- [Public API](#public-api)
  - [LocalReceiptTracker](#localreceipttracker)
  - [ReceiptTracker](#receipttracker)
  - [Models](#models)
  - [Scanning and OCR](#scanning-and-ocr)
  - [Configuration](#configuration)
- [Storage](#storage)
  - [SqliteReceiptStorage](#sqlitereceiptstorage)
  - [InMemoryReceiptStorage](#inmemoryreceiptstorage)
- [Parsing behavior](#parsing-behavior)
- [Validation and errors](#validation-and-errors)
- [Data model and database schema](#data-model-and-database-schema)
- [Testing](#testing)
- [Publishing](#publishing)
- [Design notes and limitations](#design-notes-and-limitations)

## Architecture

The project is split into two Gradle modules:

```text
:core
  Pure Kotlin/JVM. No Android dependencies.
  - Models, validation, parsers
  - ReceiptTracker service
  - ReceiptStorage and OcrEngine interfaces
  - InMemoryReceiptStorage
  - Unit tests

:receipt-tracker
  Android library (AAR).
  - SqliteReceiptStorage (SQLiteOpenHelper)
  - MlKitOcrEngine (Google ML Kit)
  - ScannedImageStore (filesystem)
  - LocalReceiptTracker facade
```

`:receipt-tracker` exposes `:core` as an `api` dependency, so consumers get all domain types
transitively.

`ReceiptTracker` contains all business logic (validation, pagination, cascade semantics, scanning)
and delegates persistence to a `ReceiptStorage` and OCR to an `OcrEngine`. This keeps the domain
portable and testable on the JVM while the Android module supplies concrete implementations.

## Installation

### From local Maven

```bash
./gradlew publishToMavenLocal
```

```kotlin
// app/build.gradle.kts
dependencies {
    implementation("org.example:receipt-tracker:1.0-SNAPSHOT")
}
```

### From source

```kotlin
// settings.gradle.kts
include(":receipt-tracker")
```

```kotlin
// app/build.gradle.kts
dependencies {
    implementation(project(":receipt-tracker"))
}
```

## Quick start

```kotlin
val tracker = LocalReceiptTracker.create(context)

lifecycleScope.launch {
    val store = tracker.createStore(
        StoreRequest(name = "REWE", category = "Groceries", address = "Main St 1"),
    )

    // Scan a receipt image chosen with the photo picker.
    val scan = tracker.scanReceipt(uri)
    val draft = scan.receipt ?: return@launch

    val receipt = tracker.createReceipt(
        storeId = store.id,
        request = ReceiptRequest(
            merchantName = draft.merchantName,
            purchaseDate = draft.purchaseDate,
            totalCents = draft.totalCents ?: 0,
            taxCents = draft.taxCents,
            rawOcrText = scan.rawText,
            imagePath = scan.imagePath,
        ),
    )

    val page = tracker.listReceipts(store.id, limit = 20)
}

tracker.close()
```

`LocalReceiptTracker` is `AutoCloseable`; always call `close()` (or use it in a `use { }` block) to
release the ML Kit recognizer and the database helper.

## Public API

### LocalReceiptTracker

Package `org.example.receipttracker.android`. The Android entry point that wires SQLite storage,
ML Kit OCR, and image storage together.

```kotlin
class LocalReceiptTracker : AutoCloseable {
    companion object {
        fun create(
            context: Context,
            config: LocalReceiptTrackerConfig = LocalReceiptTrackerConfig(),
        ): LocalReceiptTracker
    }

    // Stores
    suspend fun listStores(): List<Store>
    suspend fun getStore(id: Long): Store
    suspend fun createStore(request: StoreRequest): Store
    suspend fun updateStore(id: Long, request: StoreRequest): Store
    suspend fun deleteStore(id: Long)

    // Receipts
    suspend fun listReceipts(
        storeId: Long,
        from: String? = null,
        to: String? = null,
        limit: Int? = null,
        offset: Int? = null,
    ): ReceiptPage
    suspend fun getReceipt(id: Long): Receipt
    suspend fun createReceipt(storeId: Long, request: ReceiptRequest): Receipt
    suspend fun updateReceipt(id: Long, request: ReceiptRequest): Receipt
    suspend fun deleteReceipt(id: Long)

    // Coupons
    suspend fun listCoupons(
        storeId: Long,
        status: CouponStatus? = null,
        limit: Int? = null,
        offset: Int? = null,
    ): CouponPage
    suspend fun getCoupon(id: Long): Coupon
    suspend fun createCoupon(storeId: Long, request: CouponRequest): Coupon
    suspend fun updateCoupon(id: Long, request: CouponRequest): Coupon
    suspend fun markCouponUsed(id: Long): Coupon
    suspend fun deleteCoupon(id: Long)

    // Scanning
    suspend fun scanReceipt(image: ByteArray): ScanResult
    suspend fun scanReceipt(bitmap: Bitmap): ScanResult
    suspend fun scanReceipt(uri: Uri): ScanResult
    suspend fun scanReceipt(image: InputImage): ScanResult

    suspend fun scanCoupon(image: ByteArray): ScanResult
    suspend fun scanCoupon(bitmap: Bitmap): ScanResult
    suspend fun scanCoupon(uri: Uri): ScanResult
    suspend fun scanCoupon(image: InputImage): ScanResult

    override fun close()
}
```

When scanning from `ByteArray`, `Bitmap`, or `Uri`, the image is persisted to app-internal storage and
its absolute path is returned in `ScanResult.imagePath`. Scanning from an `InputImage` skips image
persistence (no `imagePath` is produced).

### ReceiptTracker

Package `org.example.receipttracker` (`:core`). The platform-independent service. Use it directly on
the JVM (e.g., with `InMemoryReceiptStorage`) or provide custom `ReceiptStorage`/`OcrEngine`
implementations.

```kotlin
class ReceiptTracker(
    storage: ReceiptStorage,
    ocr: OcrEngine? = null,
    val config: ReceiptTrackerConfig = ReceiptTrackerConfig(),
) : AutoCloseable {
    // Same CRUD surface as LocalReceiptTracker, plus:
    fun scanReceiptText(text: String, imagePath: String? = null): ScanResult
    fun scanCouponText(text: String, imagePath: String? = null): ScanResult
    suspend fun scanReceipt(image: ByteArray, imagePath: String? = null): ScanResult
    suspend fun scanCoupon(image: ByteArray, imagePath: String? = null): ScanResult
}
```

`scanReceiptText`/`scanCouponText` parse already-extracted OCR text synchronously and require no OCR
engine. The byte-array scan overloads require a configured `OcrEngine`.

### Models

All models are `kotlinx.serialization` `@Serializable` data classes in
`org.example.receipttracker`.

**Store**

```kotlin
data class Store(
    val id: Long,
    val name: String,
    val category: String? = null,
    val address: String? = null,
    val notes: String? = null,
    val receiptCount: Long = 0,
    val couponCount: Long = 0,
    val createdAt: String,
    val updatedAt: String,
)

data class StoreRequest(
    val name: String,
    val category: String? = null,
    val address: String? = null,
    val notes: String? = null,
)
```

**Receipt**

```kotlin
data class Receipt(
    val id: Long,
    val storeId: Long,
    val merchantName: String? = null,
    val purchaseDate: String? = null,
    val totalCents: Long,
    val currency: String = "EUR",
    val taxCents: Long? = null,
    val category: String? = null,
    val notes: String? = null,
    val imagePath: String? = null,
    val rawOcrText: String? = null,
    val items: List<ReceiptItem> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
)

data class ReceiptItem(
    val id: Long = 0,
    val name: String,
    val quantity: Double = 1.0,
    val unitPriceCents: Long = 0,
    val totalPriceCents: Long,
)

data class ReceiptRequest(
    val merchantName: String? = null,
    val purchaseDate: String? = null,
    val totalCents: Long,
    val currency: String = "EUR",
    val taxCents: Long? = null,
    val category: String? = null,
    val notes: String? = null,
    val imagePath: String? = null,
    val rawOcrText: String? = null,
    val items: List<ReceiptItemInput> = emptyList(),
)

data class ReceiptItemInput(
    val name: String,
    val quantity: Double = 1.0,
    val unitPriceCents: Long = 0,
    val totalPriceCents: Long,
)

data class ReceiptPage(
    val items: List<Receipt>,
    val total: Long,
    val limit: Int,
    val offset: Int,
)
```

**Coupon**

```kotlin
enum class DiscountType { PERCENTAGE, FIXED_AMOUNT, OTHER }
enum class CouponStatus { ACTIVE, USED, EXPIRED }

data class Coupon(
    val id: Long,
    val storeId: Long,
    val title: String,
    val code: String? = null,
    val description: String? = null,
    val discountType: DiscountType = DiscountType.OTHER,
    val discountPercent: Int? = null,
    val discountCents: Long? = null,
    val currency: String? = null,
    val expiresAt: String? = null,
    val status: CouponStatus = CouponStatus.ACTIVE,
    val imagePath: String? = null,
    val rawOcrText: String? = null,
    val notes: String? = null,
    val usedAt: String? = null,
    val createdAt: String,
    val updatedAt: String,
)

data class CouponRequest(
    val title: String,
    val code: String? = null,
    val description: String? = null,
    val discountType: DiscountType = DiscountType.OTHER,
    val discountPercent: Int? = null,
    val discountCents: Long? = null,
    val currency: String? = null,
    val expiresAt: String? = null,
    val status: CouponStatus = CouponStatus.ACTIVE,
    val imagePath: String? = null,
    val rawOcrText: String? = null,
    val notes: String? = null,
)

data class CouponPage(
    val items: List<Coupon>,
    val total: Long,
    val limit: Int,
    val offset: Int,
)
```

**Scan drafts and results**

```kotlin
data class ReceiptDraft(
    val merchantName: String? = null,
    val purchaseDate: String? = null,
    val totalCents: Long? = null,
    val currency: String = "EUR",
    val taxCents: Long? = null,
    val items: List<ReceiptItem> = emptyList(),
)

data class CouponDraft(
    val title: String? = null,
    val code: String? = null,
    val description: String? = null,
    val discountType: DiscountType = DiscountType.OTHER,
    val discountPercent: Int? = null,
    val discountCents: Long? = null,
    val currency: String? = null,
    val expiresAt: String? = null,
)

data class ScanResult(
    val kind: String,              // "receipt" or "coupon"
    val imagePath: String? = null,
    val rawText: String,
    val receipt: ReceiptDraft? = null,
    val coupon: CouponDraft? = null,
    val warnings: List<String> = emptyList(),
)
```

Drafts contain best-effort parsed values; fields that could not be detected are `null`, and the
corresponding warning string (e.g., `merchant_not_detected`) is added to `warnings`. Drafts are not
persisted directly — map them into a `ReceiptRequest`/`CouponRequest` and create the entity.

### Scanning and OCR

```kotlin
interface OcrEngine : AutoCloseable {
    val name: String
    suspend fun extractText(image: ByteArray): String
    override fun close() {}
}
```

The Android implementation is `MlKitOcrEngine`, which uses ML Kit's Latin text recognizer and exposes
an additional `extractText(image: InputImage)` overload. `ReceiptTracker` validates images before OCR:

- empty image -> `empty_image`
- larger than `maxImageBytes` -> `image_too_large`
- OCR produced no text -> `empty_text`
- no engine configured -> `ocr_unavailable`

`ScannedImageStore` writes images under `filesDir/<imageDirectory>` with a UUID filename and a
detected extension (`.jpg`, `.png`, or `.img`). `Bitmap` inputs are JPEG-compressed at quality 90
before saving.

### Configuration

```kotlin
data class LocalReceiptTrackerConfig(
    val databaseName: String = "receipt_tracker.db",
    val imageDirectory: String = "scanned-images",
    val defaultPageSize: Int = 50,
    val maxPageSize: Int = 200,
    val maxImageBytes: Long = 15L * 1024 * 1024,
)
```

```kotlin
data class ReceiptTrackerConfig(
    val defaultPageSize: Int = 50,
    val maxPageSize: Int = 200,
    val maxImageBytes: Long = 15L * 1024 * 1024,
)
```

Page resolution rules: `limit` defaults to `defaultPageSize` and is clamped into `1..maxPageSize`;
`offset` defaults to `0` and cannot go below `0`.

## Storage

```kotlin
interface ReceiptStorage : AutoCloseable {
    suspend fun listStores(): List<Store>
    suspend fun findStore(id: Long): Store?
    suspend fun storeExists(id: Long): Boolean
    suspend fun createStore(request: StoreRequest, now: String): Store
    suspend fun updateStore(id: Long, request: StoreRequest, now: String): Store?
    suspend fun deleteStore(id: Long): Boolean
    suspend fun countReceipts(storeId: Long, from: String?, to: String?): Long
    suspend fun listReceipts(storeId: Long, from: String?, to: String?, limit: Int, offset: Int): List<Receipt>
    suspend fun findReceipt(id: Long): Receipt?
    suspend fun createReceipt(storeId: Long, request: ReceiptRequest, now: String): Receipt
    suspend fun updateReceipt(id: Long, request: ReceiptRequest, now: String): Receipt?
    suspend fun deleteReceipt(id: Long): Boolean
    suspend fun countCoupons(storeId: Long, status: CouponStatus?): Long
    suspend fun listCoupons(storeId: Long, status: CouponStatus?, limit: Int, offset: Int): List<Coupon>
    suspend fun findCoupon(id: Long): Coupon?
    suspend fun createCoupon(storeId: Long, request: CouponRequest, now: String): Coupon
    suspend fun updateCoupon(id: Long, request: CouponRequest, now: String): Coupon?
    suspend fun markCouponUsed(id: Long, now: String): Coupon?
    suspend fun deleteCoupon(id: Long): Boolean
    override fun close() {}
}
```

Implementations return `null`/`false` for missing rows; converting that into a
`ReceiptTrackerException` is `ReceiptTracker`'s responsibility.

### SqliteReceiptStorage

```kotlin
class SqliteReceiptStorage(
    context: Context,
    databaseName: String = "receipt_tracker.db",
) : ReceiptStorage
```

- Backed by `SQLiteOpenHelper` with foreign keys enabled (`onConfigure`).
- All operations run on `Dispatchers.IO`.
- Receipt write/replace runs in a transaction; items are replaced on update.
- Deleting a store cascades to its receipts, receipt items, and coupons via `ON DELETE CASCADE`.
- Receipt list ordering: `COALESCE(purchase_date, created_at) DESC, id DESC`.
- Coupon list ordering: coupons with an expiry first (soonest first), then by `id DESC`.

### InMemoryReceiptStorage

`InMemoryReceiptStorage` in `:core` provides the same semantics backed by in-memory maps with an
internal lock. It is intended for tests and JVM usage. It mimics the SQLite behavior for ordering,
filtering, pagination, cascade deletes, and `usedAt` handling.

## Parsing behavior

Parsers are `object`s in `:core` and can be called directly or through `ReceiptTracker` scan methods.

### ReceiptParser

- Merchant: first non-date line with at least two letters.
- Total: keyword-weighted detection (`total`, `grand total`, `gesamtbetrag`, `endbetrag`,
  `summe`, `ttc`, etc.) with exclusions for subtotal/tax/tip; falls back to the largest amount.
- Tax: detected via `tax`, `vat`, `mwst`, `ust`, `igv`.
- Date: ISO `yyyy-MM-dd` and `dd.mm.yyyy`; ambiguous dates are treated day-first.
- Items: lines with a decimal amount; supports quantity-price lines such as `2 x 1,29 2,58`.
- Amounts: both `.` and `,` decimal separators are accepted and converted to integer cents
  (half-up rounding).

### CouponParser

- Title: first line with at least two letters.
- Code: label-based regexes (`coupon code`, `promo code`, `gutscheincode`, etc.) with an uppercase
  token fallback (must contain letters and digits); stopwords are filtered out.
- Discount: percentage from `N%`, or a fixed amount from currency formats (`€`, `$`, `£`, `¥`,
  `CHF`, `EUR`, `USD`, `GBP`, `JPY`); the smallest positive amount is used.
- Expiry: the latest detected date.
- Currency defaults to `EUR` in the Android wrapper.

## Validation and errors

All validation failures throw `ReceiptTrackerException`:

```kotlin
class ReceiptTrackerException(
    val code: String,
    override val message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
```

Common codes:

| Code | Meaning |
| --- | --- |
| `invalid_storeId` / `invalid_receiptId` / `invalid_couponId` | Non-positive ID |
| `store_not_found` | Referenced store does not exist |
| `receipt_not_found` / `coupon_not_found` | Entity does not exist |
| `invalid_name` / `invalid_title` / `invalid_itemName` | Blank or too long required name |
| `invalid_field` | Optional field too long |
| `invalid_currency` | Not a 3-letter ISO code |
| `invalid_purchaseDate` / `invalid_expiresAt` / `invalid_from` / `invalid_to` | Not ISO `yyyy-MM-dd` |
| `invalid_totalCents` / `invalid_taxCents` / `invalid_discountCents` | Negative money value |
| `invalid_quantity` | Item quantity <= 0 |
| `too_many_items` | More than 500 items on a receipt |
| `invalid_discount` | Bad percent range or missing type-specific value |
| `empty_image` / `empty_text` / `invalid_image` | Scan input problems |
| `image_too_large` | Exceeds configured byte limit |
| `ocr_unavailable` | Byte-array scan with no OCR engine |

Validation rules enforced by `ReceiptTracker`:

- Store name required (max 160), category max 120, address max 500.
- Receipt `totalCents` and `taxCents` non-negative; item quantity positive; <= 500 items.
- Coupon title required (max 200); `discountPercent` in `0..100`; `PERCENTAGE` requires a percent;
  `FIXED_AMOUNT` requires `discountCents`.
- Currency is upper-cased and must match `[A-Z]{3}`; defaults to `EUR`.
- Dates are normalized to ISO `yyyy-MM-dd`.

## Data model and database schema

Conventions:

- Money: `Long` cents.
- Dates: ISO `yyyy-MM-dd` strings.
- Timestamps: ISO-8601 strings (`Instant.now().toString()`).

Tables (SQLite):

```text
stores(id, name, category, address, notes, created_at, updated_at)

receipts(id, store_id, merchant_name, purchase_date, total_cents, currency,
         tax_cents, category, notes, image_path, raw_ocr_text, created_at, updated_at)

receipt_items(id, receipt_id, name, quantity, unit_price_cents, total_price_cents)

coupons(id, store_id, title, code, description, discount_type, discount_percent,
        discount_cents, currency, expires_at, status, image_path, raw_ocr_text,
        notes, used_at, created_at, updated_at)
```

Foreign keys: `receipts.store_id`, `coupons.store_id` -> `stores(id)`;
`receipt_items.receipt_id` -> `receipts(id)`; all `ON DELETE CASCADE`.

Indexes: `receipts(store_id)`, `receipts(purchase_date)`, `receipt_items(receipt_id)`,
`coupons(store_id)`, `coupons(status)`.

## Testing

The `:core` module is fully unit-tested:

```bash
./gradlew :core:test
```

Test suites cover receipt/coupon parsing, text/amount parsing helpers, store/receipt/coupon CRUD,
filtering, pagination, cascade deletes, validation error codes, and scan flows using
`InMemoryReceiptStorage`.

The Android module has no instrumentation tests (OCR runtime verification requires a device or
emulator).

## Publishing

Both modules are configured with `maven-publish`:

```bash
./gradlew publishToMavenLocal
```

Publications:

- `org.example:core:1.0-SNAPSHOT`
- `org.example:receipt-tracker:1.0-SNAPSHOT` (release variant + sources)

## Design notes and limitations

- `:core` has no Android or server dependencies; the only server remnants are gone.
- OCR is on-device via ML Kit; no localhost server, HTTP API, Netty, JDBC, or Tesseract runtime.
- SQLite is accessed through `SQLiteOpenHelper` (no Room/KSP).
- `onUpgrade` is currently a no-op; schema changes require a migration strategy before shipping.
- The parsers are heuristic and optimized for Latin-script European receipts/coupons; results may
  vary and should be presented as editable drafts before saving.
- `InputImage` scans do not persist the source image.
