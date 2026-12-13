package org.example.receipttracker.android

import org.example.receipttracker.ReceiptTrackerConfig

data class LocalReceiptTrackerConfig(
    val databaseName: String = SqliteReceiptStorage.DEFAULT_DATABASE_NAME,
    val imageDirectory: String = ScannedImageStore.DEFAULT_DIRECTORY_NAME,
    val defaultPageSize: Int = 50,
    val maxPageSize: Int = 200,
    val maxImageBytes: Long = ScannedImageStore.DEFAULT_MAX_IMAGE_BYTES,
) {
    internal fun toTrackerConfig(): ReceiptTrackerConfig = ReceiptTrackerConfig(
        defaultPageSize = defaultPageSize,
        maxPageSize = maxPageSize,
        maxImageBytes = maxImageBytes,
    )
}
