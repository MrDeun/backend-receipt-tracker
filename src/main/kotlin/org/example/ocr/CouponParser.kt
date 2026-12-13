package org.example.ocr

import org.example.model.CouponDraft
import org.example.model.DiscountType

data class ParsedCoupon(
    val draft: CouponDraft,
    val warnings: List<String>,
)

object CouponParser {
    private val CODE_LABEL = Regex(
        """(?i)(?:coupon\s*code|promo\s*code|discount\s*code|code|gutscheincode|gutschein)[ \t:#-]*([A-Z0-9][A-Z0-9-]{3,30})""",
    )
    private val CODE_TOKEN = Regex(
        """\b(?=[A-Z0-9-]{5,24}\b)(?=[A-Z0-9-]*\d)(?=[A-Z0-9-]*[A-Z])[A-Z0-9-]+\b""",
    )
    private val PERCENT = Regex("""(\d{1,3})\s*%""")
    private val CURRENCY_AMOUNT = Regex(
        """(?:(?:€|\$|£|¥|CHF|EUR|USD|GBP|JPY)\s*(-?\d{1,3}(?:[ .,]\d{3})*(?:[.,]\d{1,2})?|-?\d+(?:[.,]\d{1,2})?)|(-?\d{1,3}(?:[ .,]\d{3})*(?:[.,]\d{1,2})?|-?\d+(?:[.,]\d{1,2})?)\s*(?:€|\$|£|¥|CHF|EUR|USD|GBP|JPY))""",
        RegexOption.IGNORE_CASE,
    )
    private val CODE_STOPWORDS = setOf(
        "TOTAL", "COUPON", "STORE", "VALID", "UNTIL", "EXPIRES", "EXPIRY",
        "DISCOUNT", "SAVE", "FREE", "OFFER", "CASH", "CARD", "EURO", "DOLLAR",
    )

    fun parse(text: String): ParsedCoupon {
        val warnings = mutableListOf<String>()
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val upper = text.uppercase()

        val title = lines.firstOrNull { it.count { ch -> ch.isLetter() } >= 2 }
            ?.trim('*', '-', '#', '|')
            ?.take(200)
        if (title == null) warnings += "title_not_detected"

        val percentMatch = PERCENT.find(text)
        val discountPercent = percentMatch?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..100 }

        val currencyAmount = CURRENCY_AMOUNT.findAll(text)
            .mapNotNull { match ->
                val raw = match.groupValues[1].ifEmpty { match.groupValues[2] }
                TextParsing.parseAmountToCents(raw)
            }
            .filter { it > 0 }
            .toList()
        val discountCents = currencyAmount.minOrNull()

        val code = findCode(text, upper)
        if (code == null) warnings += "code_not_detected"

        val expiresAt = TextParsing.findDates(text).maxOrNull()
        if (expiresAt == null) warnings += "expiry_not_detected"

        val discountType = when {
            discountPercent != null -> DiscountType.PERCENTAGE
            discountCents != null -> DiscountType.FIXED_AMOUNT
            else -> DiscountType.OTHER
        }
        if (discountType == DiscountType.OTHER) warnings += "discount_not_detected"

        val description = lines.drop(1)
            .joinToString(" ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
            .take(500)
            .ifEmpty { null }

        return ParsedCoupon(
            draft = CouponDraft(
                title = title,
                code = code,
                description = description,
                discountType = discountType,
                discountPercent = discountPercent,
                discountCents = if (discountType == DiscountType.FIXED_AMOUNT) discountCents else null,
                currency = TextParsing.detectCurrency(text),
                expiresAt = expiresAt?.toString(),
            ),
            warnings = warnings,
        )
    }

    private fun findCode(text: String, upper: String): String? {
        CODE_LABEL.find(text)?.let { match ->
            val candidate = match.groupValues[1].trim('-')
            if (candidate.length >= 4) return candidate
        }

        return CODE_TOKEN.findAll(upper)
            .map { it.value.trim('-') }
            .firstOrNull { candidate ->
                candidate.length in 5..24 &&
                    candidate !in CODE_STOPWORDS &&
                    candidate.any { it.isDigit() } &&
                    candidate.any { it.isLetter() }
            }
    }
}
