package org.example.ocr

import org.example.model.ReceiptDraft
import org.example.model.ReceiptItem
import kotlin.math.roundToLong

data class ParsedReceipt(
    val draft: ReceiptDraft,
    val warnings: List<String>,
)

object ReceiptParser {
    private data class Keyword(val text: String, val weight: Int)

    private val TOTAL_KEYWORDS = listOf(
        Keyword("grand total", 6),
        Keyword("total due", 6),
        Keyword("total amount", 6),
        Keyword("amount due", 6),
        Keyword("gesamtbetrag", 6),
        Keyword("endbetrag", 6),
        Keyword("zu zahlen", 5),
        Keyword("total ttc", 5),
        Keyword("balance due", 5),
        Keyword("betrag", 4),
        Keyword("total", 4),
        Keyword("summe", 4),
        Keyword("gesamt", 3),
        Keyword("balance", 3),
        Keyword("ttc", 3),
    )

    private val TOTAL_EXCLUSIONS = listOf(
        "subtotal", "sub total", "sub-total", "zwischensumme", "netto",
        "tax", "mwst", "vat", "ust", "tip", "trinkgeld",
    )

    private val TAX_KEYWORDS = listOf("tax", "vat", "mwst", "ust", "igv")

    private val NON_ITEM_KEYWORDS = listOf(
        "total", "summe", "gesamt", "subtotal", "tax", "vat", "mwst", "ust",
        "cash", "bar", "change", "rückgeld", "rueckgeld", "gegeben",
        "card", "visa", "mastercard", "debit", "credit", "ec-karte",
        "thank", "danke", "receipt", "bon", "invoice", "rechnung",
        "date", "datum", "time", "uhr", "tel", "phone", "www", "iban",
        "netto", "brutto", "balance", "amount", "payment", "zahlung",
        "strasse", "straße", "street", "road", "platz", "gasse", "avenue", "www",
    )

    private val QUANTITY_PREFIX = Regex("""^(\d+(?:[.,]\d+)?)\s*[xX×]\s+""")
    private val QUANTITY_PRICE_PATTERN =
        Regex("""^(.*?)\s+(\d+(?:[.,]\d+)?)\s*[xX×]\s*(\d+[.,]\d{1,2})\s+(\d+[.,]\d{1,2})$""")

    fun parse(text: String): ParsedReceipt {
        val warnings = mutableListOf<String>()
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

        val merchantName = lines.firstOrNull { line ->
            line.count { it.isLetter() } >= 2 && line.length in 2..80 && !isDateOnly(line)
        }?.trim()?.trim('*', '-', '#', '|')?.take(200)
        if (merchantName == null) warnings += "merchant_not_detected"

        val date = TextParsing.findDates(text).firstOrNull()
        if (date == null) warnings += "purchase_date_not_detected"

        val total = findTotal(lines)
        val fallbackTotal = fallbackTotal(lines)
        if (total == null) {
            if (fallbackTotal != null && fallbackTotal > 0) {
                warnings += "total_not_detected_using_largest_amount"
            } else {
                warnings += "total_not_detected"
            }
        }

        val tax = findTax(lines)
        val items = findItems(lines, warnings)
        val currency = TextParsing.detectCurrency(text) ?: "EUR"

        return ParsedReceipt(
            draft = ReceiptDraft(
                merchantName = merchantName,
                purchaseDate = date?.toString(),
                totalCents = total ?: fallbackTotal,
                currency = currency,
                taxCents = tax,
                items = items,
            ),
            warnings = warnings,
        )
    }

    private fun fallbackTotal(lines: List<String>): Long? =
        lines.asSequence()
            .filterNot { isDateOnly(it) }
            .filter { line -> line.any { it.isLetter() } }
            .flatMap { TextParsing.amounts(it).asSequence() }
            .filter { it > 0 }
            .maxOrNull()

