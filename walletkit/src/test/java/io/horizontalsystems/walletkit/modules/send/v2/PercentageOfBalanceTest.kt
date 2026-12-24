package io.horizontalsystems.walletkit.modules.send.v2

import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class PercentageOfBalanceTest {

    @Test
    fun percentageWithNonBinaryFractionDoesNotLosePrecision() {
        // 29 / 100.0 in IEEE-754 double is 0.28999999999999998..., which rounds down to 28.99999999
        val result = percentageOfBalance(BigDecimal("100"), percentage = 29, decimals = 8)
        assertEquals(0, BigDecimal("29").compareTo(result))
    }

    @Test
    fun standardPercentageButtonsProduceExactValues() {
        assertEquals(0, BigDecimal("25").compareTo(percentageOfBalance(BigDecimal("100"), 25, 8)))
        assertEquals(0, BigDecimal("50").compareTo(percentageOfBalance(BigDecimal("100"), 50, 8)))
        assertEquals(0, BigDecimal("75").compareTo(percentageOfBalance(BigDecimal("100"), 75, 8)))
        assertEquals(0, BigDecimal("100").compareTo(percentageOfBalance(BigDecimal("100"), 100, 8)))
    }

    @Test
    fun percentageRoundsDownToTokenDecimals() {
        val result = percentageOfBalance(BigDecimal("1.23456789"), percentage = 50, decimals = 4)
        assertEquals(0, BigDecimal("0.6172").compareTo(result))
    }
}
