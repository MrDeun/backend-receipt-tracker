package org.example.receipttracker

import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlin.math.roundToLong

internal data class AmountMatch(
    val cents: Long,
    val start: Int,
    val end: Int,
)

internal object TextParsing {
    private val AMOUNT_REGEX = Regex(
        """(?<![\p{L}\d])(-?\d{1,3}(?:[ .]\d{3})*(?:[.,]\d{1,2})?|-?\d+(?:[.,]\d{1,2})?)(?!\s*%)(?![\p{L}\d])""",
    )

    private val ISO_DATE = Regex("""\b(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})\b""")
    private val LOCAL_DATE = Regex("""\b(\d{1,2})[-/.](\d{1,2})[-/.](\d{2,4})\b""")

    fun amountMatches(line: String): List<AmountMatch> =
        AMOUNT_REGEX.findAll(line).mapNotNull { match ->
            val cents = parseAmountToCents(match.value) ?: return@mapNotNull null
            AmountMatch(cents, match.range.first, match.range.last + 1)
        }.toList()

    fun amounts(line: String): List<Long> = amountMatches(line).map { it.cents }

    fun parseAmountToCents(raw: String): Long? {
        var text = raw.trim()
        var negative = false
        if (text.startsWith("-")) {
            negative = true
            text = text.substring(1)
        }
        text = text.replace(Regex("[^0-9.,]"), "")
        if (text.isEmpty()) return null
        if (!text.any { it.isDigit() }) return null

        val lastDot = text.lastIndexOf('.')
        val lastComma = text.lastIndexOf(',')
        val separatorIndex = maxOf(lastDot, lastComma)

        var cents: Long
        if (separatorIndex == -1) {
            val value = text.toLongOrNull() ?: return null
            cents = value * 100
        } else {
            val trailingDigits = text.length - separatorIndex - 1
            if (trailingDigits == 1 || trailingDigits == 2) {
                val integerPart = text.substring(0, separatorIndex).replace(".", "").replace(",", "")
                val fraction = text.substring(separatorIndex + 1)
                    .replace(".", "")
                    .replace(",", "")
                    .padEnd(2, '0')
                    .take(2)
                val integerValue = integerPart.ifEmpty { "0" }.toLongOrNull() ?: return null
                val fractionValue = fraction.toLongOrNull() ?: return null
                cents = integerValue * 100 + fractionValue
            } else {
                val value = text.replace(".", "").replace(",", "").toLongOrNull() ?: return null
                cents = value * 100
            }
        }
        return if (negative) -cents else cents
    }

    fun findDates(text: String): List<LocalDate> {
        val found = mutableListOf<Pair<Int, LocalDate>>()

        ISO_DATE.findAll(text).forEach { match ->
            val year = match.groupValues[1].toIntOrNull() ?: return@forEach
            val month = match.groupValues[2].toIntOrNull() ?: return@forEach
            val day = match.groupValues[3].toIntOrNull() ?: return@forEach
            safeDate(year, month, day)?.let { found += match.range.first to it }
        }

        LOCAL_DATE.findAll(text).forEach { match ->
            val first = match.groupValues[1].toIntOrNull() ?: return@forEach
            val second = match.groupValues[2].toIntOrNull() ?: return@forEach
            var year = match.groupValues[3].toIntOrNull() ?: return@forEach
            if (year < 100) year += 2000
            val (day, month) = when {
                first > 12 && second <= 12 -> first to second
                second > 12 && first <= 12 -> second to first
                else -> first to second
            }
            safeDate(year, month, day)?.let { found += match.range.first to it }
        }

        return found.sortedBy { it.first }.map { it.second }.distinct()
    }

    fun detectCurrency(text: String): String? {
        val upper = text.uppercase()
        val codeMatch = Regex("""\b(CHF|EUR|USD|GBP|JPY|CAD|AUD)\b""").find(upper)
        if (codeMatch != null) return codeMatch.groupValues[1]
        return when {
            text.contains("€") -> "EUR"
            text.contains("£") -> "GBP"
            text.contains("$") -> "USD"
            text.contains("¥") -> "JPY"
            else -> null
        }
    }

    fun roundCents(value: Double): Long = value.roundToLong()

    private fun safeDate(year: Int, month: Int, day: Int): LocalDate? = try {
        LocalDate.of(year, month, day)
    } catch (_: DateTimeParseException) {
        null
    }
}
