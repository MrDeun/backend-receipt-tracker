# Receipt Tracker Android Localization - Next Session Todo

## Goal

Convert the existing Ktor/JVM receipt backend into a fully local solution that can be added directly as an Android app dependency.

Requirements:

- Multi-store CRUD.
- Receipts and coupons scoped to stores.
- On-device OCR scanning for receipts and coupons.
- No localhost server, HTTP API, Netty, JDBC, or Tesseract runtime.
- Consumable as an Android library dependency.

## Current State

### Verified working

- Existing Ktor backend is implemented and was tested successfully.
- `./gradlew test` passed before the restructure:
  - `TextParsingTest`
  - `ReceiptParserTest`
  - `CouponParserTest`
  - `ApiIntegrationTest`
- Real OCR smoke test passed with generated images:
  - Receipt parsed merchant `REWE Markt GmbH`, date `2024-05-14`, total `457` cents, tax `73` cents, items Milk/Bread.
  - Coupon parsed title/code/20%/expiry `2025-12-31`.
  - Image serving and cascade deletes were verified.
- Android SDK installed at `/home/mrdeun/Android/Sdk`:
  - `platforms/android-36`
  - `build-tools/36.0.0`
  - `platform-tools`
- Gradle wrapper uses Gradle `9.8.0`.
- JDK is OpenJDK `25.0.5.1`.

### Current repository state

- Android restructuring has not started.
- Root project is still the old single-module Ktor server.
- No `:core` or `:receipt-tracker` module exists yet.
- No `local.properties` file exists yet.
- `.gitignore` already includes `/data/`; add `local.properties` when creating it.
- There are staged initial project files and untracked server source files. Do not commit unless explicitly requested.

## Target Architecture

### Modules

```text
:core
  Pure Kotlin/JVM domain, models, validation, parsers, tracker service,
  storage abstraction, in-memory storage, and unit tests.

:receipt-tracker
  Android library/AAR with SQLite storage, ML Kit OCR, scanned-image storage,
  and a LocalReceiptTracker facade.
```

### Proposed stack

- Kotlin `2.4.21`
- Gradle `9.8.0`
- AGP `9.5.3`
- compileSdk `36`, minSdk `26`, JVM target `17`
- `kotlinx-serialization-json:1.13.0`
- `kotlinx-coroutines-android:1.11.0`
- `kotlinx-coroutines-play-services:1.11.0`
- `com.google.mlkit:text-recognition:16.0.1`
- Android `SQLiteOpenHelper`
- No Room/KSP unless SQLiteOpenHelper proves insufficient.

### Public API direction

```kotlin
interface OcrEngine : AutoCloseable {
    val name: String
    suspend fun extractText(image: ByteArray): String
    override fun close() {}
}

interface ReceiptStorage : AutoCloseable {
    // Store, receipt, and coupon persistence methods
}

class ReceiptTracker(
    storage: ReceiptStorage,
    ocr: OcrEngine? = null,
    config: ReceiptTrackerConfig = ReceiptTrackerConfig(),
) : AutoCloseable {
    // CRUD delegates and scanReceiptText/scanCouponText
}

class LocalReceiptTracker private constructor(...) : AutoCloseable {
    companion object {
        fun create(
            context: Context,
            config: LocalReceiptTrackerConfig = LocalReceiptTrackerConfig(),
        ): LocalReceiptTracker
    }

    // CRUD delegates
    // scanReceipt(Uri/Bitmap/InputImage/ByteArray)
    // scanCoupon(Uri/Bitmap/InputImage/ByteArray)
}
```

## Todo Checklist

### 1. Gradle restructure

- [ ] Update `settings.gradle.kts`:
  - Add `pluginManagement` repositories: `google()`, `mavenCentral()`, `gradlePluginPortal()`.
  - Add `dependencyResolutionManagement` repositories.
  - Include `:core` and `:receipt-tracker`.
- [ ] Replace root `build.gradle.kts` with shared plugin/version config.
- [ ] Add Android flags to `gradle.properties`:
  - `android.useAndroidX=true`
  - `kotlin.code.style=official`
