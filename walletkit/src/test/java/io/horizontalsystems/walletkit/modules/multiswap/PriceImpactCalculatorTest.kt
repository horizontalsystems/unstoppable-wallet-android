package io.horizontalsystems.walletkit.modules.multiswap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class PriceImpactCalculatorTest {

    private fun priceImpact(amountOut: String, amountIn: String): PriceImpactData? {
        return PriceImpactCalculator.getPriceImpactData(
            amountOut = BigDecimal(amountOut),
            amountIn = BigDecimal(amountIn),
            minLevel = PriceImpactLevel.Normal,
        )
    }

    @Test
    fun getPriceImpactData_outputWorthLess_isTheLossInPercent() {
        val data = priceImpact(amountOut = "88.5", amountIn = "100")

        assertEquals(0, BigDecimal("-11.5").compareTo(data?.priceImpact))
        assertEquals(PriceImpactLevel.High, data?.priceImpactLevel)
    }

    @Test
    fun getPriceImpactData_outputWorthMore_isNull() {
        assertNull(priceImpact(amountOut = "101", amountIn = "100"))
    }

    @Test
    fun getPriceImpactData_lossBelowTheMinimumLevel_isNull() {
        assertNull(priceImpact(amountOut = "99.5", amountIn = "100"))
    }

    @Test
    fun getPriceImpactData_zeroInput_isNull() {
        assertNull(priceImpact(amountOut = "1", amountIn = "0"))
    }

    // Smaller than the smallest Float: as floats both amounts are zero.
    @Test
    fun getPriceImpactData_amountsBelowFloatRange_isTheLossInPercent() {
        val data = priceImpact(amountOut = "0.8E-50", amountIn = "1E-50")

        assertEquals(0, BigDecimal("-20").compareTo(data?.priceImpact))
        assertEquals(PriceImpactLevel.High, data?.priceImpactLevel)
    }

    // Larger than the largest Float: as floats both amounts are infinite.
    @Test
    fun getPriceImpactData_amountsAboveFloatRange_isTheLossInPercent() {
        val data = priceImpact(amountOut = "4E50", amountIn = "1E51")

        assertEquals(0, BigDecimal("-60").compareTo(data?.priceImpact))
        assertEquals(PriceImpactLevel.Forbidden, data?.priceImpactLevel)
    }

    // As a float the input is zero and the output is not, which divides by zero.
    @Test
    fun getPriceImpactData_inputBelowFloatRange_isNull() {
        assertNull(priceImpact(amountOut = "1", amountIn = "1E-50"))
    }
}
