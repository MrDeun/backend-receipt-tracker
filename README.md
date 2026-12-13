# Receipt Tracker

An offline, on-device receipt and coupon manager for Android. It provides everything needed to store
shopping receipts and coupons per store, run OCR on scanned images, and parse structured data out of
the extracted text — with **no server, network, or external runtime**.

Historically a Ktor/JVM backend, the project has been restructured into a consumable Android library.

## Modules

| Module | Type | Description |
| --- | --- | --- |
| `:core` | Pure Kotlin/JVM | Domain models, validation, OCR text parsers, the `ReceiptTracker` service, the `ReceiptStorage`/`OcrEngine` abstractions, and `InMemoryReceiptStorage`. Fully unit-tested and Android-independent. |
| `:receipt-tracker` | Android library (AAR) | SQLite storage (`SQLiteOpenHelper`), on-device OCR via ML Kit, scanned-image storage, and the `LocalReceiptTracker` facade. |

## Features

- Multi-store CRUD with cascading deletes.
- Receipts and coupons scoped to stores.
- Pagination and date/status filtering.
- On-device OCR using Google ML Kit text recognition.
- Receipt parsing: merchant, purchase date, total, tax, and line items.
- Coupon parsing: title, code, percentage/fixed discount, and expiry date.
- Validation with structured `ReceiptTrackerException` error codes.
- All money stored as integer cents; dates as ISO-8601 strings.

## Requirements

- Kotlin `2.4.21`, Gradle `9.8.0`, AGP `9.5.3`
- JDK 17 for the build
- Android `compileSdk 36`, `minSdk 26`
- Android SDK configured in `local.properties`

## Build and test

```bash
./gradlew :core:test
./gradlew :receipt-tracker:assembleDebug
./gradlew build
```

## Using it in an Android app

Publish to your local Maven repository:

```bash
./gradlew publishToMavenLocal
```

Then add the dependency:

```kotlin
// app/build.gradle.kts
dependencies {
    implementation("org.example:receipt-tracker:1.0-SNAPSHOT")
}
```

Create the tracker and use it from a coroutine scope:

```kotlin
val tracker = LocalReceiptTracker.create(context)

val store = tracker.createStore(StoreRequest(name = "REWE"))
val receipt = tracker.createReceipt(
    store.id,
    ReceiptRequest(totalCents = 457, purchaseDate = "2024-05-14"),
)

val scan = tracker.scanReceipt(uri) // Uri, Bitmap, InputImage, or ByteArray
scan.receipt?.let { draft ->
    tracker.createReceipt(store.id, ReceiptRequest(totalCents = draft.totalCents ?: 0))
}

tracker.close()
```

For the full API reference, parsing behavior, schema, and error codes, see [DOCS.md](DOCS.md).

## Notes

- The core module can be used on plain JVM with `InMemoryReceiptStorage`; OCR is optional there.
- OCR output quality depends on image quality and ML Kit's Latin script model.
- Do not commit `local.properties` (it contains a machine-specific SDK path).
