package org.example.receipttracker

interface OcrEngine : AutoCloseable {
    val name: String

    suspend fun extractText(image: ByteArray): String

    override fun close() {}
}