    private fun findTotal(lines: List<String>): Long? {
        var bestScore = Int.MIN_VALUE
        var bestAmount: Long? = null

        lines.forEachIndexed { index, line ->
            val lower = line.lowercase()
            if (TOTAL_EXCLUSIONS.any { containsWord(lower, it) }) return@forEachIndexed
            val weight = TOTAL_KEYWORDS
                .filter { containsWord(lower, it.text) }
                .maxOfOrNull { it.weight } ?: return@forEachIndexed
            val amount = TextParsing.amounts(line).lastOrNull() ?: return@forEachIndexed
            val score = weight * 1000 + index
            if (score >= bestScore) {
                bestScore = score
                bestAmount = amount
            }
        }
        return bestAmount
    }

    private fun findTax(lines: List<String>): Long? {
        var sum = 0L
        var found = false
        lines.forEach { line ->
            val lower = line.lowercase()
            if (TAX_KEYWORDS.none { containsWord(lower, it) }) return@forEach
            val amount = TextParsing.amounts(line)
                .lastOrNull { it in 1..100_000 } ?: return@forEach
            sum += amount
            found = true
        }
        return if (found) sum else null
    }

    private fun findItems(lines: List<String>, warnings: MutableList<String>): List<ReceiptItem> {
        val items = mutableListOf<ReceiptItem>()

        for (line in lines) {
            if (items.size >= 100) break
            val lower = line.lowercase()
            if (isDateOnly(line)) continue
            if (NON_ITEM_KEYWORDS.any { containsWord(lower, it) }) continue

            val quantityPrice = QUANTITY_PRICE_PATTERN.matchEntire(line)
            if (quantityPrice != null) {
                val name = cleanName(quantityPrice.groupValues[1]) ?: continue
                val quantity = parseQuantity(quantityPrice.groupValues[2]) ?: continue
                val unit = TextParsing.parseAmountToCents(quantityPrice.groupValues[3]) ?: continue
                val total = TextParsing.parseAmountToCents(quantityPrice.groupValues[4]) ?: continue
                items += ReceiptItem(
                    name = name,
                    quantity = quantity,
                    unitPriceCents = unit,
                    totalPriceCents = total,
                )
                continue
            }

            var content = line
            var quantity = 1.0
            QUANTITY_PREFIX.find(line)?.let { match ->
                quantity = parseQuantity(match.groupValues[1]) ?: 1.0
                content = line.substring(match.range.last + 1)
            }

            val amountMatches = TextParsing.amountMatches(content)
            val lastAmount = amountMatches.lastOrNull() ?: continue
            if (lastAmount.cents <= 0) continue
            val rawAmount = content.substring(lastAmount.start, lastAmount.end)
            if (!rawAmount.contains('.') && !rawAmount.contains(',')) continue
            val name = cleanName(content.substring(0, lastAmount.start)) ?: continue
            val unitPrice = if (quantity > 0) {
                (lastAmount.cents.toDouble() / quantity).roundToLong()
            } else {
                lastAmount.cents
            }
            items += ReceiptItem(
                name = name,
                quantity = quantity,
                unitPriceCents = unitPrice,
                totalPriceCents = lastAmount.cents,
            )
        }

        if (items.isEmpty()) warnings += "no_items_detected"
        return items
    }

    private fun cleanName(raw: String): String? {
        val cleaned = raw
            .trim()
            .trim('*', '-', '#', '|', ':', ';', '.', ',')
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
        if (cleaned.length < 2) return null
        if (cleaned.count { it.isLetter() } < 2) return null
        return cleaned.take(200)
    }

    private fun parseQuantity(raw: String): Double? =
        raw.replace(",", ".").toDoubleOrNull()?.takeIf { it > 0 }

    private fun isDateOnly(line: String): Boolean {
        val stripped = line.replace(Regex("""[\s./-]"""), "")
        return stripped.isNotEmpty() && stripped.all { it.isDigit() } &&
            TextParsing.findDates(line).isNotEmpty()
    }

    private fun containsWord(haystack: String, word: String): Boolean =
        Regex("(?<![\\p{L}])" + Regex.escape(word) + "(?![\\p{L}])").containsMatchIn(haystack)
}
