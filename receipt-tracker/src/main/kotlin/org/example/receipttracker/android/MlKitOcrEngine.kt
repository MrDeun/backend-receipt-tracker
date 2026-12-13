package org.example.receipttracker.android

import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.example.receipttracker.OcrEngine
import org.example.receipttracker.ReceiptTrackerException

class MlKitOcrEngine : OcrEngine {

    private val recognizer: TextRecognizer =
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    override val name: String = "mlkit"

    override suspend fun extractText(image: ByteArray): String {
        val bitmap = withContext(Dispatchers.Default) {
            BitmapFactory.decodeByteArray(image, 0, image.size)
        } ?: throw ReceiptTrackerException("invalid_image", "Unable to decode image bytes")

        return try {
            val input = InputImage.fromBitmap(bitmap, 0)
            extractText(input)
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun extractText(image: InputImage): String =
        recognizer.process(image).await().text

    override fun close() {
        recognizer.close()
    }
}
