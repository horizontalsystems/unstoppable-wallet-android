package io.horizontalsystems.walletkit.core.managers

import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class NumberRoundingTest {

    private val rounding = NumberRounding()

    @Test
    fun largeNumberThousandsRoundedWithoutDoubleDrift() {
        val result = rounding.getRoundedShort(BigDecimal("25500"))
        assertEquals(BigDecimalRounded.Large(BigDecimal("25.5"), LargeNumberName.Thousand), result)
    }

    @Test
    fun largeNumberBoundaryPromotesToNextSuffix() {
        val result = rounding.getRoundedShort(BigDecimal("999500"))
        assertEquals(BigDecimalRounded.Large(BigDecimal("1"), LargeNumberName.Million), result)
    }

    @Test
    fun largeNumberQuadrillionsShortenedExactly() {
        val result = rounding.getRoundedShort(BigDecimal("12500000000000000"))
        assertEquals(BigDecimalRounded.Large(BigDecimal("12.5"), LargeNumberName.Quadrillion), result)
    }
}
