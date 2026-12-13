package org.example.receipttracker.android

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.example.receipttracker.ReceiptTrackerException
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

class ScannedImageStore(
    context: Context,
    directoryName: String = DEFAULT_DIRECTORY_NAME,
    private val maxImageBytes: Long = DEFAULT_MAX_IMAGE_BYTES,
) {
    private val context = context.applicationContext
    private val directory = File(context.filesDir, directoryName)

    suspend fun save(image: ByteArray): String = withContext(Dispatchers.IO) {
        if (image.isEmpty()) {
            throw ReceiptTrackerException("empty_image", "Image must not be empty")
        }
        if (image.size > maxImageBytes) {
            throw ReceiptTrackerException(
                "image_too_large",
                "Image exceeds $maxImageBytes bytes",
            )
        }
        if (!directory.exists()) directory.mkdirs()
        val file = File(directory, "${UUID.randomUUID()}${extensionOf(image)}")
        file.writeBytes(image)
        file.absolutePath
    }

    suspend fun save(bitmap: Bitmap): String = save(encode(bitmap))

    suspend fun save(uri: Uri): String = save(read(uri))

    suspend fun read(uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw ReceiptTrackerException("invalid_image", "Unable to open image Uri")
        stream.use { it.readBytes() }
    }.also { enforceSize(it) }

    suspend fun encode(bitmap: Bitmap): ByteArray = withContext(Dispatchers.Default) {
        val output = ByteArrayOutputStream()
        val encoded = bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)
        if (!encoded) {
            throw ReceiptTrackerException("invalid_image", "Unable to encode bitmap")
        }
        output.toByteArray()
    }.also { enforceSize(it) }

    private fun enforceSize(image: ByteArray) {
        if (image.size > maxImageBytes) {
            throw ReceiptTrackerException("image_too_large", "Image exceeds $maxImageBytes bytes")
        }
    }

    private fun extensionOf(image: ByteArray): String = when {
        image.size >= 3 &&
            image[0] == 0xFF.toByte() &&
            image[1] == 0xD8.toByte() &&
            image[2] == 0xFF.toByte() -> ".jpg"
        image.size >= 8 &&
            image[0] == 0x89.toByte() &&
            image[1] == 0x50.toByte() &&
            image[2] == 0x4E.toByte() &&
            image[3] == 0x47.toByte() -> ".png"
        else -> ".img"
    }

    companion object {
        const val DEFAULT_DIRECTORY_NAME = "scanned-images"
        const val DEFAULT_MAX_IMAGE_BYTES = 15L * 1024 * 1024
    }
}
