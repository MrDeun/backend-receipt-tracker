package org.example.ocr

import org.example.model.DiscountType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CouponParserTest {

    @Test
    fun `parses a percentage coupon`() {
        val text = """
            SAVE 20% OFF
            Your next purchase at DEMO STORE
            Code: SAVE2024
            Valid until 2025-12-31
        """.trimIndent()

        val result = CouponParser.parse(text)

        assertEquals(DiscountType.PERCENTAGE, result.draft.discountType)
        assertEquals(20, result.draft.discountPercent)
        assertNull(result.draft.discountCents)
        assertEquals("SAVE2024", result.draft.code)
        assertEquals("2025-12-31", result.draft.expiresAt)
        assertEquals("SAVE 20% OFF", result.draft.title)
        assertTrue(result.warnings.isEmpty(), "warnings: ${result.warnings}")
    }

    @Test
    fun `parses a fixed amount coupon with a german code`() {
        val text = """
            5,00 € Gutschein
            Gutschein für einen Kaffee
            Gutscheincode: KAFFEE-2024
            gültig bis 31.12.2025
        """.trimIndent()

        val result = CouponParser.parse(text)

        assertEquals(DiscountType.FIXED_AMOUNT, result.draft.discountType)
        assertEquals(500, result.draft.discountCents)
        assertEquals("KAFFEE-2024", result.draft.code)
        assertEquals("2025-12-31", result.draft.expiresAt)
        assertEquals("EUR", result.draft.currency)
    }

    @Test
    fun `handles coupon without detectable details`() {
        val text = "Just some text without useful coupon data"

        val result = CouponParser.parse(text)

        assertEquals(DiscountType.OTHER, result.draft.discountType)
        assertTrue("discount_not_detected" in result.warnings)
        assertTrue("code_not_detected" in result.warnings)
    }
}
