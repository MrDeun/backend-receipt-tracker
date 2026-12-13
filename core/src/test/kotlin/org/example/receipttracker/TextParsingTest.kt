package org.example.receipttracker

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TextParsingTest {

    @Test
    fun `parses common amount formats`() {
        assertEquals(123_456, TextParsing.parseAmountToCents("1.234,56"))
        assertEquals(123_456, TextParsing.parseAmountToCents("1,234.56"))
        assertEquals(123_400, TextParsing.parseAmountToCents("1,234"))
        assertEquals(1_250, TextParsing.parseAmountToCents("12,5"))
        assertEquals(1_200, TextParsing.parseAmountToCents("12.00"))
        assertEquals(-350, TextParsing.parseAmountToCents("-3,50"))
        assertEquals(500, TextParsing.parseAmountToCents("5"))
    }

    @Test
    fun `ignores percentage values`() {
        assertTrue(TextParsing.amounts("VAT 19%").isEmpty())
        assertEquals(listOf(123L), TextParsing.amounts("VAT 19% 1,23"))
    }

    @Test
    fun `detects currency`() {
        assertEquals("EUR", TextParsing.detectCurrency("Total 12,00 €"))
        assertEquals("USD", TextParsing.detectCurrency("Total \$12.00"))
        assertEquals("CHF", TextParsing.detectCurrency("Total 12.00 CHF"))
        assertNull(TextParsing.detectCurrency("Total 12.00"))
    }

    @Test
    fun `parses dates in iso and european formats`() {
        assertEquals(listOf("2024-05-14"), TextParsing.findDates("Date: 2024-05-14").map { it.toString() })
        assertEquals(listOf("2025-12-31"), TextParsing.findDates("gueltig bis 31.12.2025").map { it.toString() })
        assertEquals(listOf("2025-04-03"), TextParsing.findDates("03/04/2025").map { it.toString() })
    }
}
