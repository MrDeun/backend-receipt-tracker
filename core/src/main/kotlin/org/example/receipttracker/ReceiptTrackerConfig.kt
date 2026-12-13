package org.example.receipttracker

data class ReceiptTrackerConfig(
    val defaultPageSize: Int = 50,
    val maxPageSize: Int = 200,
    val maxImageBytes: Long = 15L * 1024 * 1024,
) {
    init {
        require(defaultPageSize > 0) { "defaultPageSize must be positive" }
        require(maxPageSize >= defaultPageSize) { "maxPageSize must be at least defaultPageSize" }
        require(maxImageBytes > 0) { "maxImageBytes must be positive" }
    }

    internal fun resolvePage(limit: Int?, offset: Int?): Pair<Int, Int> {
        val resolvedLimit = (limit ?: defaultPageSize).coerceIn(1, maxPageSize)
        val resolvedOffset = (offset ?: 0).coerceAtLeast(0)
        return resolvedLimit to resolvedOffset
    }
}