- [ ] Create `local.properties` with `sdk.dir=/home/mrdeun/Android/Sdk`.
- [ ] Add `local.properties` to `.gitignore`.
- [ ] Create `core/build.gradle.kts`.
- [ ] Create `receipt-tracker/build.gradle.kts`.
- [ ] Verify AGP `9.5.3` compatibility with Gradle/Kotlin. If built-in Kotlin conflicts with `kotlin("android")`, adjust the plugin configuration.

### 2. Extract `:core`

- [ ] Move/rewrite package `org.example.receipttracker`.
- [ ] Move `Models.kt`; drop server-only DTOs (`ApiError`, `HealthResponse`, parse-text requests).
- [ ] Move `TextParsing.kt`, `ReceiptParser.kt`, `CouponParser.kt`.
- [ ] Move validation/normalization helpers from `support/Support.kt`.
- [ ] Replace `ApiException` with `ReceiptTrackerException(code, message, cause)`.
- [ ] Expose parser draft models only if useful; keep parser internals `internal` where possible.
- [ ] Add `OcrEngine` interface with `suspend fun extractText(image: ByteArray): String`.
- [ ] Add `ReceiptStorage` interface.
- [ ] Implement `InMemoryReceiptStorage`.
- [ ] Implement `ReceiptTracker` with:
  - Store, receipt, coupon CRUD.
  - Filtering and pagination.
  - Coupon `markUsed`.
  - Cascade delete behavior.
  - `scanReceiptText`, `scanCouponText`.
  - OCR-backed scan using `OcrEngine`.
  - Validation errors via `ReceiptTrackerException`.
- [ ] Add `ReceiptTrackerConfig`:
  - `defaultPageSize`
  - `maxPageSize`
  - `maxImageBytes`

### 3. Core tests

- [ ] Move parser tests and update packages/imports.
- [ ] Rewrite API integration tests as `ReceiptTracker` tests using `InMemoryReceiptStorage`.
- [ ] Add tests for:
  - Store CRUD and not-found errors.
  - Receipt create/list/filter/update/delete.
  - Coupon create/list/filter/use/delete.
  - Cascade store deletion.
  - Pagination limits.
  - Receipt/coupon text scan.
  - Validation error codes.
- [ ] Use `runBlocking` or add `kotlinx-coroutines-test` if needed.

### 4. Android `:receipt-tracker`

- [ ] Add `AndroidManifest.xml`.
- [ ] Add namespace `org.example.receipttracker.android`.
- [ ] Implement `SqliteReceiptStorage`:
  - `SQLiteOpenHelper` with schema matching the old server.
  - Foreign keys enabled in `onConfigure`.
  - Same tables: `stores`, `receipts`, `receipt_items`, `coupons`.
  - Transactions for receipts with items.
  - Cascade delete for store data.
  - `withContext(Dispatchers.IO)` around database operations.
- [ ] Implement `MlKitOcrEngine`:
  - `TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)`.
  - `TextRecognizerOptions` from `com.google.mlkit.vision.text.latin`.
  - Use `kotlinx.coroutines.tasks.await`.
  - Decode `ByteArray` with `BitmapFactory`.
- [ ] Implement `ScannedImageStore`:
  - Write images under `context.filesDir`.
  - Support `Uri`, `Bitmap`, and `ByteArray`.
  - Return absolute image path for `ScanResult.imagePath`.
- [ ] Implement `LocalReceiptTrackerConfig` and `LocalReceiptTracker`.
- [ ] Add scan overloads for `Uri`, `Bitmap`, `InputImage`, and `ByteArray`.
- [ ] Add `consumer-rules.pro` as needed for serialization/ML Kit.
- [ ] Configure `maven-publish` for release AAR and sources.

### 5. Build and verify

- [ ] Run:
  - `./gradlew :core:test`
  - `./gradlew :receipt-tracker:assembleDebug`
  - `./gradlew build`
- [ ] Run `./gradlew publishToMavenLocal` if publishing is configured.
- [ ] Verify consumer usage with `implementation("org.example:receipt-tracker:1.0-SNAPSHOT")`.
- [ ] Compile-only verification is acceptable for ML Kit; runtime OCR needs a device or emulator.
- [ ] Consider adding an Android instrumentation test only if an emulator/device is available.

