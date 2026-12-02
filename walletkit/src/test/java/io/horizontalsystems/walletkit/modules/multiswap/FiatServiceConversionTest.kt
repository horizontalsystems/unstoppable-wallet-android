package io.horizontalsystems.walletkit.modules.multiswap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class FiatServiceConversionTest {
    private val price = BigDecimal("64000.5")

    @Test
    fun fiatAmount_isRoundedDownToCurrencyDecimals() {
        assertEquals(0, BigDecimal("640").compareTo(fiatAmountOf(BigDecimal("0.01"), price, 2)))
        assertEquals(BigDecimal("0.06"), fiatAmountOf(BigDecimal("0.000001"), price, 2))
    }

    @Test
    fun fiatAmount_ofHugeExponent_isNull() {
        assertNull(fiatAmountOf(BigDecimal("1e999999999"), price, 2))
        assertNull(fiatAmountOf(BigDecimal("1e2147483647"), price, 2))
    }

    @Test
    fun coinAmount_isRoundedDownToTokenDecimals() {
        assertEquals(BigDecimal("0.00001562"), coinAmountOf(BigDecimal.ONE, price, 8))
    }

    @Test
    fun coinAmount_ofHugeExponent_isNull() {
        assertNull(coinAmountOf(BigDecimal("1e999999999"), price, 8))
    }

    @Test
    fun coinAmount_atZeroPrice_isNull() {
        assertNull(coinAmountOf(BigDecimal.ONE, BigDecimal.ZERO, 8))
    }
}
