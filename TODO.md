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

- Android restructuring is complete.
- The Ktor/Netty/JDBC/Tess4J server sources have been removed.
- `:core` contains the pure Kotlin domain, parsers, storage abstraction, in-memory storage, `ReceiptTracker`, and unit tests.
- `:receipt-tracker` contains the Android AAR with SQLite storage, ML Kit OCR, scanned-image storage, and `LocalReceiptTracker`.
- `local.properties` points at `/home/mrdeun/Android/Sdk` and is gitignored.
- Android SDK command-line tools, platform 36, platform-tools, and build-tools 36.0.0 were installed.
- All verification builds, tests, and `publishToMavenLocal` pass. A temporary consumer Android library compiled against `org.example:receipt-tracker:1.0-SNAPSHOT`.
- Do not commit unless explicitly requested.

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

- [x] Update `settings.gradle.kts`:
  - Add `pluginManagement` repositories: `google()`, `mavenCentral()`, `gradlePluginPortal()`.
  - Add `dependencyResolutionManagement` repositories.
  - Include `:core` and `:receipt-tracker`.
- [x] Replace root `build.gradle.kts` with shared plugin/version config.
- [x] Add Android flags to `gradle.properties`:
  - `android.useAndroidX=true`
  - `kotlin.code.style=official`
- [x] Create `local.properties` with `sdk.dir=/home/mrdeun/Android/Sdk`.
- [x] Add `local.properties` to `.gitignore`.
- [x] Create `core/build.gradle.kts`.
- [x] Create `receipt-tracker/build.gradle.kts`.
- [x] Verify AGP `9.5.3` compatibility with Gradle/Kotlin. If built-in Kotlin conflicts with `kotlin("android")`, adjust the plugin configuration.

### 2. Extract `:core`

- [x] Move/rewrite package `org.example.receipttracker`.
- [x] Move `Models.kt`; drop server-only DTOs (`ApiError`, `HealthResponse`, parse-text requests).
- [x] Move `TextParsing.kt`, `ReceiptParser.kt`, `CouponParser.kt`.
- [x] Move validation/normalization helpers from `support/Support.kt`.
- [x] Replace `ApiException` with `ReceiptTrackerException(code, message, cause)`.
- [x] Expose parser draft models only if useful; keep parser internals `internal` where possible.
- [x] Add `OcrEngine` interface with `suspend fun extractText(image: ByteArray): String`.
- [x] Add `ReceiptStorage` interface.
- [x] Implement `InMemoryReceiptStorage`.
- [x] Implement `ReceiptTracker` with:
  - Store, receipt, coupon CRUD.
  - Filtering and pagination.
  - Coupon `markUsed`.
  - Cascade delete behavior.
  - `scanReceiptText`, `scanCouponText`.
  - OCR-backed scan using `OcrEngine`.
  - Validation errors via `ReceiptTrackerException`.
- [x] Add `ReceiptTrackerConfig`:
  - `defaultPageSize`
  - `maxPageSize`
  - `maxImageBytes`

### 3. Core tests

- [x] Move parser tests and update packages/imports.
- [x] Rewrite API integration tests as `ReceiptTracker` tests using `InMemoryReceiptStorage`.
- [x] Add tests for:
  - Store CRUD and not-found errors.
  - Receipt create/list/filter/update/delete.
  - Coupon create/list/filter/use/delete.
  - Cascade store deletion.
  - Pagination limits.
  - Receipt/coupon text scan.
  - Validation error codes.
- [x] Use `runBlocking` or add `kotlinx-coroutines-test` if needed.

### 4. Android `:receipt-tracker`

- [x] Add `AndroidManifest.xml`.
- [x] Add namespace `org.example.receipttracker.android`.
- [x] Implement `SqliteReceiptStorage`:
  - `SQLiteOpenHelper` with schema matching the old server.
  - Foreign keys enabled in `onConfigure`.
  - Same tables: `stores`, `receipts`, `receipt_items`, `coupons`.
  - Transactions for receipts with items.
  - Cascade delete for store data.
  - `withContext(Dispatchers.IO)` around database operations.
- [x] Implement `MlKitOcrEngine`:
  - `TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)`.
  - `TextRecognizerOptions` from `com.google.mlkit.vision.text.latin`.
  - Use `kotlinx.coroutines.tasks.await`.
  - Decode `ByteArray` with `BitmapFactory`.
- [x] Implement `ScannedImageStore`:
  - Write images under `context.filesDir`.
  - Support `Uri`, `Bitmap`, and `ByteArray`.
  - Return absolute image path for `ScanResult.imagePath`.
- [x] Implement `LocalReceiptTrackerConfig` and `LocalReceiptTracker`.
- [x] Add scan overloads for `Uri`, `Bitmap`, `InputImage`, and `ByteArray`.
- [x] Add `consumer-rules.pro` as needed for serialization/ML Kit.
- [x] Configure `maven-publish` for release AAR and sources.

### 5. Build and verify

- [x] Run:
  - `./gradlew :core:test`
  - `./gradlew :receipt-tracker:assembleDebug`
  - `./gradlew build`
- [x] Run `./gradlew publishToMavenLocal` if publishing is configured.
- [x] Verify consumer usage with `implementation("org.example:receipt-tracker:1.0-SNAPSHOT")`.
- [x] Compile-only verification is acceptable for ML Kit; runtime OCR needs a device or emulator.
- [x] Consider adding an Android instrumentation test only if an emulator/device is available.

### 6. Remove obsolete server code

- [x] Delete old Ktor application files after the core extraction:
  - `Application.kt`
  - `Main.kt`
  - `config/AppConfig.kt`
  - `db/Database.kt`
  - `plugins/*`
  - `repo/*`
  - `routing/*`
  - `storage/FileStorage.kt`
  - server-specific `ocr/OcrEngine.kt`
- [x] Remove `src/main/resources/logback.xml`.
- [x] Remove Ktor, Netty, SQLite JDBC, Tess4J, and logback dependencies.
- [x] Confirm no server-only references remain.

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
Java: OpenJDK 25 runtime (Android build uses a provisioned JDK 17 toolchain)
Gradle: 9.8.0
```

## Open Decisions

- Resolved: server code was deleted after core extraction.
- Resolved: `core` and `receipt-tracker` are published to `mavenLocal`.
- Resolved: parser classes are public, parser internals (`TextParsing`) are `internal`.