### 6. Remove obsolete server code

- [ ] Delete old Ktor application files after the core extraction:
  - `Application.kt`
  - `Main.kt`
  - `config/AppConfig.kt`
  - `db/Database.kt`
  - `plugins/*`
  - `repo/*`
  - `routing/*`
  - `storage/FileStorage.kt`
  - server-specific `ocr/OcrEngine.kt`
- [ ] Remove `src/main/resources/logback.xml`.
- [ ] Remove Ktor, Netty, SQLite JDBC, Tess4J, and logback dependencies.
- [ ] Confirm no server-only references remain.

## Data Model and Schema

Money is stored as `Long` cents. Dates are ISO `yyyy-MM-dd` strings. Timestamps are ISO-8601 strings.

### Tables

- `stores`
  - `id`, `name`, `category`, `address`, `notes`, `created_at`, `updated_at`
- `receipts`
  - `id`, `store_id`, `merchant_name`, `purchase_date`, `total_cents`, `currency`, `tax_cents`, `category`, `notes`, `image_path`, `raw_ocr_text`, `created_at`, `updated_at`
- `receipt_items`
  - `id`, `receipt_id`, `name`, `quantity`, `unit_price_cents`, `total_price_cents`
- `coupons`
  - `id`, `store_id`, `title`, `code`, `description`, `discount_type`, `discount_percent`, `discount_cents`, `currency`, `expires_at`, `status`, `image_path`, `raw_ocr_text`, `notes`, `used_at`, `created_at`, `updated_at`

### Enums

- `DiscountType`: `PERCENTAGE`, `FIXED_AMOUNT`, `OTHER`
- `CouponStatus`: `ACTIVE`, `USED`, `EXPIRED`

## Parser and Validation Notes

Keep the existing behavior:

- Receipt total detection uses keyword heuristics, then largest amount fallback.
- Receipt date supports ISO and `dd.mm.yyyy`; day-first by default for ambiguous dates.
- Receipt items require a decimal amount.
- Quantity-price lines such as `2 x 1,29 2,58` are supported.
- Coupon code detection uses label regexes and token fallback.
- Coupon percentages, fixed amounts, and expiry dates are extracted.
- Currency defaults to `EUR` in the Android wrapper.
- Coupon status defaults to `ACTIVE`.
- Receipt and coupon lookup/update/delete require an existing parent store where applicable.

## Key Reference Files

```text
src/main/kotlin/org/example/model/Models.kt
src/main/kotlin/org/example/support/Support.kt
src/main/kotlin/org/example/ocr/TextParsing.kt
src/main/kotlin/org/example/ocr/ReceiptParser.kt
src/main/kotlin/org/example/ocr/CouponParser.kt
src/main/kotlin/org/example/db/Database.kt
src/main/kotlin/org/example/repo/Mappers.kt
src/main/kotlin/org/example/repo/StoreRepository.kt
src/main/kotlin/org/example/repo/ReceiptRepository.kt
src/main/kotlin/org/example/repo/CouponRepository.kt
src/main/kotlin/org/example/routing/ReceiptRoutes.kt
src/main/kotlin/org/example/routing/CouponRoutes.kt
src/test/kotlin/org/example/ocr/TextParsingTest.kt
src/test/kotlin/org/example/ocr/ReceiptParserTest.kt
src/test/kotlin/org/example/ocr/CouponParserTest.kt
src/test/kotlin/org/example/ApiIntegrationTest.kt
```

## Environment

```text
Project: /home/mrdeun/Workspace/backend-receipt-tracker
Android SDK: /home/mrdeun/Android/Sdk
Java: OpenJDK 25
Gradle: 9.8.0
```

## Open Decisions

- Whether to delete the server code outright or preserve it in a separate optional module. Recommended: delete it after core extraction.
- Whether publishing should target only `mavenLocal` initially or include a real repository. Recommended: `mavenLocal` first.
- Whether to expose parser classes publicly or keep them internal to `:core`. Recommended: internal unless consumers need raw parsing.
