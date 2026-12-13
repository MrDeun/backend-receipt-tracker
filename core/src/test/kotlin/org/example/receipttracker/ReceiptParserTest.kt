package org.example.receipttracker

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReceiptParserTest {

    @Test
    fun `parses a grocery receipt`() {
        val text = """
            REWE Markt GmbH
            Hauptstrasse 12
            2024-05-14 18:32
            Milk 2 x 1,29 2,58
            Bread 1,99
            TOTAL 4,57
            VAT 0,73
        """.trimIndent()

        val result = ReceiptParser.parse(text)

        assertEquals("REWE Markt GmbH", result.draft.merchantName)
        assertEquals("2024-05-14", result.draft.purchaseDate)
        assertEquals(457, result.draft.totalCents)
        assertEquals(73, result.draft.taxCents)
        assertEquals("EUR", result.draft.currency)
        assertEquals(2, result.draft.items.size)
        assertEquals("Milk", result.draft.items[0].name)
        assertEquals(2.0, result.draft.items[0].quantity)
        assertEquals(129, result.draft.items[0].unitPriceCents)
        assertEquals(258, result.draft.items[0].totalPriceCents)
        assertTrue(result.warnings.isEmpty(), "warnings: ${result.warnings}")
    }

    @Test
    fun `falls back to largest amount when no total line exists`() {
        val text = """
            Corner Shop
            01.02.2025
            Coffee beans 8,50
            Water 1,20
        """.trimIndent()

        val result = ReceiptParser.parse(text)

        assertEquals(850, result.draft.totalCents)
        assertTrue("total_not_detected_using_largest_amount" in result.warnings)
    }

    @Test
    fun `handles euro totals and comma decimals`() {
        val text = """
            Bäckerei Müller
            14.03.2025
            Brötchen 2 x 0,75 1,50
            Kaffee 2,30
            SUMME 3,80 €
        """.trimIndent()

        val result = ReceiptParser.parse(text)

        assertEquals(380, result.draft.totalCents)
        assertEquals("EUR", result.draft.currency)
        assertEquals(2, result.draft.items.size)
    }
}
