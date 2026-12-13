package org.example.receipttracker

import java.time.LocalDate
import java.time.format.DateTimeParseException

class ReceiptTrackerException(
    val code: String,
    override val message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

internal fun badRequest(code: String, message: String): Nothing =
    throw ReceiptTrackerException(code, message)

internal fun notFound(code: String, message: String): Nothing =
    throw ReceiptTrackerException(code, message)

internal fun requirePositiveId(id: Long, field: String): Long {
    if (id <= 0) badRequest("invalid_$field", "$field must be a positive integer")
    return id
}

internal fun normalizeName(value: String?, field: String, maxLength: Int = 160): String {
    val trimmed = value?.trim().orEmpty()
    if (trimmed.isEmpty()) badRequest("invalid_$field", "$field must not be blank")
    if (trimmed.length > maxLength) {
        badRequest("invalid_$field", "$field must be at most $maxLength characters")
    }
    return trimmed
}

internal fun normalizeOptional(value: String?, maxLength: Int = 2000): String? {
    val trimmed = value?.trim()
    if (trimmed.isNullOrEmpty()) return null
    if (trimmed.length > maxLength) {
        badRequest("invalid_field", "value must be at most $maxLength characters")
    }
    return trimmed
}

internal fun normalizeCurrency(value: String?): String {
    val currency = value?.trim()?.uppercase().orEmpty()
    if (currency.isEmpty()) return "EUR"
    if (!currency.matches(Regex("[A-Z]{3}"))) {
        badRequest("invalid_currency", "currency must be a 3-letter ISO code")
    }
    return currency
}

internal fun normalizeDate(value: String?, field: String): String? {
    val trimmed = value?.trim()
    if (trimmed.isNullOrEmpty()) return null
    return try {
        LocalDate.parse(trimmed).toString()
    } catch (_: DateTimeParseException) {
        badRequest("invalid_$field", "$field must use ISO-8601 format (yyyy-MM-dd)")
    }
}

internal fun requireNonNegative(value: Long, field: String) {
    if (value < 0) badRequest("invalid_$field", "$field must not be negative")
}
